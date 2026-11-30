package com.pacikalus.lnp;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@UnstableApi
public class PlayerActivity extends AppCompatActivity {

    public static final String EXTRA_START_INDEX = "start_index";
    public static final String EXTRA_IS_SMB = "is_smb";

    private PlayerView playerView;
    private ExoPlayer player;
    private android.widget.TextView trackTitle, trackArtist;

    private int startIndex = 0;
    private boolean isSmb = false;
    private int savedWindow = C.INDEX_UNSET;
    private long savedPosition = C.TIME_UNSET;
    private boolean savedPlayWhenReady = true;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);
        playerView = findViewById(R.id.player);
        startIndex = getIntent().getIntExtra(EXTRA_START_INDEX, 0);
        isSmb = getIntent().getBooleanExtra(EXTRA_IS_SMB, false);

        trackTitle = playerView.findViewById(R.id.track_title);
        trackArtist = playerView.findViewById(R.id.track_artist);

        View audioBtn = playerView.findViewById(R.id.btn_audio);
        if (audioBtn != null) {
            audioBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showAudioMenu(); }
            });
        }
    }

    /** Reused instead of stacking a new player when something plays while one is open. */
    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        startIndex = intent.getIntExtra(EXTRA_START_INDEX, 0);
        isSmb = intent.getBooleanExtra(EXTRA_IS_SMB, false);
        savedWindow = C.INDEX_UNSET;
        savedPosition = C.TIME_UNSET;
        savedPlayWhenReady = true;
        releasePlayer();
        initPlayer();
    }

    private void initPlayer() {
        if (PlaylistHolder.items == null || PlaylistHolder.items.isEmpty()) {
            finish();
            return;
        }
        // ExoPlayer handles mainstream formats with hardware decoders. Anything it
        // can't decode (AC3/DTS audio, DivX in .avi, ...) errors out and we hand
        // off to the in-app libVLC engine (see onPlayerError -> openInVlc).
        ExoPlayer.Builder builder = new ExoPlayer.Builder(this);

        builder.setLoadControl(new DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                        /* minBufferMs= */ 15000,
                        /* maxBufferMs= */ 60000,
                        /* bufferForPlaybackMs= */ 2500,
                        /* bufferForPlaybackAfterRebufferMs= */ 5000)
                .build());
        // Don't seek to the end of a Matroska file to read its cue index before
        // starting — over SMB on a large file that end-seek stalls playback.
        DefaultExtractorsFactory extractors = new DefaultExtractorsFactory()
                .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES);
        DataSource.Factory dsf = isSmb
                ? new SmbDataSource.Factory()
                : new DefaultDataSource.Factory(this);
        builder.setMediaSourceFactory(new DefaultMediaSourceFactory(dsf, extractors));

        player = builder.build();
        playerView.setPlayer(player);
        playerView.setKeepScreenOn(true);
        // Audio files: show the embedded cover art (ID3 picture) when present,
        // otherwise a music-note placeholder instead of a black screen.
        playerView.setDefaultArtwork(
                androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_audio));

        // If our player can't handle a file (e.g. AC3/DTS audio, DivX in .avi),
        // hand it off to VLC, which decodes everything and speaks smb:// natively.
        player.addListener(new Player.Listener() {
            @Override public void onPlayerError(androidx.media3.common.PlaybackException error) {
                openInVlc(-1); // let libVLC use the default audio track
            }
            @Override public void onMediaMetadataChanged(androidx.media3.common.MediaMetadata md) {
                updateNowPlaying(md);
            }
        });

        List<MediaItem> mediaItems = new ArrayList<>();
        for (MediaEntry e : PlaylistHolder.items) {
            mediaItems.add(new MediaItem.Builder()
                    .setUri(e.uri)
                    .setMediaId(e.uri.toString())
                    .build());
        }

        boolean haveSaved = savedWindow != C.INDEX_UNSET;
        int window = haveSaved ? savedWindow : startIndex;
        long position = haveSaved ? savedPosition : C.TIME_UNSET;
        if (window < 0 || window >= mediaItems.size()) window = 0;

        player.setMediaItems(mediaItems, window, position);
        player.setPlayWhenReady(savedPlayWhenReady);
        player.prepare();
        updateNowPlaying(player.getMediaMetadata());
    }

    /** Shows the current track's title (and artist, if tagged) on the bottom bar.
     *  Falls back to the file name when the file has no title tag. */
    private void updateNowPlaying(androidx.media3.common.MediaMetadata md) {
        if (trackTitle == null) return;
        CharSequence title = md != null ? md.title : null;
        CharSequence artist = md != null ? md.artist : null;
        if (title == null || title.length() == 0) title = currentFileName();
        trackTitle.setText(title);
        if (artist != null && artist.length() > 0) {
            trackArtist.setText(artist);
            trackArtist.setVisibility(View.VISIBLE);
        } else {
            trackArtist.setVisibility(View.GONE);
        }
    }

    private CharSequence currentFileName() {
        MediaItem item = player != null ? player.getCurrentMediaItem() : null;
        if (item == null || item.localConfiguration == null) return "";
        String s = item.localConfiguration.uri.getLastPathSegment();
        if (s == null) return "";
        try { s = android.net.Uri.decode(s); } catch (Exception ignore) {}
        int dot = s.lastIndexOf('.');
        if (dot > 0) s = s.substring(0, dot);
        return s;
    }

    /** Lets the user pick among audio tracks. Tracks ExoPlayer can't decode
     *  (AC3/DTS, marked "VLC") hand off to the in-app libVLC engine on that track. */
    private void showAudioMenu() {
        if (player == null) return;
        Tracks tracks = player.getCurrentTracks();
        final List<Tracks.Group> groups = new ArrayList<>();
        final List<Integer> indexes = new ArrayList<>();
        final List<Boolean> supported = new ArrayList<>();
        final List<Integer> ordinals = new ArrayList<>(); // position among ALL audio tracks
        final List<CharSequence> labels = new ArrayList<>();
        int checked = -1;
        int ordinal = 0;

        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int i = 0; i < g.length; i++) {
                // "supported" here means ExoPlayer can actually OUTPUT it on this box.
                // AC3/DTS/TrueHD claim support via passthrough but fail at runtime,
                // so route them to libVLC too.
                boolean sup = g.isTrackSupported(i)
                        && !isPassthroughCodec(g.getTrackFormat(i).sampleMimeType);
                if (g.isTrackSelected(i)) checked = labels.size();
                String lbl = audioLabel(g.getTrackFormat(i), ordinal);
                if (!sup) lbl += "   (VLC)";
                groups.add(g); indexes.add(i); supported.add(sup);
                ordinals.add(ordinal); labels.add(lbl);
                ordinal++;
            }
        }

        if (labels.isEmpty()) { toast("No audio tracks"); return; }
        if (labels.size() == 1) { toast("Only one audio track"); return; }

        new AlertDialog.Builder(this)
                .setTitle("Audio track")
                .setSingleChoiceItems(labels.toArray(new CharSequence[0]), checked,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) {
                                d.dismiss();
                                if (player == null) return;
                                if (supported.get(which)) {
                                    TrackSelectionOverride ov = new TrackSelectionOverride(
                                            groups.get(which).getMediaTrackGroup(), indexes.get(which));
                                    player.setTrackSelectionParameters(
                                            player.getTrackSelectionParameters().buildUpon()
                                                    .setOverrideForType(ov)
                                                    .build());
                                } else {
                                    // ExoPlayer can't decode this one -> play it in libVLC.
                                    openInVlc(ordinals.get(which));
                                }
                            }
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Codecs the box can't reliably output (passthrough fails) -> use libVLC. */
    private static boolean isPassthroughCodec(String mime) {
        return MimeTypes.AUDIO_AC3.equals(mime)
                || MimeTypes.AUDIO_E_AC3.equals(mime)
                || MimeTypes.AUDIO_E_AC3_JOC.equals(mime)
                || MimeTypes.AUDIO_AC4.equals(mime)
                || MimeTypes.AUDIO_DTS.equals(mime)
                || MimeTypes.AUDIO_DTS_HD.equals(mime)
                || MimeTypes.AUDIO_DTS_EXPRESS.equals(mime)
                || MimeTypes.AUDIO_TRUEHD.equals(mime);
    }

    private String audioLabel(Format f, int index) {
        String name = null;
        if (f.label != null && !f.label.isEmpty()) {
            name = f.label;
        } else if (f.language != null && !f.language.isEmpty()) {
            String disp = new Locale(f.language).getDisplayLanguage();
            name = (disp == null || disp.isEmpty() || disp.equalsIgnoreCase(f.language))
                    ? f.language.toUpperCase(Locale.US) : disp;
        }
        if (name == null) name = "Audio " + (index + 1);
        if (f.channelCount != Format.NO_VALUE) {
            name += (f.channelCount == 1 ? "  ·  mono"
                    : f.channelCount == 2 ? "  ·  stereo"
                    : "  ·  " + f.channelCount + "ch");
        }
        return name;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** Falls back to the in-app libVLC engine for formats ExoPlayer can't decode.
     *  audioOrdinal >= 0 asks libVLC to start on that audio track. */
    private void openInVlc(int audioOrdinal) {
        int idx = (player != null) ? player.getCurrentMediaItemIndex() : 0;
        try {
            android.content.Intent i = new android.content.Intent(this, VlcPlayerActivity.class);
            i.putExtra(VlcPlayerActivity.EXTRA_START_INDEX, idx);
            i.putExtra(VlcPlayerActivity.EXTRA_AUDIO_ORDINAL, audioOrdinal);
            startActivity(i);
            finish();
        } catch (Exception ex) {
            toast("Can't play this file");
        }
    }

    private void releasePlayer() {
        if (player != null) {
            savedWindow = player.getCurrentMediaItemIndex();
            savedPosition = player.getCurrentPosition();
            savedPlayWhenReady = player.getPlayWhenReady();
            player.release();
            player = null;
            playerView.setPlayer(null);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (player == null) initPlayer();
    }

    @Override protected void onPause() {
        super.onPause();
        releasePlayer();
    }
}

package com.mike.folderplay;

import android.content.Context;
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
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioCapabilities;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import androidx.media3.ui.PlayerView;

import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@UnstableApi
public class PlayerActivity extends AppCompatActivity {

    public static final String EXTRA_START_INDEX = "start_index";
    public static final String EXTRA_IS_SMB = "is_smb";

    private PlayerView playerView;
    private ExoPlayer player;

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
        ExoPlayer.Builder builder = new ExoPlayer.Builder(this);

        // Hardware video + bundled FFmpeg software audio decoders (AC3/DTS/E-AC3,
        // which this box can't decode natively). EXTENSION_RENDERER_MODE_ON keeps
        // hardware decoders first (so 4K video stays hardware); the audio sink
        // refuses AC3/DTS passthrough so those fall through to FFmpeg -> stereo PCM.
        NextRenderersFactory renderers = new NextRenderersFactory(this) {
            @Override
            protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput,
                                               boolean enableAudioTrackPlaybackParams) {
                // No-context builder so our stereo-only capabilities are pinned and
                // NOT overridden by the dynamic AudioCapabilitiesReceiver (the box
                // advertises 5.1 but can't open it). This forces a proper 5.1->stereo
                // downmix of FFmpeg-decoded AC3/DTS, which the box CAN output.
                return new DefaultAudioSink.Builder()
                        .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .build();
            }
        };
        renderers.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON);
        renderers.setEnableDecoderFallback(true);
        builder.setRenderersFactory(renderers);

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

        // If our player can't handle a file (e.g. AC3/DTS audio, DivX in .avi),
        // hand it off to VLC, which decodes everything and speaks smb:// natively.
        player.addListener(new Player.Listener() {
            @Override public void onPlayerError(androidx.media3.common.PlaybackException error) {
                int idx = player.getCurrentMediaItemIndex();
                MediaEntry e = (PlaylistHolder.items != null
                        && idx >= 0 && idx < PlaylistHolder.items.size())
                        ? PlaylistHolder.items.get(idx) : null;
                openInVlc(e);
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
    }

    /** Lets the user pick among multiple audio tracks (e.g. different languages). */
    private void showAudioMenu() {
        if (player == null) return;
        Tracks tracks = player.getCurrentTracks();
        final List<Tracks.Group> groups = new ArrayList<>();
        final List<Integer> indexes = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        int checked = -1;

        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                if (g.isTrackSelected(i)) checked = labels.size();
                groups.add(g);
                indexes.add(i);
                labels.add(audioLabel(g.getTrackFormat(i), labels.size()));
            }
        }

        if (labels.isEmpty()) { toast("No audio tracks"); return; }
        if (labels.size() == 1) { toast("Only one audio track"); return; }

        new AlertDialog.Builder(this)
                .setTitle("Audio track")
                .setSingleChoiceItems(labels.toArray(new CharSequence[0]), checked,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) {
                                if (player != null) {
                                    TrackSelectionOverride ov = new TrackSelectionOverride(
                                            groups.get(which).getMediaTrackGroup(), indexes.get(which));
                                    player.setTrackSelectionParameters(
                                            player.getTrackSelectionParameters().buildUpon()
                                                    .setOverrideForType(ov)
                                                    .build());
                                }
                                d.dismiss();
                            }
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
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

    private static final String VLC_PKG = "org.videolan.vlc";

    /** Hands the current file to VLC (installed on the box) for formats we can't decode. */
    private void openInVlc(@Nullable MediaEntry e) {
        if (e == null) { finish(); return; }
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            i.setPackage(VLC_PKG);
            i.setDataAndType(e.uri, "video/*");
            i.putExtra("title", e.name);
            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            finish();
        } catch (Exception ex) {
            toast("Can't play this format (needs VLC). " + e.name);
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

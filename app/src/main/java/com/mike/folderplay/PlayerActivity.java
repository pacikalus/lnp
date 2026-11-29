package com.mike.folderplay;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioCapabilities;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;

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

        // Force audio DECODING to PCM (no AC3/DTS/EAC3 passthrough). Many of these
        // boxes over-report passthrough support and then fail with
        // "Cannot create AudioTrack", which kills playback (e.g. AC3 audio in .avi).
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this) {
            @Override
            protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput,
                                               boolean enableAudioTrackPlaybackParams) {
                return new DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .build();
            }
        };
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

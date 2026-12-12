package com.pacikalus.lnp;

import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.util.VLCVideoLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The app's only player: libVLC for every file (it decodes everything itself --
 * AC3/DTS, DivX .avi, ... -- and speaks smb:// natively). Plays the shared
 * PlaylistHolder list with auto-advance and a TV-friendly bottom control bar.
 *
 * Remote, controls hidden:  OK = play/pause, Left/Right = -/+10 s,
 *                           Up/Down = show controls, MENU = audio track.
 * Remote, controls shown:   D-pad moves between buttons, BACK hides the bar.
 * Media keys work at any time.
 */
public class VlcPlayerActivity extends AppCompatActivity {

    public static final String EXTRA_START_INDEX = "start_index";

    private static final long SEEK_STEP_MS = 10_000;
    private static final long HIDE_DELAY_MS = 5_000;

    private VLCVideoLayout videoLayout;
    private TextView status, toast, trackTitle, trackArtist, timePos, timeLen;
    private View controls, audioPanel;
    private ImageView audioArt;
    private SeekBar progress;
    private ImageButton btnPlay, btnShuffle;

    private LibVLC libVlc;
    private MediaPlayer player;

    private final List<MediaEntry> items = new ArrayList<>();
    private final List<Integer> order = new ArrayList<>(); // play order (shuffle-aware)
    private int pos = 0;                                   // index into order
    private boolean shuffle = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService metaExec = Executors.newSingleThreadExecutor();
    private int metaGeneration = 0;
    private boolean released = false;
    private boolean detached = false;
    private boolean resumeOnStart = false;
    private int swallowUpKey = -1;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_vlc_player);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        videoLayout = findViewById(R.id.vlc_video);
        status = findViewById(R.id.vlc_status);
        toast = findViewById(R.id.vlc_toast);
        controls = findViewById(R.id.controls);
        audioPanel = findViewById(R.id.audio_panel);
        audioArt = findViewById(R.id.audio_art);
        trackTitle = findViewById(R.id.track_title);
        trackArtist = findViewById(R.id.track_artist);
        timePos = findViewById(R.id.time_pos);
        timeLen = findViewById(R.id.time_len);
        progress = findViewById(R.id.progress);
        btnPlay = findViewById(R.id.btn_play);
        btnShuffle = findViewById(R.id.btn_shuffle);

        findViewById(R.id.btn_prev).setOnClickListener(v -> { playPrev(); scheduleHide(); });
        findViewById(R.id.btn_rew).setOnClickListener(v -> { seekBy(-SEEK_STEP_MS); scheduleHide(); });
        btnPlay.setOnClickListener(v -> { togglePause(); scheduleHide(); });
        findViewById(R.id.btn_ffwd).setOnClickListener(v -> { seekBy(SEEK_STEP_MS); scheduleHide(); });
        findViewById(R.id.btn_next).setOnClickListener(v -> { playNext(); scheduleHide(); });
        btnShuffle.setOnClickListener(v -> { toggleShuffle(); scheduleHide(); });
        findViewById(R.id.btn_audio).setOnClickListener(v -> showAudioMenu());

        ArrayList<String> options = new ArrayList<>();
        options.add("--network-caching=2000");
        options.add("--no-sub-autodetect-file");
        libVlc = new LibVLC(this, options);
        player = new MediaPlayer(libVlc);
        player.attachViews(videoLayout, null, true, false);
        player.setEventListener(this::onVlcEvent);

        if (!loadPlaylist(getIntent())) { finish(); return; }
        playCurrent();
        showControls();
    }

    /** Reuse this player (singleTop) when something new is played while it's open. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (loadPlaylist(intent)) { playCurrent(); showControls(); }
    }

    private boolean loadPlaylist(Intent intent) {
        if (PlaylistHolder.items == null || PlaylistHolder.items.isEmpty()) return false;
        items.clear();
        items.addAll(PlaylistHolder.items);
        int start = intent.getIntExtra(EXTRA_START_INDEX, 0);
        if (start < 0 || start >= items.size()) start = 0;
        shuffle = false;
        btnShuffle.setAlpha(0.45f);
        order.clear();
        for (int i = 0; i < items.size(); i++) order.add(i);
        pos = start;
        return true;
    }

    // --- playback ---

    private void onVlcEvent(MediaPlayer.Event event) {
        switch (event.type) {
            case MediaPlayer.Event.Buffering:
                showStatus(event.getBuffering() < 100f
                        ? "Buffering " + (int) event.getBuffering() + "%" : null);
                break;
            case MediaPlayer.Event.Playing:
                showStatus(null);
                btnPlay.setImageResource(R.drawable.ic_ctl_pause);
                break;
            case MediaPlayer.Event.Paused:
                btnPlay.setImageResource(R.drawable.ic_ctl_play);
                break;
            case MediaPlayer.Event.EndReached:
                ui.post(this::playNext);
                break;
            case MediaPlayer.Event.EncounteredError:
                ui.post(() -> { showToast("Can't play this file"); playNext(); });
                break;
            default: break;
        }
    }

    private MediaEntry current() { return items.get(order.get(pos)); }

    private void playCurrent() {
        if (released || items.isEmpty()) return;
        MediaEntry e = current();
        showStatus("Opening…");
        Media media = new Media(libVlc, e.uri);
        media.addOption(":network-caching=2000");
        if ("smb".equals(e.uri.getScheme())) {
            if (!isEmpty(PlaylistHolder.smbUser)) media.addOption(":smb-user=" + PlaylistHolder.smbUser);
            if (!isEmpty(PlaylistHolder.smbPass)) media.addOption(":smb-pwd=" + PlaylistHolder.smbPass);
            if (!isEmpty(PlaylistHolder.smbDomain)) media.addOption(":smb-domain=" + PlaylistHolder.smbDomain);
        }
        player.setMedia(media);
        media.release();
        player.play();
        showNowPlaying(e);
    }

    private void playNext() {
        if (released) return;
        if (pos + 1 < order.size()) { pos++; playCurrent(); }
        else finish();
    }

    /** Restart the current item if we're past its first 3 s, else go to the previous one. */
    private void playPrev() {
        if (released) return;
        if (player.getTime() > 3000 || pos == 0) { player.setTime(0); return; }
        pos--;
        playCurrent();
    }

    private void togglePause() {
        if (player.isPlaying()) player.pause(); else player.play();
    }

    private void seekBy(long deltaMs) {
        long len = player.getLength();
        long t = Math.max(0, player.getTime() + deltaMs);
        if (len > 0) t = Math.min(t, len - 1000);
        player.setTime(t);
        updateProgress();
    }

    /** Shuffle keeps the current item playing and randomizes everything after it. */
    private void toggleShuffle() {
        int cur = order.get(pos);
        shuffle = !shuffle;
        order.clear();
        if (shuffle) {
            for (int i = 0; i < items.size(); i++) if (i != cur) order.add(i);
            Collections.shuffle(order);
            order.add(0, cur);
            pos = 0;
        } else {
            for (int i = 0; i < items.size(); i++) order.add(i);
            pos = cur;
        }
        btnShuffle.setAlpha(shuffle ? 1f : 0.45f);
        showToast(shuffle ? "Shuffle on" : "Shuffle off");
    }

    // --- now playing: title / artist / cover art ---

    private void showNowPlaying(MediaEntry e) {
        trackTitle.setText(stripExt(e.name));
        trackArtist.setVisibility(View.GONE);
        audioPanel.setVisibility(e.isVideo ? View.GONE : View.VISIBLE);
        audioArt.setImageResource(R.drawable.ic_audio);
        if (e.isVideo) return;

        // Audio: read tags + embedded picture off the UI thread.
        final int gen = ++metaGeneration;
        metaExec.execute(() -> {
            String title = null, artist = null;
            Bitmap art = null;
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            SmbMediaDataSource smb = null;
            try {
                if ("smb".equals(e.uri.getScheme())) {
                    smb = new SmbMediaDataSource(e.uri);
                    mmr.setDataSource(smb);
                } else {
                    mmr.setDataSource(this, e.uri);
                }
                title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
                byte[] pic = mmr.getEmbeddedPicture();
                if (pic != null) art = BitmapFactory.decodeByteArray(pic, 0, pic.length);
            } catch (Exception ignored) {
                // untagged / unreadable: keep the file name and placeholder
            } finally {
                try { mmr.release(); } catch (Exception ignored) { }
                if (smb != null) smb.close();
            }
            final String t = title, a = artist;
            final Bitmap b = art;
            ui.post(() -> {
                if (released || gen != metaGeneration) return;
                if (t != null && !t.isEmpty()) trackTitle.setText(t);
                if (a != null && !a.isEmpty()) {
                    trackArtist.setText(a);
                    trackArtist.setVisibility(View.VISIBLE);
                }
                if (b != null) audioArt.setImageBitmap(b);
            });
        });
    }

    private static String stripExt(String s) {
        if (s == null) return "";
        int dot = s.lastIndexOf('.');
        return dot > 0 ? s.substring(0, dot) : s;
    }

    // --- control bar ---

    private boolean controlsVisible() { return controls.getVisibility() == View.VISIBLE; }

    private void showControls() {
        if (!controlsVisible()) {
            controls.setVisibility(View.VISIBLE);
            btnPlay.requestFocus();
        }
        updateProgress();
        ui.removeCallbacks(progressTick);
        ui.post(progressTick);
        scheduleHide();
    }

    private void hideControls() {
        controls.setVisibility(View.GONE);
        ui.removeCallbacks(hideRunnable);
        ui.removeCallbacks(progressTick);
    }

    private void scheduleHide() {
        ui.removeCallbacks(hideRunnable);
        ui.postDelayed(hideRunnable, HIDE_DELAY_MS);
    }

    private final Runnable hideRunnable = new Runnable() {
        @Override public void run() {
            // Stay up while paused, so it's obvious why nothing is moving.
            if (player != null && !player.isPlaying()) { scheduleHide(); return; }
            hideControls();
        }
    };

    private final Runnable progressTick = new Runnable() {
        @Override public void run() {
            updateProgress();
            if (controlsVisible()) ui.postDelayed(this, 500);
        }
    };

    private void updateProgress() {
        if (player == null) return;
        long t = Math.max(0, player.getTime());
        long len = Math.max(0, player.getLength());
        timePos.setText(fmt(t));
        timeLen.setText(len > 0 ? fmt(len) : "--:--");
        progress.setProgress(len > 0 ? (int) (t * 1000 / len) : 0);
    }

    private static String fmt(long ms) {
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
                     : String.format(Locale.US, "%d:%02d", m, sec);
    }

    // --- remote control ---

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (player == null || released) return super.dispatchKeyEvent(ev);
        int k = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;

        // A key we acted on at DOWN: don't let its UP click whatever got focus.
        if (!down && k == swallowUpKey) { swallowUpKey = -1; return true; }

        switch (k) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (down) handleMediaKey(k, ev.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_CAPTIONS:
                if (down && ev.getRepeatCount() == 0) showAudioMenu();
                return true;
            default: break;
        }

        if (controlsVisible()) {
            if (k == KeyEvent.KEYCODE_BACK) {
                if (down) { hideControls(); swallowUpKey = k; }
                return true;
            }
            scheduleHide();
            return super.dispatchKeyEvent(ev);
        }

        // Controls hidden: shortcuts.
        if (!down) return super.dispatchKeyEvent(ev);
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (ev.getRepeatCount() == 0) togglePause();
                showControls();
                swallowUpKey = k;
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                seekBy(-SEEK_STEP_MS);
                showControls();
                swallowUpKey = k;
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                seekBy(SEEK_STEP_MS);
                showControls();
                swallowUpKey = k;
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                showControls();
                swallowUpKey = k;
                return true;
            default:
                return super.dispatchKeyEvent(ev);
        }
    }

    private void handleMediaKey(int k, int repeat) {
        switch (k) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (repeat == 0) togglePause();
                break;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                player.play();
                break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                player.pause();
                break;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                seekBy(SEEK_STEP_MS);
                break;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                seekBy(-SEEK_STEP_MS);
                break;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                if (repeat == 0) playNext();
                break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (repeat == 0) playPrev();
                break;
        }
        showControls();
    }

    // --- audio tracks ---

    /** Switch among the file's audio tracks (e.g. different languages). */
    private void showAudioMenu() {
        if (player == null) return;
        MediaPlayer.TrackDescription[] tracks = player.getAudioTracks();
        if (tracks == null || tracks.length == 0) { showToast("No audio tracks"); return; }

        final int[] ids = new int[tracks.length];
        final CharSequence[] names = new CharSequence[tracks.length];
        int current = player.getAudioTrack();
        int checked = -1;
        for (int i = 0; i < tracks.length; i++) {
            ids[i] = tracks[i].id;
            names[i] = tracks[i].name != null ? tracks[i].name : ("Track " + tracks[i].id);
            if (tracks[i].id == current) checked = i;
        }
        ui.removeCallbacks(hideRunnable);
        new AlertDialog.Builder(this)
                .setTitle("Audio track")
                .setSingleChoiceItems(names, checked, (DialogInterface d, int which) -> {
                    if (player != null) {
                        player.setAudioTrack(ids[which]);
                        showToast(names[which].toString());
                    }
                    d.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(d -> { if (controlsVisible()) scheduleHide(); })
                .show();
    }

    // --- small overlays ---

    private static boolean isEmpty(String s) { return s == null || s.isEmpty(); }

    private void showStatus(@Nullable String s) {
        if (s == null) { status.setVisibility(View.GONE); }
        else { status.setText(s); status.setVisibility(View.VISIBLE); }
    }

    private void showToast(String s) {
        toast.setText(s);
        toast.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideToast);
        ui.postDelayed(hideToast, 2500);
    }

    private final Runnable hideToast = () -> toast.setVisibility(View.GONE);

    // --- lifecycle ---

    /** Leaving the screen (Home, another app) pauses; coming back resumes. */
    @Override protected void onStart() {
        super.onStart();
        if (detached && player != null) {
            player.attachViews(videoLayout, null, true, false);
            detached = false;
            if (resumeOnStart) player.play();
            showControls();
        }
    }

    @Override protected void onStop() {
        super.onStop();
        if (isFinishing()) { releasePlayer(); return; }
        if (player != null && !released) {
            resumeOnStart = player.isPlaying();
            player.pause();
            player.detachViews();
            detached = true;
        }
    }

    private void releasePlayer() {
        if (released) return;
        released = true;
        ui.removeCallbacksAndMessages(null);
        metaExec.shutdownNow();
        try { if (player != null) { player.setEventListener(null); player.stop(); player.detachViews(); player.release(); } } catch (Exception ignored) {}
        try { if (libVlc != null) libVlc.release(); } catch (Exception ignored) {}
        player = null; libVlc = null;
    }

    @Override protected void onDestroy() {
        releasePlayer();
        super.onDestroy();
    }
}

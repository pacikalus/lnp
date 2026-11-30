package com.pacikalus.lnp;

import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.util.VLCVideoLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * In-app libVLC player used as the fallback engine for files ExoPlayer can't
 * decode (AC3/DTS audio, DivX in .avi, etc.). Plays the shared PlaylistHolder
 * list with auto-advance. No external VLC app involved.
 */
public class VlcPlayerActivity extends AppCompatActivity {

    public static final String EXTRA_START_INDEX = "start_index";
    public static final String EXTRA_AUDIO_ORDINAL = "audio_ordinal";

    private VLCVideoLayout videoLayout;
    private TextView status;
    private TextView toast;

    private LibVLC libVlc;
    private MediaPlayer player;

    private final List<MediaEntry> items = new ArrayList<>();
    private int index = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean released = false;
    private boolean hinted = false;
    private int pendingAudioOrdinal = -1;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_vlc_player);
        videoLayout = findViewById(R.id.vlc_video);
        status = findViewById(R.id.vlc_status);
        toast = findViewById(R.id.vlc_toast);

        if (PlaylistHolder.items == null || PlaylistHolder.items.isEmpty()) { finish(); return; }
        items.addAll(PlaylistHolder.items);
        index = getIntent().getIntExtra(EXTRA_START_INDEX, 0);
        if (index < 0 || index >= items.size()) index = 0;
        pendingAudioOrdinal = getIntent().getIntExtra(EXTRA_AUDIO_ORDINAL, -1);

        ArrayList<String> options = new ArrayList<>();
        options.add("--network-caching=1500");
        options.add("--no-sub-autodetect-file");
        libVlc = new LibVLC(this, options);
        player = new MediaPlayer(libVlc);
        player.attachViews(videoLayout, null, true, false);

        player.setEventListener(new MediaPlayer.EventListener() {
            @Override public void onEvent(MediaPlayer.Event event) {
                switch (event.type) {
                    case MediaPlayer.Event.Buffering:
                        showStatus(event.getBuffering() < 100f
                                ? "Buffering " + (int) event.getBuffering() + "%" : null);
                        break;
                    case MediaPlayer.Event.Playing:
                        showStatus(null);
                        if (!hinted) { hinted = true; showToast("MENU = audio track"); }
                        if (pendingAudioOrdinal >= 0) {
                            final int ord = pendingAudioOrdinal;
                            pendingAudioOrdinal = -1;
                            ui.postDelayed(new Runnable() {
                                @Override public void run() { applyAudioOrdinal(ord); }
                            }, 400);
                        }
                        break;
                    case MediaPlayer.Event.EndReached:
                        ui.post(new Runnable() { @Override public void run() { playNext(); } });
                        break;
                    case MediaPlayer.Event.EncounteredError:
                        ui.post(new Runnable() { @Override public void run() {
                            showToast("Can't play this file"); playNext();
                        }});
                        break;
                    default: break;
                }
            }
        });

        playAt(index);
    }

    private void playAt(int i) {
        if (i < 0 || i >= items.size()) { finish(); return; }
        index = i;
        MediaEntry e = items.get(i);
        showToast(e.name);
        showStatus("Opening…");
        Media media = new Media(libVlc, e.uri);
        media.addOption(":network-caching=1500");
        if ("smb".equals(e.uri.getScheme())) {
            if (!isEmpty(PlaylistHolder.smbUser)) media.addOption(":smb-user=" + PlaylistHolder.smbUser);
            if (!isEmpty(PlaylistHolder.smbPass)) media.addOption(":smb-pwd=" + PlaylistHolder.smbPass);
            if (!isEmpty(PlaylistHolder.smbDomain)) media.addOption(":smb-domain=" + PlaylistHolder.smbDomain);
        }
        player.setMedia(media);
        media.release();
        player.play();
    }

    private void playNext() {
        if (released) return;
        if (index + 1 < items.size()) playAt(index + 1);
        else finish();
    }

    private void playPrev() {
        if (index > 0) playAt(index - 1);
    }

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
    private final Runnable hideToast = new Runnable() {
        @Override public void run() { toast.setVisibility(View.GONE); }
    };

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (player == null) return super.onKeyDown(keyCode, event);
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (player.isPlaying()) player.pause(); else player.play();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                player.setTime(Math.max(0, player.getTime() - 10000));
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                player.setTime(player.getTime() + 10000);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                playNext();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                playPrev();
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_CAPTIONS:
                showAudioMenu();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    /** Selects the Nth real audio track (as ordered in the file), used when the
     *  user picked an ExoPlayer-unsupported track before handing off to libVLC. */
    private void applyAudioOrdinal(int ordinal) {
        if (player == null) return;
        MediaPlayer.TrackDescription[] tracks = player.getAudioTracks();
        if (tracks == null) return;
        int n = 0;
        for (MediaPlayer.TrackDescription t : tracks) {
            if (t.id < 0) continue; // skip the "Disable" entry
            if (n == ordinal) { player.setAudioTrack(t.id); return; }
            n++;
        }
    }

    /** Switch among the file's audio tracks (e.g. different languages). */
    private void showAudioMenu() {
        if (player == null) return;
        MediaPlayer.TrackDescription[] tracks = player.getAudioTracks();
        if (tracks == null || tracks.length == 0) { showToast("No audio tracks"); return; }

        final int[] ids = new int[tracks.length];
        CharSequence[] names = new CharSequence[tracks.length];
        int current = player.getAudioTrack();
        int checked = -1;
        for (int i = 0; i < tracks.length; i++) {
            ids[i] = tracks[i].id;
            names[i] = tracks[i].name != null ? tracks[i].name : ("Track " + tracks[i].id);
            if (tracks[i].id == current) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Audio track")
                .setSingleChoiceItems(names, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (player != null) {
                            player.setAudioTrack(ids[which]);
                            showToast(names[which].toString());
                        }
                        d.dismiss();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void releasePlayer() {
        if (released) return;
        released = true;
        try { if (player != null) { player.stop(); player.detachViews(); player.release(); } } catch (Exception ignored) {}
        try { if (libVlc != null) libVlc.release(); } catch (Exception ignored) {}
        player = null; libVlc = null;
    }

    @Override protected void onStop() {
        super.onStop();
        if (isFinishing()) releasePlayer();
    }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        releasePlayer();
        super.onDestroy();
    }
}

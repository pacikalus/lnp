package com.pacikalus.lnp;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Folder browser. Lists one directory level at a time (fast, no deep scan).
 * Entering a folder drills in; the per-folder "Play" button (or "Play This
 * Folder") recursively scans only that folder into a playlist and plays it.
 */
public class BrowseActivity extends AppCompatActivity implements BrowseEntryAdapter.Listener {

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_TREE_URI = "tree_uri";
    public static final String EXTRA_SMB_HOST = "smb_host";
    public static final String EXTRA_SMB_SHARE = "smb_share";
    public static final String EXTRA_SMB_PATH = "smb_path";
    public static final String MODE_LOCAL = "local";
    public static final String MODE_SMB = "smb";

    private static final int GRID_SPANS = 5;

    private RecyclerView list;
    private TextView status;
    private TextView countView;
    private TextView titleView;
    private Button btnView;
    private Button btnPlayFolder;
    private Button btnUp;
    private Button btnSave;

    private BrowseEntryAdapter adapter;
    private final List<DirEntry> entries = new ArrayList<>();
    private boolean grid = false;
    private boolean smbMode = false;

    // source
    private Uri treeUri;
    private String host, share;

    // navigation
    private static final class Level {
        final String key;   // local: document id; smb: backslash path ("" = root)
        final String label;
        Level(String key, String label) { this.key = key; this.label = label; }
    }
    private final Deque<Level> stack = new ArrayDeque<>();

    private volatile boolean cancelled = false;
    private volatile int loadToken = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_browse);

        list = findViewById(R.id.list);
        status = findViewById(R.id.status);
        countView = findViewById(R.id.count);
        titleView = findViewById(R.id.title);
        btnView = findViewById(R.id.btnView);
        btnPlayFolder = findViewById(R.id.btnPlayAll);
        btnUp = findViewById(R.id.btnUp);
        btnSave = findViewById(R.id.btnSave);

        adapter = new BrowseEntryAdapter(entries, this);
        applyLayoutManager();
        list.setAdapter(adapter);

        btnView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleView(); }
        });
        btnPlayFolder.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { playCurrentFolder(); }
        });
        btnUp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goUp(); }
        });
        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { promptSavePlaylist(); }
        });

        String mode = getIntent().getStringExtra(EXTRA_MODE);
        smbMode = MODE_SMB.equals(mode);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title == null) title = getString(R.string.app_name);

        String rootKey;
        if (smbMode) {
            host = getIntent().getStringExtra(EXTRA_SMB_HOST);
            share = getIntent().getStringExtra(EXTRA_SMB_SHARE);
            String path = getIntent().getStringExtra(EXTRA_SMB_PATH);
            rootKey = path == null ? "" : path;
        } else {
            String uriStr = getIntent().getStringExtra(EXTRA_TREE_URI);
            if (uriStr == null) { finish(); return; }
            treeUri = Uri.parse(uriStr);
            rootKey = DocumentsContract.getTreeDocumentId(treeUri);
        }
        stack.push(new Level(rootKey, title));
        loadLevel();
    }

    // --- Listing one level ---

    /** Go up to the parent folder (same as Back, but a visible button). */
    private void goUp() {
        if (stack.size() > 1) {
            stack.pop();
            loadLevel();
        }
    }

    private void loadLevel() {
        final Level cur = stack.peek();
        if (cur == null) return;
        btnUp.setVisibility(stack.size() > 1 ? View.VISIBLE : View.GONE);
        titleView.setText(cur.label);
        PlaylistHolder.title = cur.label;
        countView.setText("");
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.loading);
        entries.clear();
        adapter.notifyDataSetChanged();

        final int token = ++loadToken;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<DirEntry> result;
                final String error;
                if (smbMode) {
                    SmbScanner.ListResult r = SmbScanner.list(host, share, cur.key);
                    result = r.entries;
                    error = r.error;
                } else {
                    result = MediaScanner.listDir(getContentResolver(), treeUri, cur.key);
                    error = null;
                }
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (cancelled || token != loadToken) return;
                        onLevelLoaded(result, error);
                    }
                });
            }
        }, "level-load").start();
    }

    private void onLevelLoaded(List<DirEntry> list, @Nullable String error) {
        entries.clear();
        entries.addAll(list);
        adapter.notifyDataSetChanged();

        int folders = 0;
        for (DirEntry e : entries) if (e.isDir) folders++;
        int files = entries.size() - folders;

        if (entries.isEmpty()) {
            status.setVisibility(View.VISIBLE);
            status.setText(error != null ? error : getString(R.string.empty_folder));
            countView.setText("");
            btnPlayFolder.setEnabled(false);
        } else {
            status.setVisibility(View.GONE);
            countView.setText(getString(R.string.level_count, folders, files));
            btnPlayFolder.setEnabled(true);
            this.list.requestFocus();
        }
    }

    // --- Browser callbacks ---

    @Override
    public void onEnter(DirEntry dir) {
        String key = smbMode ? dir.smbPath : dir.localDocId;
        stack.push(new Level(key, dir.name));
        loadLevel();
    }

    @Override
    public void onPlayDir(DirEntry dir) {
        String key = smbMode ? dir.smbPath : dir.localDocId;
        startPlayScan(key, dir.name);
    }

    @Override
    public void onPlayFile(int position) {
        // Play the files in the current level, starting at the clicked one.
        List<MediaEntry> files = new ArrayList<>();
        for (DirEntry e : entries) if (!e.isDir) files.add(e.file);
        if (files.isEmpty()) return;

        int startIndex = 0;
        DirEntry clicked = entries.get(position);
        for (int i = 0; i < files.size(); i++) {
            if (files.get(i) == clicked.file) { startIndex = i; break; }
        }
        Level cur = stack.peek();
        PlaylistHolder.set(cur != null ? cur.label : getString(R.string.app_name), files);
        launchPlayer(startIndex);
    }

    private void playCurrentFolder() {
        Level cur = stack.peek();
        if (cur == null) return;
        startPlayScan(cur.key, cur.label);
    }

    // --- Recursive scan of one selected folder, for play or save ---

    private interface ScanDone { void onScan(List<MediaEntry> found, String error); }

    private void scanFolder(final String key, final String label, final ScanDone cb) {
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.scanning);
        final int token = ++loadToken;

        new Thread(new Runnable() {
            @Override public void run() {
                final List<MediaEntry> found;
                final String error;
                MediaScanner.Progress progress = new MediaScanner.Progress() {
                    @Override public void onCount(final int n) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (!cancelled && token == loadToken) {
                                    status.setText(getString(R.string.scanning) + "  " + n);
                                }
                            }
                        });
                    }
                    @Override public boolean isCancelled() { return cancelled || token != loadToken; }
                };

                if (smbMode) {
                    SmbScanner.Result r = SmbScanner.scan(host, share, key, progress);
                    found = r.items;
                    error = r.error;
                } else {
                    found = MediaScanner.scanFrom(getContentResolver(), treeUri, key, label, progress);
                    error = null;
                }

                ui.post(new Runnable() {
                    @Override public void run() {
                        if (cancelled || token != loadToken) return;
                        cb.onScan(found, error);
                    }
                });
            }
        }, "folder-scan").start();
    }

    private void startPlayScan(final String key, final String label) {
        scanFolder(key, label, new ScanDone() {
            @Override public void onScan(List<MediaEntry> found, String error) {
                if (found.isEmpty()) {
                    status.setVisibility(View.VISIBLE);
                    status.setText(error != null ? error : getString(R.string.no_media));
                } else {
                    PlaylistHolder.set(label, found);
                    launchPlayer(0);
                    loadLevel(); // restore listing when the user returns
                }
            }
        });
    }

    // --- Save the current folder as a playlist ---

    private void promptSavePlaylist() {
        final Level cur = stack.peek();
        if (cur == null) return;
        final EditText in = new EditText(this);
        in.setText(cur.label);
        in.setSelection(in.getText().length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.save_playlist_title)
                .setView(in)
                .setPositiveButton(android.R.string.ok, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String name = in.getText().toString().trim();
                        if (name.isEmpty()) name = cur.label;
                        savePlaylist(cur.key, cur.label, name);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void savePlaylist(String key, String label, final String name) {
        scanFolder(key, label, new ScanDone() {
            @Override public void onScan(List<MediaEntry> found, String error) {
                loadLevel(); // restore listing (scanFolder changed status)
                if (found.isEmpty()) {
                    Toast.makeText(BrowseActivity.this,
                            error != null ? error : getString(R.string.no_media_to_save),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                FavoritesStore store = new FavoritesStore(BrowseActivity.this);
                store.add(Favorite.playlist(store.newId(), name, found,
                        PlaylistHolder.smbUser, PlaylistHolder.smbPass, PlaylistHolder.smbDomain));
                Toast.makeText(BrowseActivity.this,
                        getString(R.string.saved_playlist, name, found.size()),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void launchPlayer(int startIndex) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra(PlayerActivity.EXTRA_START_INDEX, startIndex);
        i.putExtra(PlayerActivity.EXTRA_IS_SMB, smbMode);
        startActivity(i);
    }

    // --- View toggle & navigation ---

    private void toggleView() {
        grid = !grid;
        btnView.setText(grid ? R.string.view_list : R.string.view_grid);
        applyLayoutManager();
        adapter.setGrid(grid);
    }

    private void applyLayoutManager() {
        if (grid) {
            list.setLayoutManager(new GridLayoutManager(this, GRID_SPANS));
        } else {
            list.setLayoutManager(new LinearLayoutManager(this));
        }
    }

    @Override
    public void onBackPressed() {
        if (stack.size() > 1) {
            stack.pop();
            loadLevel();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        cancelled = true;
        super.onDestroy();
    }
}

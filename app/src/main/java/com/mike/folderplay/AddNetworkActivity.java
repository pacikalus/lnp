package com.mike.folderplay;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Adds an SMB share as a favorite by browsing the network:
 * scan hosts (port 445) -> list the host's shares -> drill into folders
 * (folders only) -> "Use This Folder".
 */
public class AddNetworkActivity extends AppCompatActivity {

    private static final int SCAN = 0, SHARES = 1, FOLDERS = 2;

    private TextView title, status;
    private Button btnPrimary, btnSecondary;
    private RecyclerView list;

    private final List<PickAdapter.Row> rows = new ArrayList<>();
    private PickAdapter adapter;

    private int state = SCAN;
    private String selectedHost;     // ip to connect
    private String hostName;         // resolved name or ip for labels
    private String selectedShare;
    private final Deque<String> folderStack = new ArrayDeque<>();
    private String curUser = "", curPass = "", curDomain = "";

    private FavoritesStore store;
    private volatile boolean cancelled = false;
    private volatile int token = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_addnetwork);
        store = new FavoritesStore(this);

        title = findViewById(R.id.title);
        status = findViewById(R.id.status);
        btnPrimary = findViewById(R.id.btnPrimary);
        btnSecondary = findViewById(R.id.btnSecondary);
        list = findViewById(R.id.list);

        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new PickAdapter(rows);
        list.setAdapter(adapter);

        showScan();
    }

    private void setRows(List<PickAdapter.Row> newRows) {
        rows.clear();
        if (newRows != null) rows.addAll(newRows);
        adapter.notifyDataSetChanged();
        if (!rows.isEmpty()) list.requestFocus();
    }

    // ---------- SCAN ----------

    private void showScan() {
        state = SCAN;
        title.setText(R.string.add_network);
        btnPrimary.setVisibility(View.GONE);
        btnSecondary.setVisibility(View.VISIBLE);
        btnSecondary.setText(R.string.enter_ip);
        btnSecondary.setOnClickListener(v -> promptIp());
        btnSecondary.requestFocus();
        status.setText(R.string.scanning_net);
        setRows(null);

        final int t = ++token;
        new Thread(() -> {
            final List<NetworkScanner.Host> hosts = NetworkScanner.scan(new NetworkScanner.Progress() {
                @Override public void onProgress(final int done, final int total) {
                    ui.post(() -> {
                        if (!cancelled && t == token)
                            status.setText(getString(R.string.scanning_net) + "  " + done + "/" + total);
                    });
                }
                @Override public boolean isCancelled() { return cancelled || t != token; }
            });
            ui.post(() -> {
                if (cancelled || t != token) return;
                List<PickAdapter.Row> r = new ArrayList<>();
                for (final NetworkScanner.Host h : hosts) {
                    r.add(new PickAdapter.Row(R.drawable.ic_smb, h.display(),
                            getString(R.string.tap_shares),
                            () -> openHost(h.ip, h.name != null ? h.name : h.ip)));
                }
                status.setText(hosts.isEmpty()
                        ? getString(R.string.no_hosts)
                        : getString(R.string.hosts_found, hosts.size()));
                setRows(r);
            });
        }, "net-scan").start();
    }

    // ---------- SHARES ----------

    private void openHost(String ip, String name) {
        selectedHost = ip;
        hostName = name;
        state = SHARES;
        title.setText(name);
        btnPrimary.setVisibility(View.VISIBLE);
        btnPrimary.setText(R.string.login);
        btnPrimary.setOnClickListener(v -> promptLogin());
        btnSecondary.setVisibility(View.VISIBLE);
        btnSecondary.setText(R.string.type_share);
        btnSecondary.setOnClickListener(v -> promptShare());
        status.setText(R.string.finding_shares);
        setRows(null);

        final int t = ++token;
        new Thread(() -> {
            final SmbShares.Result res = SmbShares.list(ip);
            ui.post(() -> {
                if (cancelled || t != token) return;
                // Host refused anonymous access and we have no credentials yet -> ask now.
                if (res.shares.isEmpty() && res.authRequired && curUser.isEmpty()) {
                    status.setText(R.string.needs_login);
                    setRows(null);
                    promptLogin();
                    return;
                }
                List<PickAdapter.Row> r = new ArrayList<>();
                for (final String sh : res.shares) {
                    r.add(new PickAdapter.Row(R.drawable.ic_folder, sh,
                            getString(R.string.tap_browse), () -> openShare(sh)));
                }
                status.setText(res.shares.isEmpty()
                        ? getString(R.string.no_shares)
                        : getString(R.string.select_share));
                setRows(r);
            });
        }, "share-enum").start();
    }

    // ---------- FOLDERS (folders only) ----------

    private void openShare(String share) {
        selectedShare = share;
        folderStack.clear();
        folderStack.push("");
        showFolders();
    }

    private void showFolders() {
        state = FOLDERS;
        final String path = folderStack.peek();
        String shown = hostName + " / " + selectedShare
                + (path == null || path.isEmpty() ? "" : " / " + path.replace('\\', '/'));
        title.setText(shown);

        btnPrimary.setVisibility(View.VISIBLE);
        btnPrimary.setText(R.string.use_this_folder);
        btnPrimary.setOnClickListener(v -> useCurrentFolder());
        btnSecondary.setVisibility(View.GONE);
        btnPrimary.requestFocus();
        status.setText(R.string.loading);
        setRows(null);

        final int t = ++token;
        new Thread(() -> {
            final SmbScanner.ListResult res = SmbScanner.list(selectedHost, selectedShare, path);
            ui.post(() -> {
                if (cancelled || t != token) return;
                List<PickAdapter.Row> r = new ArrayList<>();
                int folders = 0;
                for (final DirEntry e : res.entries) {
                    if (!e.isDir) continue; // folders only
                    folders++;
                    r.add(new PickAdapter.Row(R.drawable.ic_folder, e.name, null,
                            () -> { folderStack.push(e.smbPath); showFolders(); }));
                }
                if (res.error != null) status.setText(res.error);
                else status.setText(getString(R.string.folders_hint, folders));
                setRows(r);
                if (rows.isEmpty()) btnPrimary.requestFocus();
            });
        }, "folder-list").start();
    }

    private void useCurrentFolder() {
        final String path = folderStack.peek() == null ? "" : folderStack.peek();
        String label = selectedShare + " @ " + hostName
                + (path.isEmpty() ? "" : "/" + path.replace('\\', '/'));
        store.add(Favorite.smb(store.newId(), label, selectedHost, selectedShare, path,
                curUser, curPass, curDomain));
        Toast.makeText(this, getString(R.string.added_fav, label), Toast.LENGTH_SHORT).show();
        finish();
    }

    private void promptLogin() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 0);
        final EditText user = new EditText(this);
        user.setHint(R.string.username);
        user.setInputType(InputType.TYPE_CLASS_TEXT);
        user.setText(curUser);
        final EditText pass = new EditText(this);
        pass.setHint(R.string.password);
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(user);
        box.addView(pass);
        new AlertDialog.Builder(this)
                .setTitle(R.string.login)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    curUser = user.getText().toString().trim();
                    curPass = pass.getText().toString();
                    SmbConnect.register(selectedHost, curUser, curPass, curDomain);
                    openHost(selectedHost, hostName); // re-enumerate as this user
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---------- manual entry ----------

    private void promptIp() {
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_TEXT);
        String local = NetworkScanner.localIpv4();
        if (local != null) in.setText(local.substring(0, local.lastIndexOf('.') + 1));
        in.setSelection(in.getText().length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.enter_ip)
                .setView(in)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String ip = in.getText().toString().trim();
                    if (!ip.isEmpty()) openHost(ip, ip);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void promptShare() {
        final EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this)
                .setTitle(R.string.type_share)
                .setView(in)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String sh = in.getText().toString().trim();
                    if (!sh.isEmpty()) openShare(sh);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public void onBackPressed() {
        if (state == FOLDERS) {
            if (folderStack.size() > 1) { folderStack.pop(); showFolders(); }
            else openHost(selectedHost, hostName); // back to shares
        } else if (state == SHARES) {
            showScan();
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

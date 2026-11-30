package com.pacikalus.lnp;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.documentfile.provider.DocumentFile;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity implements FavoriteAdapter.Listener {

    private static final int REQ_OPEN_TREE = 101;

    private FavoritesStore store;
    private RecyclerView favList;
    private TextView empty;
    private Button btnAddLocal;
    private FavoriteAdapter adapter;
    private final List<Favorite> favorites = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new FavoritesStore(this);

        favList = findViewById(R.id.favList);
        empty = findViewById(R.id.empty);
        btnAddLocal = findViewById(R.id.btnAddLocal);

        favList.setLayoutManager(new LinearLayoutManager(this));
        adapter = new FavoriteAdapter(favorites, this);
        favList.setAdapter(adapter);

        btnAddLocal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openLocalFolder(); }
        });
        findViewById(R.id.btnAddNetwork).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, AddNetworkActivity.class));
            }
        });

        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        favorites.clear();
        favorites.addAll(store.getAll());
        adapter.notifyDataSetChanged();
        boolean has = !favorites.isEmpty();
        empty.setVisibility(has ? View.GONE : View.VISIBLE);
        favList.setVisibility(has ? View.VISIBLE : View.GONE);
        if (has) favList.requestFocus(); else btnAddLocal.requestFocus();
    }

    // --- Favorite actions ---

    @Override
    public void onOpen(Favorite f) {
        if (f.isPlaylist()) {
            Intent p = new Intent(this, PlaylistActivity.class);
            p.putExtra(PlaylistActivity.EXTRA_ID, f.id);
            startActivity(p);
            return;
        }
        Intent b = new Intent(this, BrowseActivity.class);
        b.putExtra(BrowseActivity.EXTRA_TITLE, f.label);
        if (f.isSmb()) {
            // Make this favorite's credentials (if any) available to the SMB layer
            // (smbj) and to the in-app VLC fallback engine.
            SmbConnect.register(f.host, f.username, f.password, f.domain);
            PlaylistHolder.smbUser = f.username;
            PlaylistHolder.smbPass = f.password;
            PlaylistHolder.smbDomain = f.domain;
            b.putExtra(BrowseActivity.EXTRA_MODE, BrowseActivity.MODE_SMB);
            b.putExtra(BrowseActivity.EXTRA_SMB_HOST, f.host);
            b.putExtra(BrowseActivity.EXTRA_SMB_SHARE, f.share);
            b.putExtra(BrowseActivity.EXTRA_SMB_PATH, f.path);
        } else {
            PlaylistHolder.smbUser = PlaylistHolder.smbPass = PlaylistHolder.smbDomain = "";
            b.putExtra(BrowseActivity.EXTRA_MODE, BrowseActivity.MODE_LOCAL);
            b.putExtra(BrowseActivity.EXTRA_TREE_URI, f.treeUri);
        }
        startActivity(b);
    }

    @Override
    public void onRemove(Favorite f) {
        store.remove(f.id);
        Toast.makeText(this, "Removed " + f.label, Toast.LENGTH_SHORT).show();
        reload();
    }

    // --- Adding a local folder ---

    private void openLocalFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_OPEN_TREE);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available on this device.",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN_TREE && resultCode == RESULT_OK && data != null) {
            Uri tree = data.getData();
            if (tree == null) return;
            try {
                getContentResolver().takePersistableUriPermission(
                        tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) { }

            String treeStr = tree.toString();
            String name = null;
            try {
                DocumentFile root = DocumentFile.fromTreeUri(this, tree);
                if (root != null) name = root.getName();
            } catch (Exception ignored) { }
            if (name == null) name = "Local folder";

            if (!store.hasLocal(treeStr)) {
                store.add(Favorite.local(store.newId(), name, treeStr));
            }
            reload();

            // Open it right away.
            Favorite f = Favorite.local("", name, treeStr);
            onOpen(f);
        }
    }
}

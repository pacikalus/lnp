package com.pacikalus.lnp;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Opens a saved playlist: play / shuffle, play from an item, or remove items. */
public class PlaylistActivity extends AppCompatActivity implements PlaylistItemAdapter.Listener {

    public static final String EXTRA_ID = "playlist_id";

    private FavoritesStore store;
    private Favorite fav;
    private TextView titleView, countView, empty;
    private Button btnPlay, btnShuffle;
    private RecyclerView list;
    private PlaylistItemAdapter adapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_playlist);

        store = new FavoritesStore(this);
        String id = getIntent().getStringExtra(EXTRA_ID);
        fav = id != null ? store.get(id) : null;
        if (fav == null || !fav.isPlaylist()) { finish(); return; }
        if (fav.items == null) fav.items = new ArrayList<>();

        titleView = findViewById(R.id.title);
        countView = findViewById(R.id.count);
        empty = findViewById(R.id.empty);
        btnPlay = findViewById(R.id.btnPlay);
        btnShuffle = findViewById(R.id.btnShuffle);
        list = findViewById(R.id.list);

        titleView.setText(fav.label);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new PlaylistItemAdapter(fav.items, this);
        list.setAdapter(adapter);

        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { play(0, false); }
        });
        btnShuffle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { play(0, true); }
        });

        refreshMeta();
    }

    private void refreshMeta() {
        int n = fav.items.size();
        countView.setText(getString(R.string.playlist_tracks, n));
        boolean has = n > 0;
        empty.setVisibility(has ? View.GONE : View.VISIBLE);
        list.setVisibility(has ? View.VISIBLE : View.GONE);
        btnPlay.setEnabled(has);
        btnShuffle.setEnabled(has);
    }

    @Override
    public void onPlayFrom(int position) { play(position, false); }

    @Override
    public void onRemove(int position) {
        if (position < 0 || position >= fav.items.size()) return;
        fav.items.remove(position);
        store.update(fav);
        adapter.notifyItemRemoved(position);
        adapter.notifyItemRangeChanged(position, adapter.getItemCount());
        refreshMeta();
    }

    private void play(int startIndex, boolean shuffle) {
        if (fav.items.isEmpty()) return;
        List<MediaEntry> playlist = new ArrayList<>(fav.items);
        if (shuffle) Collections.shuffle(playlist);
        if (startIndex < 0 || startIndex >= playlist.size()) startIndex = 0;

        boolean smb = "smb".equals(playlist.get(0).uri.getScheme());
        PlaylistHolder.smbUser = fav.username == null ? "" : fav.username;
        PlaylistHolder.smbPass = fav.password == null ? "" : fav.password;
        PlaylistHolder.smbDomain = fav.domain == null ? "" : fav.domain;
        if (smb) {
            Set<String> hosts = new HashSet<>();
            for (MediaEntry e : playlist) {
                String h = e.uri.getHost();
                if (h != null && hosts.add(h)) {
                    SmbConnect.register(h, fav.username, fav.password, fav.domain);
                }
            }
        }

        PlaylistHolder.set(fav.label, playlist);
        Intent i = new Intent(this, VlcPlayerActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra(VlcPlayerActivity.EXTRA_START_INDEX, shuffle ? 0 : startIndex);
        startActivity(i);
    }
}

package com.pacikalus.lnp;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class FavoriteAdapter extends RecyclerView.Adapter<FavoriteAdapter.VH> {

    public interface Listener {
        void onOpen(Favorite f);
        void onRemove(Favorite f);
    }

    private final List<Favorite> items;
    private final Listener listener;

    public FavoriteAdapter(List<Favorite> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_favorite, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        final Favorite f = items.get(position);
        h.label.setText(f.label);
        if (f.isPlaylist()) {
            h.icon.setImageResource(R.drawable.ic_playlist);
            int n = f.items == null ? 0 : f.items.size();
            h.subtitle.setText(h.subtitle.getResources().getString(R.string.playlist_tracks, n));
        } else if (f.isSmb()) {
            h.icon.setImageResource(R.drawable.ic_smb);
            String sub = "smb://" + f.host + "/" + f.share
                    + (f.path == null || f.path.isEmpty() ? "" : "/" + f.path);
            h.subtitle.setText(sub);
        } else {
            h.icon.setImageResource(R.drawable.ic_folder);
            h.subtitle.setText(R.string.subtitle_local);
        }

        h.openArea.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (listener != null) listener.onOpen(f); }
        });
        h.btnRemove.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (listener != null) listener.onRemove(f); }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final View openArea;
        final ImageView icon;
        final TextView label;
        final TextView subtitle;
        final Button btnRemove;

        VH(@NonNull View itemView) {
            super(itemView);
            openArea = itemView.findViewById(R.id.openArea);
            icon = itemView.findViewById(R.id.icon);
            label = itemView.findViewById(R.id.label);
            subtitle = itemView.findViewById(R.id.subtitle);
            btnRemove = itemView.findViewById(R.id.btnRemove);
        }
    }
}

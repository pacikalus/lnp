package com.mike.folderplay;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/**
 * Shows one folder level: subfolders (enter / ▶ Play) and playable files (click = play).
 * Supports list rows (with a per-folder Play button) and a plain icon grid.
 */
public class BrowseEntryAdapter extends RecyclerView.Adapter<BrowseEntryAdapter.VH> {

    public interface Listener {
        void onEnter(DirEntry dir);     // navigate into a folder
        void onPlayDir(DirEntry dir);   // scan + play a folder
        void onPlayFile(int position);  // play a file within the current level
    }

    private static final int TYPE_ROW = 0;
    private static final int TYPE_GRID = 1;

    private final List<DirEntry> items;
    private final Listener listener;
    private boolean grid = false;

    public BrowseEntryAdapter(List<DirEntry> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    public void setGrid(boolean grid) {
        if (this.grid != grid) {
            this.grid = grid;
            notifyDataSetChanged();
        }
    }

    @Override
    public int getItemViewType(int position) {
        return grid ? TYPE_GRID : TYPE_ROW;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = viewType == TYPE_GRID ? R.layout.item_grid : R.layout.item_browse;
        View v = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        final DirEntry e = items.get(position);
        h.name.setText(e.name);

        int iconRes;
        if (e.isDir) {
            iconRes = R.drawable.ic_folder;
        } else {
            iconRes = e.file.isVideo ? R.drawable.ic_video : R.drawable.ic_audio;
        }
        h.icon.setImageResource(iconRes);

        if (h.subtitle != null) {
            h.subtitle.setVisibility(View.GONE);
        }

        // Row click: enter folder, or play file.
        h.openArea.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (listener == null) return;
                int p = h.getBindingAdapterPosition();
                if (p == RecyclerView.NO_POSITION) return;
                if (e.isDir) listener.onEnter(e);
                else listener.onPlayFile(p);
            }
        });

        // Per-folder Play button (list mode only).
        if (h.btnPlay != null) {
            if (e.isDir) {
                h.btnPlay.setVisibility(View.VISIBLE);
                h.btnPlay.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (listener != null) listener.onPlayDir(e);
                    }
                });
            } else {
                h.btnPlay.setVisibility(View.GONE);
                h.btnPlay.setOnClickListener(null);
            }
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final View openArea;
        final ImageView icon;
        final TextView name;
        final TextView subtitle;
        final Button btnPlay;

        VH(@NonNull View itemView) {
            super(itemView);
            View oa = itemView.findViewById(R.id.openArea);
            openArea = oa != null ? oa : itemView; // grid cell has no openArea wrapper
            icon = itemView.findViewById(R.id.icon);
            name = itemView.findViewById(R.id.name);
            subtitle = itemView.findViewById(R.id.subtitle);
            btnPlay = itemView.findViewById(R.id.btnPlay);
        }
    }
}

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

/** Shows a saved playlist's items: tap to play from here, ✕ to remove. */
public class PlaylistItemAdapter extends RecyclerView.Adapter<PlaylistItemAdapter.VH> {

    public interface Listener {
        void onPlayFrom(int position);
        void onRemove(int position);
    }

    private final List<MediaEntry> items;
    private final Listener listener;

    public PlaylistItemAdapter(List<MediaEntry> items, Listener listener) {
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
        MediaEntry e = items.get(position);
        h.label.setText(e.name);
        h.subtitle.setText(e.folder);
        h.icon.setImageResource(e.isVideo ? R.drawable.ic_video : R.drawable.ic_audio);

        h.openArea.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int p = h.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION && listener != null) listener.onPlayFrom(p);
            }
        });
        h.btnRemove.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int p = h.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION && listener != null) listener.onRemove(p);
            }
        });
    }

    @Override public int getItemCount() { return items.size(); }

    static class VH extends RecyclerView.ViewHolder {
        final View openArea; final ImageView icon; final TextView label; final TextView subtitle; final Button btnRemove;
        VH(@NonNull View v) {
            super(v);
            openArea = v.findViewById(R.id.openArea);
            icon = v.findViewById(R.id.icon);
            label = v.findViewById(R.id.label);
            subtitle = v.findViewById(R.id.subtitle);
            btnRemove = v.findViewById(R.id.btnRemove);
        }
    }
}

package com.mike.folderplay;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** Simple single-action list: icon + title + optional subtitle, click runs an action. */
public class PickAdapter extends RecyclerView.Adapter<PickAdapter.VH> {

    public static final class Row {
        public final int icon;
        public final String title;
        public final String subtitle;
        public final Runnable onClick;
        public Row(int icon, String title, String subtitle, Runnable onClick) {
            this.icon = icon; this.title = title; this.subtitle = subtitle; this.onClick = onClick;
        }
    }

    private final List<Row> rows;
    public PickAdapter(List<Row> rows) { this.rows = rows; }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_pick, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        final Row r = rows.get(position);
        h.icon.setImageResource(r.icon);
        h.title.setText(r.title);
        if (r.subtitle != null && !r.subtitle.isEmpty()) {
            h.subtitle.setVisibility(View.VISIBLE);
            h.subtitle.setText(r.subtitle);
        } else {
            h.subtitle.setVisibility(View.GONE);
        }
        h.itemView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (r.onClick != null) r.onClick.run(); }
        });
    }

    @Override public int getItemCount() { return rows.size(); }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView icon; final TextView title; final TextView subtitle;
        VH(@NonNull View v) {
            super(v);
            icon = v.findViewById(R.id.icon);
            title = v.findViewById(R.id.title);
            subtitle = v.findViewById(R.id.subtitle);
        }
    }
}

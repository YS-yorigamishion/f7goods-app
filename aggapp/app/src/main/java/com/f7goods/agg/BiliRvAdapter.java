package com.f7goods.agg;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * 视频列表：RecyclerView + DiffUtil，增量刷新，不重排、不跳顶。
 */
class BiliRvAdapter extends RecyclerView.Adapter<BiliRvAdapter.Holder> {

    interface Callbacks {
        void onPlay(MainActivity.Video v);

        void onOpen(MainActivity.Video v);
    }

    private final Context context;
    private final Callbacks callbacks;
    private final List<MainActivity.Video> items = new ArrayList<>();

    BiliRvAdapter(Context context, Callbacks callbacks) {
        this.context = context;
        this.callbacks = callbacks;
    }

    void submit(List<MainActivity.Video> next) {
        final List<MainActivity.Video> old = new ArrayList<>(items);
        final List<MainActivity.Video> fresh = new ArrayList<>(next);
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return old.size();
            }

            @Override
            public int getNewListSize() {
                return fresh.size();
            }

            @Override
            public boolean areItemsTheSame(int o, int n) {
                return old.get(o).id.equals(fresh.get(n).id);
            }

            @Override
            public boolean areContentsTheSame(int o, int n) {
                MainActivity.Video a = old.get(o);
                MainActivity.Video b = fresh.get(n);
                return eq(a.title, b.title) && eq(a.metaKey(), b.metaKey());
            }
        });
        items.clear();
        items.addAll(fresh);
        diff.dispatchUpdatesTo(this);
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(context).inflate(R.layout.item_bili, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        MainActivity.Video v = items.get(position);
        holder.title.setText(v.title);

        StringBuilder sb = new StringBuilder();
        if (v.author != null && !v.author.isEmpty()) sb.append(v.author);
        String date = formatDate(v.publishedAt);
        if (!date.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(date);
        }
        holder.meta.setText(sb.toString());

        if (v.duration != null && !v.duration.isEmpty()) {
            holder.duration.setText(v.duration);
            holder.duration.setVisibility(View.VISIBLE);
        } else {
            holder.duration.setVisibility(View.GONE);
        }

        holder.category.setText(categoryLabel(v.category));
        if ("fanwork".equals(v.category)) {
            holder.category.setTextColor(context.getColor(R.color.accent));
        } else if ("game".equals(v.category)) {
            holder.category.setTextColor(0xFF3D8B6E);
        } else {
            holder.category.setTextColor(context.getColor(R.color.muted));
        }
        holder.play.setText(formatPlay(v.play));
        MainActivity.ImageLoader.load(v.cover, holder.cover);

        boolean fav = MainActivity.Prefs.isFavorite(context, v.id);
        holder.star.setText(fav ? "★" : "☆");
        holder.star.setOnClickListener(x -> {
            MainActivity.Prefs.toggleFavorite(context, v);
            boolean now = MainActivity.Prefs.isFavorite(context, v.id);
            holder.star.setText(now ? "★" : "☆");
            Toast.makeText(context, now ? "已收藏" : "已取消收藏", Toast.LENGTH_SHORT).show();
        });

        holder.itemView.setOnClickListener(x -> callbacks.onPlay(v));
        holder.itemView.setOnLongClickListener(x -> {
            callbacks.onOpen(v);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private String categoryLabel(String c) {
        if ("fanwork".equals(c)) return "同人视频";
        if ("game".equals(c)) return "游戏视频";
        return "其他";
    }

    private String formatDate(String iso) {
        if (iso == null) return "";
        String s = iso;
        if (s.length() >= 10) s = s.substring(0, 10);
        return s.replace('-', '.');
    }

    private String formatPlay(int play) {
        if (play <= 0) return "";
        if (play >= 10000) {
            return String.format(java.util.Locale.CHINA, "%.1f万 播放", play / 10000f);
        }
        return play + " 播放";
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView meta;
        final TextView category;
        final TextView play;
        final TextView duration;
        final TextView star;
        final ImageView cover;

        Holder(View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.title);
            meta = itemView.findViewById(R.id.meta);
            category = itemView.findViewById(R.id.category);
            play = itemView.findViewById(R.id.play);
            duration = itemView.findViewById(R.id.duration);
            star = itemView.findViewById(R.id.star);
            cover = itemView.findViewById(R.id.cover);
        }
    }
}

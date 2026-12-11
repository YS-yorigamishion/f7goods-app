package com.f7goods.agg;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 视频列表：RecyclerView + DiffUtil，增量刷新，不重排、不跳顶。
 *
 * <p>和纸册页条目：封面 88、标题 15sp 两行、作者单独一行、日期 / 分类 / 播放量并成一行，
 * 标签先显示 5 个其余收进「展开 N」，右上「⋯」取代 ☆。收藏后封面左上盖一枚「藏」印。</p>
 */
class BiliRvAdapter extends RecyclerView.Adapter<BiliRvAdapter.Holder> {

    interface Callbacks {
        void onPlay(MainActivity.Video v);

        void onOpen(MainActivity.Video v);

        void onBlockTag(String tag);

        void onBlockAuthor(MainActivity.Video v);

        /** 卡片右上「⋯」：打开底部操作菜单，position 用于收藏后刷新标记。 */
        void onMore(MainActivity.Video v, int position);
    }

    private static final int TAG_COLLAPSED = 5;

    private final Context context;
    private final Callbacks callbacks;
    private final List<MainActivity.Video> items = new ArrayList<>();
    private final Set<String> expandedIds = new HashSet<>();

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
                return eq(a.title, b.title) && eq(a.metaKey(), b.metaKey())
                        && eq(a.tags, b.tags);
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

        // 作者行：缺失时整行隐藏，长按屏蔽作者（mid + 名字）
        if (v.author != null && !v.author.trim().isEmpty()) {
            holder.author.setVisibility(View.VISIBLE);
            holder.author.setText(Washi.authorLine(context, v.author));
            holder.author.setOnLongClickListener(x -> {
                callbacks.onBlockAuthor(v);
                return true;
            });
        } else {
            holder.author.setVisibility(View.GONE);
            holder.author.setOnLongClickListener(null);
        }

        // 日期 / 分类 / 播放量并成一行 11sp，替掉原来整行的分类色块
        String date = formatDate(v.publishedAt);
        String category = categoryLabel(v.category);
        String play = formatPlay(v.play);
        StringBuilder meta = new StringBuilder();
        if (!date.isEmpty()) meta.append(date);
        if (!category.isEmpty()) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(category);
        }
        if (!play.isEmpty()) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(play);
        }
        holder.meta.setText(meta.toString());
        holder.meta.setVisibility(meta.length() == 0 ? View.GONE : View.VISIBLE);

        bindTags(holder, v);

        if (v.duration != null && !v.duration.isEmpty()) {
            holder.duration.setText(v.duration);
            holder.duration.setVisibility(View.VISIBLE);
        } else {
            holder.duration.setVisibility(View.GONE);
        }

        boolean fav = MainActivity.Prefs.isFavorite(context, v.id);
        holder.faved.setVisibility(fav ? View.VISIBLE : View.GONE);
        MainActivity.ImageLoader.load(v.cover, holder.cover);

        holder.itemView.setOnClickListener(x -> callbacks.onPlay(v));
        holder.itemView.setOnLongClickListener(x -> {
            callbacks.onOpen(v);
            return true;
        });
        holder.more.setOnClickListener(x -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION) return;
            callbacks.onMore(v, pos);
        });
    }

    /** 标签行：无标签隐藏；≤5 个直接显示；超过 5 个可展开/收起。 */
    private void bindTags(Holder holder, MainActivity.Video v) {
        String[] tags = BlockRules.splitTags(v.tags);
        holder.tagFlow.removeAllViews();
        if (tags.length == 0) {
            holder.tagFlow.setVisibility(View.GONE);
            return;
        }
        holder.tagFlow.setVisibility(View.VISIBLE);
        final String id = v.id;
        boolean expanded = expandedIds.contains(id);
        int shown = expanded ? tags.length : Math.min(TAG_COLLAPSED, tags.length);
        for (int i = 0; i < shown; i++) {
            final String tag = tags[i];
            holder.tagFlow.addView(makeTagChip(tag, false, x -> {
                callbacks.onBlockTag(tag);
                return true;
            }, null));
        }
        if (tags.length > TAG_COLLAPSED) {
            String label = expanded ? "收起" : "展开 " + (tags.length - TAG_COLLAPSED);
            holder.tagFlow.addView(makeTagChip(label, true, null, () -> {
                if (expandedIds.contains(id)) {
                    expandedIds.remove(id);
                } else {
                    expandedIds.add(id);
                }
                int pos = holder.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos);
            }));
        }
    }

    private TextView makeTagChip(String text, boolean toggle,
                                 View.OnLongClickListener onLongClick, Runnable onToggle) {
        TextView chip = new TextView(context);
        chip.setText(text);
        chip.setTextSize(11f);
        chip.setSingleLine(true);
        chip.setEllipsize(TextUtils.TruncateAt.END);
        chip.setMaxWidth((int) (112 * context.getResources().getDisplayMetrics().density));
        chip.setMinHeight(dp(20));
        chip.setGravity(Gravity.CENTER);
        if (toggle) {
            chip.setTextColor(context.getColor(R.color.accent));
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            chip.setPadding(dp(2), dp(2), dp(2), dp(2));
            chip.setOnClickListener(x -> {
                if (onToggle != null) onToggle.run();
            });
        } else {
            chip.setTextColor(context.getColor(R.color.muted));
            chip.setPadding(dp(6), dp(2), dp(6), dp(2));
            chip.setBackgroundResource(R.drawable.chip_bg);
            chip.setOnLongClickListener(onLongClick);
        }
        return chip;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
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
        final TextView author;
        final TextView meta;
        final TagFlowLayout tagFlow;
        final TextView duration;
        final TextView more;
        final TextView faved;
        final ImageView cover;

        Holder(View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.title);
            author = itemView.findViewById(R.id.author);
            meta = itemView.findViewById(R.id.meta);
            tagFlow = itemView.findViewById(R.id.tagFlow);
            duration = itemView.findViewById(R.id.duration);
            more = itemView.findViewById(R.id.cardMore);
            faved = itemView.findViewById(R.id.faved);
            cover = itemView.findViewById(R.id.cover);
        }
    }
}

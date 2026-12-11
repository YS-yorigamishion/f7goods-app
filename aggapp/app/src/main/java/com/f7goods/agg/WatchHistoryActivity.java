package com.f7goods.agg;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 观看历史（2.14.0 item 30）：本机最多 50 条，打开视频详情时自动记录。
 *
 * <p>列表按最近观看排序，点击继续看，支持单条删除与二次确认清空；只读本机数据。</p>
 */
public class WatchHistoryActivity extends ComponentActivity {

    private final List<WatchHistory.Entry> entries = new ArrayList<>();
    private ListView list;
    private TextView emptyView;
    private TextView titleView;
    private TextView clearBtn;
    private HistoryAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Washi.applySystemBars(this);
        getWindow().getDecorView().post(() -> {
            Washi.applySystemBars(this);
            buildUi();
            reload();
        });
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(getColor(R.color.paper));
        bar.setPadding(dp(12), 0, dp(16), 0);

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(getColor(R.color.ink));
        back.setPadding(0, 0, dp(10), 0);
        back.setOnClickListener(v -> finish());
        bar.addView(back);

        titleView = new TextView(this);
        titleView.setTextSize(17f);
        Washi.serif(titleView, true);
        titleView.setTextColor(getColor(R.color.ink));
        bar.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearBtn = new TextView(this);
        clearBtn.setText("清空");
        clearBtn.setTextSize(12.5f);
        clearBtn.setTextColor(getColor(R.color.accent));
        clearBtn.setPadding(dp(12), dp(10), 0, dp(10));
        clearBtn.setOnClickListener(v -> confirmClear());
        bar.addView(clearBtn);

        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        FrameLayout content = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setPadding(dp(16), dp(4), dp(16), dp(12));
        list.setClipToPadding(false);
        list.setBackgroundColor(getColor(R.color.paper));
        adapter = new HistoryAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= entries.size()) return;
            openVideo(entries.get(position));
        });
        content.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyView = new TextView(this);
        emptyView.setText("还没有观看记录\n打开视频后会自动记录在这里");
        emptyView.setTextSize(13f);
        emptyView.setTextColor(getColor(R.color.muted));
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setLineSpacing(dp(6), 1f);
        emptyView.setVisibility(View.GONE);
        content.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void reload() {
        entries.clear();
        entries.addAll(WatchHistory.load(this));
        if (adapter != null) adapter.notifyDataSetChanged();
        if (titleView != null) titleView.setText("观看历史 · " + entries.size());
        if (emptyView != null) emptyView.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
        if (list != null) list.setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
        if (clearBtn != null) {
            clearBtn.setTextColor(getColor(entries.isEmpty() ? R.color.muted : R.color.accent));
        }
    }

    private void confirmClear() {
        if (entries.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("清空观看历史")
                .setMessage("确定清空全部 " + entries.size() + " 条观看记录吗？")
                .setPositiveButton("清空", (d, w) -> {
                    WatchHistory.clear(this);
                    reload();
                    Toast.makeText(this, "已清空观看历史", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void delete(WatchHistory.Entry entry) {
        WatchHistory.remove(this, entry.bvid);
        reload();
        Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
    }

    private void openVideo(WatchHistory.Entry entry) {
        if (TextUtils.isEmpty(entry.bvid)) return;
        Intent detail = new Intent(this, BiliVideoDetailActivity.class);
        detail.putExtra("bvid", entry.bvid);
        detail.putExtra("title", entry.title);
        startActivity(detail);
    }

    private View buildRow(WatchHistory.Entry entry) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundResource(R.drawable.row_bottom_line);
        row.setPadding(0, dp(12), 0, dp(12));

        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundResource(R.drawable.cover_bg);
        cover.setClipToOutline(true);
        cover.setContentDescription("封面");
        MainActivity.ImageLoader.load(entry.cover, cover);
        row.addView(cover, new LinearLayout.LayoutParams(dp(96), dp(64)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(12), 0, dp(6), 0);

        TextView title = new TextView(this);
        title.setText(TextUtils.isEmpty(entry.title) ? entry.bvid : entry.title);
        title.setTextSize(13.5f);
        title.setTextColor(getColor(R.color.ink));
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title);

        if (!TextUtils.isEmpty(entry.author)) {
            TextView author = new TextView(this);
            author.setText(Washi.authorLine(this, entry.author));
            author.setTextSize(11.5f);
            author.setTextColor(getColor(R.color.muted));
            author.setSingleLine(true);
            author.setEllipsize(TextUtils.TruncateAt.END);
            author.setPadding(0, dp(4), 0, 0);
            info.addView(author);
        }

        TextView meta = new TextView(this);
        String time = formatTime(entry.updatedAt);
        String progress = entry.position > 0 ? "看到 " + formatDuration(entry.position) : "";
        meta.setText(progress.isEmpty() ? time : progress + "  ·  " + time);
        meta.setTextSize(11f);
        meta.setTextColor(getColor(R.color.muted));
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setPadding(0, dp(5), 0, 0);
        info.addView(meta);

        row.addView(info, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView delete = new TextView(this);
        delete.setText("删除");
        delete.setTextSize(11.5f);
        delete.setTextColor(getColor(R.color.accent));
        delete.setGravity(Gravity.CENTER);
        delete.setPadding(dp(8), dp(10), dp(4), dp(10));
        delete.setOnClickListener(v -> delete(entry));
        row.addView(delete);
        return row;
    }

    private String formatTime(long ts) {
        if (ts <= 0) return "";
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(ts);
        boolean sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
        if (sameDay) {
            return "今天 " + new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(ts));
        }
        Calendar yesterday = Calendar.getInstance();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        boolean isYesterday = yesterday.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                && yesterday.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
        if (isYesterday) {
            return "昨天 " + new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(ts));
        }
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ts));
    }

    private static String formatDuration(long ms) {
        long total = Math.max(0L, ms / 1000L);
        long h = total / 3600L;
        long m = (total % 3600L) / 60L;
        long s = total % 60L;
        if (h > 0) return String.format(Locale.CHINA, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.CHINA, "%d:%02d", m, s);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private class HistoryAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return entries.size();
        }

        @Override
        public Object getItem(int position) {
            return entries.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            return buildRow(entries.get(position));
        }
    }
}

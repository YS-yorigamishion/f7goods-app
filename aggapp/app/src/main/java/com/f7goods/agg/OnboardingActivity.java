package com.f7goods.agg;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

/**
 * 新手引导：3 页。
 * 首次启动（含覆盖升级后第一次）自动显示一次；完成、跳过或返回后写入已看过标记，
 * 之后不再自动出现。「我的 → 关于 → 新手引导」可随时重看，重看不会清除该标记。
 */
public class OnboardingActivity extends ComponentActivity {

    static final String EXTRA_FIRST_RUN = "first_run";
    static final String PREF_UI = "f7agg_ui";
    static final String KEY_SEEN = "onboarding_seen";

    private static final int PAGE_COUNT = 3;

    private boolean firstRun;
    private int page = 0;
    private ScrollView scrollView;
    private LinearLayout pageBox;
    private TextView prevBtn;
    private TextView nextBtn;
    private final TextView[] dots = new TextView[PAGE_COUNT];

    static boolean hasSeen(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF_UI, Context.MODE_PRIVATE);
        return sp.getBoolean(KEY_SEEN, false);
    }

    static void markSeen(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF_UI, Context.MODE_PRIVATE);
        sp.edit().putBoolean(KEY_SEEN, true).apply();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        firstRun = getIntent().getBooleanExtra(EXTRA_FIRST_RUN, false);
        buildUi();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finishOnboarding();
            }
        });
        renderPage(0);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Washi.applySystemBars(this);
        getWindow().getDecorView().post(() -> {
            Washi.applySystemBars(this);
            int current = page;
            buildUi();
            renderPage(current);
        });
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));
        // 让顶栏/底栏避开系统状态栏与导航栏（与 activity_main 的 fitsSystemWindows 一致）
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), 0, dp(8), 0);

        TextView title = new TextView(this);
        title.setText("新手引导");
        title.setTextSize(17f);
        Washi.serif(title, true);
        title.setLetterSpacing(0.04f);
        title.setTextColor(getColor(R.color.ink));
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView skip = new TextView(this);
        skip.setText("跳过");
        skip.setTextSize(12.5f);
        skip.setTextColor(getColor(R.color.muted));
        skip.setPadding(dp(12), dp(10), dp(12), dp(10));
        skip.setOnClickListener(v -> finishOnboarding());
        bar.addView(skip);

        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        pageBox = new LinearLayout(this);
        pageBox.setOrientation(LinearLayout.VERTICAL);
        pageBox.setPadding(dp(16), dp(4), dp(16), dp(16));
        scrollView.addView(pageBox);
        root.addView(scrollView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        for (int i = 0; i < PAGE_COUNT; i++) {
            TextView dot = new TextView(this);
            dot.setTextSize(12f);
            dot.setPadding(dp(5), 0, dp(5), 0);
            dots[i] = dot;
            dotsRow.addView(dot);
        }
        root.addView(dotsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(dp(16), dp(8), dp(16), dp(16));

        prevBtn = new TextView(this);
        prevBtn.setText("上一步");
        prevBtn.setTextSize(13.5f);
        prevBtn.setTextColor(getColor(R.color.muted));
        prevBtn.setPadding(dp(4), dp(12), dp(4), dp(12));
        prevBtn.setOnClickListener(v -> {
            if (page > 0) renderPage(page - 1);
        });
        actions.addView(prevBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        nextBtn = new TextView(this);
        nextBtn.setTextSize(13.5f);
        nextBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        nextBtn.setTextColor(getColor(R.color.accent));
        nextBtn.setGravity(Gravity.END);
        nextBtn.setPadding(dp(12), dp(12), dp(4), dp(12));
        actions.addView(nextBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private void renderPage(int target) {
        page = target;
        pageBox.removeAllViews();
        if (page == 0) {
            buildEntryPage();
        } else if (page == 1) {
            buildVideoPage();
        } else {
            buildLoginPage();
        }
        for (int i = 0; i < PAGE_COUNT; i++) {
            dots[i].setText(i == page ? "●" : "○");
            dots[i].setTextColor(i == page ? getColor(R.color.accent) : getColor(R.color.line));
        }
        prevBtn.setVisibility(page == 0 ? View.INVISIBLE : View.VISIBLE);
        nextBtn.setText(page == PAGE_COUNT - 1 ? "开始使用" : "下一步");
        nextBtn.setOnClickListener(v -> {
            if (page == PAGE_COUNT - 1) {
                finishOnboarding();
            } else {
                renderPage(page + 1);
            }
        });
        scrollView.scrollTo(0, 0);
    }

    private void buildEntryPage() {
        pageBox.addView(heading("五个入口，各管一块"));
        pageBox.addView(paragraph("底部五个标签，分别打开不同的内容："));
        addEntry("周边", "打开 f7goods.com 周边站，站点更新即时生效。");
        addEntry("Wiki", "打开 f7d.huijiwiki.com，首次可能先过 Cloudflare 验证。");
        addEntry("视频", "原生列表看 B 站游戏 / 同人视频，可分类、屏蔽、收藏。");
        addEntry("贴吧", "内置 FluxTie，浏览贴吧帖子与详情。");
        addEntry("我的", "收藏夹、屏蔽管理、B 站账号、检查更新都在这里。");
    }

    private void buildVideoPage() {
        pageBox.addView(heading("视频卡：屏蔽与收藏"));
        pageBox.addView(paragraph("视频列表里的每张卡片都能这样操作："));
        addEntry("长按标签", "弹出确认后屏蔽这个标签，相关视频不再出现。");
        addEntry("长按 UP 主", "长按卡片上的「UP · 作者」行，屏蔽这位 UP 主。");
        addEntry("星标收藏", "点卡片右侧的 ☆ / ★，收藏或取消收藏；收藏只存本机。");
        addEntry("查看与恢复", "「我的 → 屏蔽管理」能看到被过滤的条目并恢复。");
        addEntry("进入详情", "点卡片本身进入视频详情页，可看评论和弹幕。");
    }

    private void buildLoginPage() {
        pageBox.addView(heading("B 站登录是可选的"));
        pageBox.addView(paragraph("不登录也能浏览视频、看评论和弹幕。登录只用于需要账号的操作："));
        addEntry("登录后可以做", "点赞、投币、收藏、关注 UP 主，以及发弹幕、发评论。");
        addEntry("登录入口", "视频页右上角「登录」，或「我的 → B 站账号」；不会主动弹登录。");
        addEntry("收藏与隐私", "本机收藏不会同步到 B 站账号，登录 Cookie 只保存在本机。");
        addEntry("检查更新", "在「我的 → 关于」里，也可以点版本号进入关于页。");
        addEntry("想再看一遍", "之后可在「我的 → 关于 → 新手引导」重看。");
    }

    private TextView heading(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(20f);
        Washi.serif(view, true);
        view.setLetterSpacing(0.02f);
        view.setTextColor(getColor(R.color.ink));
        view.setPadding(0, dp(6), 0, dp(8));
        return view;
    }

    private TextView paragraph(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(13.5f);
        view.setTextColor(getColor(R.color.muted));
        view.setLineSpacing(dp(4), 1f);
        view.setPadding(0, 0, 0, dp(4));
        return view;
    }

    private void addEntry(String name, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.row_bottom_line);
        row.setPadding(0, dp(11), 0, dp(11));

        TextView title = new TextView(this);
        title.setText(name);
        title.setTextSize(13.5f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(getColor(R.color.ink));
        row.addView(title);

        TextView body = new TextView(this);
        body.setText(desc);
        body.setTextSize(11.5f);
        body.setTextColor(getColor(R.color.muted));
        body.setLineSpacing(dp(3), 1f);
        body.setPadding(0, dp(3), 0, 0);
        row.addView(body);

        pageBox.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void finishOnboarding() {
        // 只有首次自动显示的那一次写标记；手动重看不写、也不清除
        if (firstRun && !hasSeen(this)) markSeen(this);
        setResult(RESULT_OK);
        finish();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

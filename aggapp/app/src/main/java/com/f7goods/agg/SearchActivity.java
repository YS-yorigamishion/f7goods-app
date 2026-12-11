package com.f7goods.agg;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 全局搜索页（2.14.0 item 30，2.15.0 换「和纸册页」视觉）。
 *
 * <p>视频结果内联显示，复用 {@link BiliSearch} 的 wbi 搜索能力并支持分页；
 * 周边 / Wiki / 贴吧各自作为独立来源块，点击后带关键词打开对应站点的搜索页（应用内 WebView）。
 * 本页只改版式与配色：请求、分页与取消逻辑与 2.14.0 一致。</p>
 */
public class SearchActivity extends ComponentActivity {

    private static final String BILI_ORIGIN = "https://api.bilibili.com";
    /** 首屏只渲染命中前 5 条，第 6 条起由「展开更多」控制 */
    private static final int FIRST_SCREEN_VIDEOS = 5;
    private static final String LOG_TAG = "F7Search";

    private EditText input;
    private LinearLayout historyBox;
    private LinearLayout resultBox;
    private LinearLayout videoBox;
    private LinearLayout videoErrorBox;
    private TextView videoStatus;
    private TextView expandToggle;
    private TextView loadMore;
    private LinearLayout sourceBox;

    /** 已拉取到的全部 tag 命中结果（跨页累积，展开只从这里取，不再发请求） */
    private final List<MainActivity.Video> fetched = new ArrayList<>();
    private final Set<String> fetchedIds = new HashSet<>();
    private boolean expanded = false;
    /** 当页/到底提示：非空时优先于「已显示 N 条」 */
    private String pageNotice = null;

    private String keyword = "";
    private int page = 0;
    private boolean hasMore = false;
    private boolean loading = false;
    private int seq = 0;
    private MainActivity.LoadToken token;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        showHistoryState();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Washi.applySystemBars(this);
        String text = input == null ? "" : input.getText().toString();
        getWindow().getDecorView().post(() -> {
            Washi.applySystemBars(this);
            cancelInFlight();
            buildUi();
            if (!keyword.trim().isEmpty()) {
                input.setText(text);
                startSearch(keyword);
            } else {
                showHistoryState();
            }
        });
    }

    // ================= UI =================

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(8), dp(10), dp(8));

        input = new EditText(this);
        input.setHint("搜索视频、周边、Wiki、贴吧");
        input.setTextSize(13.5f);
        input.setTextColor(getColor(R.color.ink));
        input.setHintTextColor(getColor(R.color.muted));
        input.setSingleLine(true);
        input.setBackgroundResource(R.drawable.search_bg);
        input.setPadding(dp(12), dp(9), dp(12), dp(9));
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && (event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    || event.getKeyCode() == KeyEvent.KEYCODE_NUMPAD_ENTER);
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                doSearch();
                return true;
            }
            return false;
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (resultBox != null && s.toString().trim().isEmpty()
                        && resultBox.getVisibility() == View.VISIBLE) {
                    cancelInFlight();
                    showHistoryState();
                }
            }
        });
        bar.addView(input, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextSize(13.5f);
        cancel.setTextColor(getColor(R.color.accent));
        cancel.setPadding(dp(12), dp(10), dp(6), dp(10));
        cancel.setOnClickListener(v -> finish());
        bar.addView(cancel);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(4), dp(16), dp(24));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(historyBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.setVisibility(View.GONE);
        body.addView(resultBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        resultBox.addView(sectionHeader("视频", null, null, null));

        videoStatus = new TextView(this);
        videoStatus.setTextSize(11f);
        videoStatus.setTextColor(getColor(R.color.muted));
        videoStatus.setPadding(0, dp(4), 0, dp(6));
        resultBox.addView(videoStatus);

        videoBox = new LinearLayout(this);
        videoBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.addView(videoBox);

        expandToggle = new TextView(this);
        expandToggle.setTextSize(12f);
        expandToggle.setTextColor(getColor(R.color.accent));
        expandToggle.setGravity(Gravity.CENTER);
        expandToggle.setPadding(0, dp(9), 0, dp(9));
        expandToggle.setVisibility(View.GONE);
        expandToggle.setOnClickListener(v -> {
            // 只切换已拉取结果的可见性：不触发任何网络请求
            expanded = !expanded;
            applyVideoVisibility();
        });
        resultBox.addView(expandToggle);

        videoErrorBox = new LinearLayout(this);
        videoErrorBox.setOrientation(LinearLayout.VERTICAL);
        videoErrorBox.setPadding(0, 0, 0, dp(10));
        resultBox.addView(videoErrorBox);

        loadMore = new TextView(this);
        loadMore.setText("加载更多");
        loadMore.setTextSize(12f);
        loadMore.setTextColor(getColor(R.color.accent));
        loadMore.setGravity(Gravity.CENTER);
        loadMore.setPadding(0, dp(10), 0, dp(14));
        loadMore.setVisibility(View.GONE);
        loadMore.setOnClickListener(v -> {
            if (loading || !hasMore) return;
            loadPage(page + 1, true);
        });
        resultBox.addView(loadMore);

        resultBox.addView(sectionHeader("更多来源", null, null, null));

        sourceBox = new LinearLayout(this);
        sourceBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.addView(sourceBox);

        setContentView(root);
    }

    /** 分区标题：2×9 朱色小签 + 12.5sp 衬线；右侧可带动作。 */
    private View sectionHeader(String title, String count, String action, Runnable onAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, 0);
        View tick = new View(this);
        tick.setBackgroundColor(getColor(R.color.accent));
        LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(dp(2), dp(9));
        tickLp.rightMargin = dp(7);
        row.addView(tick, tickLp);
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextSize(12.5f);
        Washi.serif(label, true);
        label.setLetterSpacing(0.05f);
        label.setTextColor(getColor(R.color.ink));
        row.addView(label);
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        if (count != null && !count.isEmpty()) {
            TextView countView = new TextView(this);
            countView.setText(count);
            countView.setTextSize(11f);
            countView.setTextColor(getColor(R.color.muted));
            countView.setPadding(dp(6), 0, 0, 0);
            row.addView(countView);
        }
        if (action != null) {
            TextView actionView = new TextView(this);
            actionView.setText(action);
            actionView.setTextSize(11.5f);
            actionView.setTextColor(getColor(R.color.muted));
            actionView.setPadding(dp(10), dp(4), dp(2), dp(4));
            if (onAction != null) actionView.setOnClickListener(v -> onAction.run());
            row.addView(actionView);
        }
        return row;
    }

    // ================= 历史 =================

    private void showHistoryState() {
        resultBox.setVisibility(View.GONE);
        historyBox.setVisibility(View.VISIBLE);
        rebuildHistory();
    }

    private void rebuildHistory() {
        historyBox.removeAllViews();
        List<String> items = SearchHistory.load(this);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(4), 0, dp(2));

        View tick = new View(this);
        tick.setBackgroundColor(getColor(R.color.accent));
        LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(dp(2), dp(9));
        tickLp.rightMargin = dp(7);
        head.addView(tick, tickLp);

        TextView title = new TextView(this);
        title.setText("搜索历史");
        title.setTextSize(12.5f);
        Washi.serif(title, true);
        title.setLetterSpacing(0.05f);
        title.setTextColor(getColor(R.color.ink));
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!items.isEmpty()) {
            TextView clear = new TextView(this);
            clear.setText("清空");
            clear.setTextSize(11.5f);
            clear.setTextColor(getColor(R.color.muted));
            clear.setPadding(dp(10), dp(4), dp(2), dp(4));
            clear.setOnClickListener(v -> {
                SearchHistory.clear(this);
                rebuildHistory();
                Toast.makeText(this, "已清空搜索历史", Toast.LENGTH_SHORT).show();
            });
            head.addView(clear);
        }
        historyBox.addView(head);

        if (items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有搜索记录\n输入关键词开始搜索");
            empty.setTextSize(13f);
            empty.setTextColor(getColor(R.color.muted));
            empty.setGravity(Gravity.CENTER);
            empty.setLineSpacing(dp(6), 1f);
            empty.setPadding(0, dp(48), 0, dp(24));
            historyBox.addView(empty);
            return;
        }

        for (String q : items) {
            historyBox.addView(historyRow(q));
        }
    }

    private View historyRow(String q) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.row_bottom_line);
        row.setPadding(0, 0, 0, 0);

        TextView text = new TextView(this);
        text.setText(q);
        text.setTextSize(13.5f);
        text.setTextColor(getColor(R.color.ink));
        text.setSingleLine(true);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(text, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView delete = new TextView(this);
        delete.setText("×");
        delete.setTextSize(17f);
        delete.setTextColor(getColor(R.color.muted));
        delete.setGravity(Gravity.CENTER);
        delete.setPadding(dp(12), 0, dp(4), 0);
        delete.setOnClickListener(v -> {
            SearchHistory.remove(this, q);
            rebuildHistory();
        });
        row.addView(delete);

        row.setOnClickListener(v -> {
            input.setText(q);
            input.setSelection(q.length());
            startSearch(q);
        });

        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
        return row;
    }

    // ================= 搜索 =================

    private void doSearch() {
        String q = input.getText() == null ? "" : input.getText().toString().trim();
        if (q.isEmpty()) {
            showHistoryState();
            return;
        }
        startSearch(q);
    }

    private void startSearch(String q) {
        keyword = q.trim();
        if (keyword.isEmpty()) return;
        SearchHistory.add(this, keyword);
        input.setText(keyword);
        input.setSelection(keyword.length());
        input.clearFocus();
        hideKeyboard();

        historyBox.setVisibility(View.GONE);
        resultBox.setVisibility(View.VISIBLE);
        videoBox.removeAllViews();
        videoErrorBox.removeAllViews();
        fetched.clear();
        fetchedIds.clear();
        expanded = false;
        pageNotice = null;
        expandToggle.setVisibility(View.GONE);
        videoStatus.setText("搜索中…");
        loadMore.setVisibility(View.GONE);
        buildSourceRows(keyword);

        BiliSearch.setLoginCookie(BiliAuth.isLoggedIn(this) ? BiliAuth.cookie(this) : null);
        loadPage(1, false);
    }

    private void buildSourceRows(final String q) {
        sourceBox.removeAllViews();
        String encoded = Uri.encode(q);
        sourceBox.addView(sourceRowToTab("周边", "f7goods 同人周边",
                "在 f7goods 搜索「" + q + "」",
                "https://f7goods.com/search.html?q=" + encoded, 0));
        sourceBox.addView(sourceRowToTab("Wiki", "永远的7日之都 Wiki",
                "在 Wiki 搜索「" + q + "」",
                "https://f7d.huijiwiki.com/index.php?title=%E7%89%B9%E6%AE%8A:%E6%90%9C%E7%B4%A2"
                        + "&search=" + encoded + "&fulltext=1", 1));
        // 贴吧行走原生入口：优先切到主界面贴吧 tab，原生不可用再退回网页版
        sourceBox.addView(tiebaSourceRow("贴吧", "永远的7日之都吧",
                "在贴吧搜索「" + q + "」",
                "https://tieba.baidu.com/f/search/res?ie=utf-8&qw=" + encoded));
    }

    /** 周边 / Wiki：跳到 MainActivity 对应页签并加载搜索页。 */
    private View sourceRowToTab(String label, String site, String desc,
                                final String url, final int tabIndex) {
        View row = sourceRowView(label, site, desc);
        row.setOnClickListener(v -> openInMainTab(url, tabIndex));
        return row;
    }

    /** 贴吧来源行：优先切到主界面贴吧 tab 的原生搜索，原生入口不可用时退回网页版。 */
    private View tiebaSourceRow(String label, String site, String desc, final String url) {
        View row = sourceRowView(label, site, desc);
        row.setOnClickListener(v -> {
            if (MainActivity.openTiebaSearchFrom(this, q())) return;
            WebSearchActivity.start(this, label, q(), url);
        });
        return row;
    }

    private View sourceRow(String label, String site, String desc, final String url) {
        View row = sourceRowView(label, site, desc);
        row.setOnClickListener(v -> WebSearchActivity.start(this, label, q(), url));
        return row;
    }

    private View sourceRowView(String label, String site, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.row_bottom_line);
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(label + " · " + site);
        title.setTextSize(13.5f);
        title.setTextColor(getColor(R.color.ink));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);

        TextView sub = new TextView(this);
        sub.setText(desc);
        sub.setTextSize(11f);
        sub.setTextColor(getColor(R.color.muted));
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setPadding(0, dp(3), 0, 0);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(16f);
        arrow.setTextColor(getColor(R.color.accent));
        arrow.setAlpha(0.85f);
        arrow.setPadding(dp(8), 0, dp(2), 0);
        row.addView(arrow);
        return row;
    }

    /**
     * 跳到主界面周边（tab 0）/ Wiki（tab 1）页签，并让已有 WebView 加载搜索 URL。
     * MainActivity 是 singleTask，本页会被移出返回栈（owner 已确认接受该取舍）。
     */
    private void openInMainTab(String url, int tabIndex) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_OPEN_TAB, tabIndex);
        intent.putExtra(MainActivity.EXTRA_OPEN_URL, url);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private String q() {
        return keyword;
    }

    // ================= 视频结果 =================

    private void loadPage(final int targetPage, final boolean append) {
        if (loading) return;
        loading = true;
        final int mySeq = ++seq;
        if (token != null) token.abort();
        final MainActivity.LoadToken loadToken = new MainActivity.LoadToken(mySeq);
        token = loadToken;

        if (append) {
            loadMore.setText("加载中…");
            loadMore.setEnabled(false);
        } else {
            page = 0;
            videoStatus.setText("搜索中…");
            loadMore.setVisibility(View.GONE);
        }

        final String q = keyword;
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
            Log.d(LOG_TAG, "request page=" + targetPage + " append=" + append);
        }
        new Thread(() -> {
            try {
                MainActivity.Result result = BiliSearch.searchKeyword(q, targetPage, loadToken);
                runOnUiThread(() -> {
                    if (mySeq != seq) return;
                    loading = false;
                    onVideosLoaded(targetPage, append, result);
                });
            } catch (LoadCancelledException ignored) {
                // 新搜索 / 页面销毁 / 清空输入：迟到结果不落 UI
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (mySeq != seq) return;
                    loading = false;
                    showVideoError(e, append);
                });
            }
        }, "search-videos").start();
    }

    private void onVideosLoaded(int targetPage, boolean append, MainActivity.Result result) {
        if (!append) {
            videoBox.removeAllViews();
            fetched.clear();
            fetchedIds.clear();
            expanded = false;
        }
        // 只追加去重后的命中；已渲染行保留，展开/收起只改可见性，不重建、不联网
        for (MainActivity.Video v : result.items) {
            if (v == null || v.id == null || !fetchedIds.add(v.id)) continue;
            fetched.add(v);
            videoBox.addView(videoRow(v));
        }
        page = targetPage;
        hasMore = result.hasMore;
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
            Log.d(LOG_TAG, "loaded page=" + targetPage
                    + " raw=" + result.rawCount
                    + " matched=" + result.items.size()
                    + " accumulated=" + fetched.size()
                    + " hasMore=" + hasMore);
        }

        pageNotice = null;
        if (result.items.isEmpty()) {
            if (hasMore) {
                // 本页原始 20 条里一条 tag 都没命中：不能当成「到底」
                pageNotice = "本页没有符合标签的视频，可加载更多";
            } else if (!fetched.isEmpty()) {
                pageNotice = "没有更多了";
            }
        }
        loadMore.setText("加载更多");
        loadMore.setEnabled(true);
        loadMore.setVisibility(hasMore ? View.VISIBLE : View.GONE);
        applyVideoVisibility();
    }

    /**
     * 首屏只显示命中前 {@link #FIRST_SCREEN_VIDEOS} 条；其余行已经创建但 GONE。
     * 「展开更多」只切换可见性，因此不会新增任何搜索请求，也不会重复加载封面。
     */
    private void applyVideoVisibility() {
        int total = videoBox.getChildCount();
        boolean hasHidden = total > FIRST_SCREEN_VIDEOS;
        if (!hasHidden) expanded = false;
        for (int i = 0; i < total; i++) {
            boolean visible = expanded || i < FIRST_SCREEN_VIDEOS;
            videoBox.getChildAt(i).setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        if (hasHidden) {
            expandToggle.setVisibility(View.VISIBLE);
            expandToggle.setText(expanded
                    ? "收起（已获取 " + total + " 条）"
                    : "展开更多（已获取 " + total + " 条）");
        } else {
            expandToggle.setVisibility(View.GONE);
        }
        int shown = expanded ? total : Math.min(FIRST_SCREEN_VIDEOS, total);
        if (total == 0) {
            videoStatus.setText(hasMore
                    ? "本页没有符合标签的视频，可加载更多"
                    : "没有找到符合七都标签的视频，换个关键词试试");
        } else if (pageNotice != null) {
            videoStatus.setText(pageNotice);
        } else {
            // 命中不足 5 条时显示实际条数，不自动补页
            videoStatus.setText("已显示 " + shown + " 条视频");
        }
    }

    private View videoRow(MainActivity.Video v) {
        View row = getLayoutInflater().inflate(R.layout.item_bili, videoBox, false);
        TextView title = row.findViewById(R.id.title);
        TextView author = row.findViewById(R.id.author);
        TextView meta = row.findViewById(R.id.meta);
        TextView duration = row.findViewById(R.id.duration);
        TextView faved = row.findViewById(R.id.faved);
        android.widget.ImageView cover = row.findViewById(R.id.cover);
        View tagFlow = row.findViewById(R.id.tagFlow);
        tagFlow.setVisibility(View.GONE);
        View rightColumn = (View) row.findViewById(R.id.star).getParent();
        rightColumn.setVisibility(View.GONE);

        title.setText(v.title);
        if (v.author != null && !v.author.trim().isEmpty()) {
            author.setVisibility(View.VISIBLE);
            author.setText(Washi.authorLine(this, v.author));
        } else {
            author.setVisibility(View.GONE);
        }
        String date = formatDate(v.publishedAt);
        String category = categoryLabel(v.category);
        String playText = formatPlay(v.play);
        StringBuilder metaText = new StringBuilder();
        if (!date.isEmpty()) metaText.append(date);
        if (!category.isEmpty()) {
            if (metaText.length() > 0) metaText.append(" · ");
            metaText.append(category);
        }
        if (!playText.isEmpty()) {
            if (metaText.length() > 0) metaText.append(" · ");
            metaText.append(playText);
        }
        meta.setText(metaText.toString());
        meta.setVisibility(metaText.length() == 0 ? View.GONE : View.VISIBLE);
        if (v.duration != null && !v.duration.isEmpty()) {
            duration.setText(v.duration);
            duration.setVisibility(View.VISIBLE);
        } else {
            duration.setVisibility(View.GONE);
        }
        faved.setVisibility(MainActivity.Prefs.isFavorite(this, v.id)
                ? View.VISIBLE : View.GONE);
        MainActivity.ImageLoader.load(v.cover, cover);

        row.setOnClickListener(x -> openVideo(v));
        return row;
    }

    private static String categoryLabel(String c) {
        if ("fanwork".equals(c)) return "同人视频";
        if ("game".equals(c)) return "游戏视频";
        return "其他";
    }

    private void openVideo(MainActivity.Video v) {
        String bvid = v.id == null ? "" : v.id.trim();
        if (bvid.isEmpty() && v.url != null && v.url.contains("/video/")) {
            bvid = v.url.substring(v.url.indexOf("/video/") + 7).split("[?#/]")[0];
        }
        if (bvid.isEmpty()) return;
        Intent detail = new Intent(this, BiliVideoDetailActivity.class);
        detail.putExtra("bvid", bvid);
        detail.putExtra("title", v.title);
        startActivity(detail);
    }

    private void showVideoError(Exception e, boolean append) {
        HumanError error = HumanError.from(e, BILI_ORIGIN);
        videoErrorBox.removeAllViews();
        final int retryPage = append ? page + 1 : 1;
        videoErrorBox.addView(error.buildView(this, () -> {
            videoErrorBox.removeAllViews();
            loadMore.setVisibility(View.GONE);
            loadPage(retryPage, append);
        }));
        if (append) {
            videoStatus.setText("加载更多失败，可重试");
        } else {
            videoStatus.setText("没有拿到视频结果");
        }
        loadMore.setVisibility(View.GONE);
    }

    private void cancelInFlight() {
        seq++;
        if (token != null) {
            token.abort();
            token = null;
        }
        loading = false;
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        cancelInFlight();
        super.onDestroy();
    }

    private static String formatDate(String iso) {
        if (iso == null || iso.length() < 10) return iso == null ? "" : iso;
        return iso.substring(0, 10).replace('-', '.');
    }

    private static String formatPlay(int play) {
        if (play <= 0) return "";
        if (play >= 10000) {
            return String.format(java.util.Locale.CHINA, "%.1f万 播放", play / 10000f);
        }
        return play + " 播放";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

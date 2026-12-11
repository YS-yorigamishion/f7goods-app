package com.f7goods.agg;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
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

import java.util.List;

/**
 * 全局搜索页（2.14.0 item 30）。
 *
 * <p>视频结果内联显示，复用 {@link BiliSearch} 的 wbi 搜索能力并支持分页；
 * 周边 / Wiki / 贴吧各自作为独立来源块，点击后带关键词打开对应站点的搜索页（应用内 WebView）。
 * 不做四源混合排序，也不改视频页的 412 状态机与 loadMore 退避逻辑。</p>
 */
public class SearchActivity extends ComponentActivity {

    private static final String BILI_ORIGIN = "https://api.bilibili.com";

    private EditText input;
    private LinearLayout historyBox;
    private LinearLayout resultBox;
    private LinearLayout videoBox;
    private LinearLayout videoErrorBox;
    private TextView videoStatus;
    private TextView loadMore;
    private LinearLayout sourceBox;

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

    // ================= UI =================

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(8), dp(8), dp(8));

        input = new EditText(this);
        input.setHint("搜索视频、周边、Wiki、贴吧");
        input.setTextSize(14f);
        input.setTextColor(getColor(R.color.ink));
        input.setHintTextColor(getColor(R.color.muted));
        input.setSingleLine(true);
        input.setBackgroundResource(R.drawable.card_bg);
        input.setPadding(dp(14), dp(9), dp(14), dp(9));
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
        cancel.setTextSize(14f);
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
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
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

        TextView videoTitle = new TextView(this);
        videoTitle.setText("视频");
        videoTitle.setTextSize(15f);
        videoTitle.setTypeface(Typeface.DEFAULT_BOLD);
        videoTitle.setTextColor(getColor(R.color.ink));
        videoTitle.setPadding(0, 0, 0, dp(2));
        resultBox.addView(videoTitle);

        videoStatus = new TextView(this);
        videoStatus.setTextSize(11f);
        videoStatus.setTextColor(getColor(R.color.muted));
        videoStatus.setPadding(0, dp(2), 0, dp(8));
        resultBox.addView(videoStatus);

        videoBox = new LinearLayout(this);
        videoBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.addView(videoBox);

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

        TextView sourceTitle = new TextView(this);
        sourceTitle.setText("更多来源");
        sourceTitle.setTextSize(15f);
        sourceTitle.setTypeface(Typeface.DEFAULT_BOLD);
        sourceTitle.setTextColor(getColor(R.color.ink));
        sourceTitle.setPadding(0, dp(8), 0, dp(6));
        resultBox.addView(sourceTitle);

        sourceBox = new LinearLayout(this);
        sourceBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.addView(sourceBox);

        setContentView(root);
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
        head.setPadding(0, dp(4), 0, dp(8));

        TextView title = new TextView(this);
        title.setText("搜索历史");
        title.setTextSize(13f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColor(R.color.ink));
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!items.isEmpty()) {
            TextView clear = new TextView(this);
            clear.setText("清空");
            clear.setTextSize(12f);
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
        row.setBackgroundResource(R.drawable.card_bg);
        row.setPadding(dp(14), dp(11), dp(8), dp(11));

        TextView text = new TextView(this);
        text.setText(q);
        text.setTextSize(14f);
        text.setTextColor(getColor(R.color.ink));
        text.setSingleLine(true);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(text, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView delete = new TextView(this);
        delete.setText("×");
        delete.setTextSize(18f);
        delete.setTextColor(getColor(R.color.muted));
        delete.setGravity(Gravity.CENTER);
        delete.setPadding(dp(12), 0, dp(8), 0);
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

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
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
        videoStatus.setText("搜索中…");
        loadMore.setVisibility(View.GONE);
        buildSourceRows(keyword);

        BiliSearch.setLoginCookie(BiliAuth.isLoggedIn(this) ? BiliAuth.cookie(this) : null);
        loadPage(1, false);
    }

    private void buildSourceRows(final String q) {
        sourceBox.removeAllViews();
        String encoded = Uri.encode(q);
        sourceBox.addView(sourceRow("周边", "f7goods 同人周边",
                "在 f7goods 搜索「" + q + "」",
                "https://f7goods.com/search.html?q=" + encoded));
        sourceBox.addView(sourceRow("Wiki", "永远的7日之都 Wiki",
                "在 Wiki 搜索「" + q + "」",
                "https://f7d.huijiwiki.com/index.php?title=%E7%89%B9%E6%AE%8A:%E6%90%9C%E7%B4%A2"
                        + "&search=" + encoded + "&fulltext=1"));
        sourceBox.addView(sourceRow("贴吧", "永远的7日之都吧",
                "在贴吧搜索「" + q + "」",
                "https://tieba.baidu.com/f/search/res?ie=utf-8&qw=" + encoded));
    }

    private View sourceRow(String label, String site, String desc, final String url) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.card_bg);
        row.setPadding(dp(14), dp(11), dp(12), dp(11));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(label + " · " + site);
        title.setTextSize(13.5f);
        title.setTextColor(getColor(R.color.ink));
        title.setTypeface(Typeface.DEFAULT_BOLD);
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
        arrow.setTextSize(22f);
        arrow.setTextColor(getColor(R.color.accent));
        arrow.setPadding(dp(8), 0, dp(2), 0);
        row.addView(arrow);

        row.setOnClickListener(v -> WebSearchActivity.start(this, label, q(), url));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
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
        if (!append) videoBox.removeAllViews();
        for (MainActivity.Video v : result.items) {
            videoBox.addView(videoRow(v));
        }
        page = targetPage;
        hasMore = result.hasMore;
        int shown = videoBox.getChildCount();
        if (result.items.isEmpty()) {
            if (shown == 0) {
                videoStatus.setText("没有找到相关视频，换个关键词试试");
            } else {
                hasMore = false;
                videoStatus.setText("没有更多了");
            }
            loadMore.setVisibility(View.GONE);
        } else {
            videoStatus.setText("已显示 " + shown + " 条视频");
            loadMore.setText("加载更多");
            loadMore.setEnabled(true);
            loadMore.setVisibility(hasMore ? View.VISIBLE : View.GONE);
        }
    }

    private View videoRow(MainActivity.Video v) {
        View row = getLayoutInflater().inflate(R.layout.item_bili, videoBox, false);
        TextView title = row.findViewById(R.id.title);
        TextView author = row.findViewById(R.id.author);
        TextView meta = row.findViewById(R.id.meta);
        TextView category = row.findViewById(R.id.category);
        TextView play = row.findViewById(R.id.play);
        TextView duration = row.findViewById(R.id.duration);
        android.widget.ImageView cover = row.findViewById(R.id.cover);
        View tagFlow = row.findViewById(R.id.tagFlow);
        tagFlow.setVisibility(View.GONE);
        View rightColumn = (View) row.findViewById(R.id.star).getParent();
        rightColumn.setVisibility(View.GONE);
        row.findViewById(R.id.cardMore).setVisibility(View.GONE);
        row.findViewById(R.id.star).setVisibility(View.GONE);

        title.setText(v.title);
        if (v.author != null && !v.author.trim().isEmpty()) {
            author.setVisibility(View.VISIBLE);
            author.setText("UP · " + v.author);
        } else {
            author.setVisibility(View.GONE);
        }
        String date = formatDate(v.publishedAt);
        meta.setText(date);
        meta.setVisibility(date.isEmpty() ? View.GONE : View.VISIBLE);
        if (v.duration != null && !v.duration.isEmpty()) {
            duration.setText(v.duration);
            duration.setVisibility(View.VISIBLE);
        } else {
            duration.setVisibility(View.GONE);
        }
        if ("fanwork".equals(v.category)) {
            category.setText("同人视频");
            category.setTextColor(getColor(R.color.accent));
        } else if ("game".equals(v.category)) {
            category.setText("游戏视频");
            category.setTextColor(0xFF3D8B6E);
        } else {
            category.setText("其他");
            category.setTextColor(getColor(R.color.muted));
        }
        String playText = formatPlay(v.play);
        play.setText(playText);
        play.setVisibility(playText.isEmpty() ? View.GONE : View.VISIBLE);
        MainActivity.ImageLoader.load(v.cover, cover);

        row.setOnClickListener(x -> openVideo(v));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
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

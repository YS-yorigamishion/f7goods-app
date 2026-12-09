package com.f7goods.agg;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import dagger.hilt.android.AndroidEntryPoint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@AndroidEntryPoint
public class MainActivity extends ComponentActivity {

    private static final String HOME_F7 = "https://f7goods.com/";
    private static final String HOME_WIKI = "https://f7d.huijiwiki.com/wiki/%E9%A6%96%E9%A1%B5";
    private static final String DEFAULT_BFF = "http://10.0.2.2:3001";
    private static final int REQ_FILE = 1001;

    private FrameLayout content;
    private ActivityResultLauncher<Intent> settingsLauncher;
    private FrameLayout overlay;
    private final TextView[] tabs = new TextView[5];
    private int tab = 0;

    private WebView webF7;
    private WebView webWiki;
    private WebView detailWeb;
    private ExoPlayer player;
    private PlayerView playerView;

    private View tiebaView;
    private WebView tiebaWeb;
    private ListView tiebaList;
    private final List<Video> tiebaThreads = new ArrayList<>();
    private int tiebaPage = 0;

    private LinearLayout biliView;
    private LinearLayout chipRow;
    private RecyclerView biliList;
    private TextView biliStatus;
    private TextView biliLoginBtn;
    private boolean lastLoggedIn = false;
    private BiliRvAdapter adapter;
    private final List<Video> videos = new ArrayList<>();
    private final java.util.Set<String> videoIds = new java.util.HashSet<>();
    private int biliPage = 1;
    private int loadSeq = 0;
    private int emptyRounds = 0;
    private boolean newestFirst = true;
    private boolean loadingMore = false;
    private boolean biliHasMore = false;
    private boolean autoPaused = false;
    private int customBlockedTotal = 0;
    private int aiBlockedTotal = 0;
    private long lastLoadAt = 0L;
    private TextView loadMoreView;

    private String category = "all";
    private boolean blockAi = true;
    private SharedPreferences sp;
    private ValueCallback<Uri[]> fileCallback;
    private View overlayPage;
    private long backAt = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        sp = getSharedPreferences("agg", MODE_PRIVATE);
        blockAi = sp.getBoolean("blockAi", true);
        if (!sp.contains("blockWords")) {
            sp.edit().putString("blockWords", "单机,破解").apply();
        }

        content = findViewById(R.id.content);
        settingsLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> showTab(4));
        overlay = findViewById(R.id.overlay);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBackPressed();
            }
        });
        tabs[0] = findViewById(R.id.tab0);
        tabs[1] = findViewById(R.id.tab1);
        tabs[2] = findViewById(R.id.tab2);
        tabs[3] = findViewById(R.id.tab3);
        tabs[4] = findViewById(R.id.tab4);

        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            tabs[i].setOnClickListener(v -> showTab(index));
        }
        showTab(getPrefs().getInt("last_tab", 0));
    }

    private void showTab(int index) {
        getPrefs().edit().putInt("last_tab", index).apply();
        closeOverlay();
        tab = index;
        content.removeAllViews();
        View target;
        if (index == 0) {
            if (webF7 == null) webF7 = buildWebView(HOME_F7);
            target = webF7;
        } else if (index == 1) {
            if (webWiki == null) webWiki = buildWebView(HOME_WIKI);
            target = webWiki;
        } else if (index == 2) {
            if (biliView == null) biliView = buildBiliView();
            target = biliView;
            if (videos.isEmpty()) loadBili(false);
        } else if (index == 3) {
            target = com.huanchengfly.tieba.post.EmbeddedForumHostKt.createEmbeddedForumView(this);
        } else {
            target = buildMineView();
        }
        content.addView(target, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setTextColor(i == index ? getColor(R.color.accent) : getColor(R.color.muted));
            tabs[i].setTypeface(i == index ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    // ================= WebView =================

    /**
     * 周边页（f7goods.com）在移动端会自己渲染一条固定在底部的 .app-tabbar，
     * 和 App 自己的底栏叠成双底栏。2.10.3 曾直接把它隐藏，结果连带丢掉了
     * 「周边概览 / 近期活动 / 同人作者 / 同人企划 / 同人动态」5 个快捷入口。
     * 这里改为把站点这条导航搬到站点顶栏（52px）下方，变成 40px 高的横向
     * 图标 + 文字条；同时把站点为底栏预留的 --tabbar-clearance 归零，
     * 并把 body 顶部留白改成 92px（52 + 40），避免遮住正文。
     * 页面加载完成后注入一段常驻样式，站点用 JS 后插入的 tabbar 也会被
     * 同一条规则覆盖；选择器匹配不到时什么也不做。
     */
    private static final String SITE_QUICKNAV_CSS_JS =
            "(function(){try{"
            + "var id='f7agg-site-quicknav-top';"
            + "if(!document.getElementById(id)){"
            + "var s=document.createElement('style');s.id=id;"
            + "s.textContent='"
            + ":root{--tabbar-clearance:0px!important;}"
            + "@media (max-width:768px){"
            + ".app-tabbar{display:flex!important;position:fixed!important;"
            + "top:52px!important;bottom:auto!important;left:0!important;right:0!important;"
            + "height:40px!important;padding:0 6px!important;border-radius:0!important;"
            + "border-left:0!important;border-right:0!important;border-top:0!important;"
            + "background:rgba(246,242,235,.97)!important;"
            + "box-shadow:0 2px 8px rgba(34,32,30,.08)!important;z-index:1100!important;}"
            + ".tab-btn{flex-direction:row!important;gap:5px!important;font-size:12px!important;"
            + "min-height:36px!important;border-radius:12px!important;}"
            + ".tab-btn svg{width:18px!important;height:18px!important;}"
            + ".tab-btn.active{background:rgba(217,79,92,.10)!important;}"
            + ".tab-btn.active::before{display:none!important;}"
            + "body.app-mode{padding-top:92px!important;padding-bottom:0!important;}"
            + "}';"
            + "(document.head||document.documentElement).appendChild(s);}"
            + "var els=document.querySelectorAll('.app-tabbar');"
            + "for(var i=0;i<els.length;i++){"
            + "if(els[i].style.getPropertyValue('display')==='none'){"
            + "els[i].style.removeProperty('display');}}"
            + "}catch(e){}})()";

    private static boolean isF7GoodsUrl(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return host != null
                    && (host.equals("f7goods.com") || host.endsWith(".f7goods.com"));
        } catch (Exception e) {
            return false;
        }
    }

    private WebView buildWebView(String url) {
        WebView web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadsImagesAutomatically(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " F7Agg/0.1.0");
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setBackgroundColor(getColor(R.color.paper));
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                // 每次加载完成都注入：站内跳转、回退、刷新后都把站点快捷导航搬到顶部
                if (isF7GoodsUrl(url)) {
                    view.evaluateJavascript(SITE_QUICKNAV_CSS_JS, null);
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                return openExternalIfNeeded(request.getUrl());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                fileCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                    return true;
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
            }
        });
        web.loadUrl(url);
        return web;
    }

    private boolean openExternalIfNeeded(Uri uri) {
        if (uri == null) return false;
        String host = uri.getHost() == null ? "" : uri.getHost();
        if (host.endsWith("f7goods.com") || host.endsWith("huijiwiki.com") || host.endsWith("bilibili.com")) {
            return false;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception ignored) { }
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            if (fileCallback != null) {
                Uri[] result = null;
                if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                    result = new Uri[]{data.getData()};
                }
                fileCallback.onReceiveValue(result);
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    // ================= Bili page =================

    private LinearLayout buildBiliView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(10), dp(12), dp(2));

        TextView title = new TextView(this);
        title.setText("视频");
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColor(R.color.ink));
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        biliLoginBtn = new TextView(this);
        biliLoginBtn.setTextSize(12f);
        biliLoginBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        biliLoginBtn.setOnClickListener(v -> onBiliLoginClick());
        header.addView(biliLoginBtn);
        updateBiliLoginBtn();

        TextView blockBtn = new TextView(this);
        blockBtn.setText("屏蔽设置");
        blockBtn.setTextSize(12f);
        blockBtn.setTextColor(getColor(R.color.accent));
        blockBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        blockBtn.setOnClickListener(v -> editBlocks());
        header.addView(blockBtn);

        TextView refreshBtn = new TextView(this);
        refreshBtn.setText("刷新");
        refreshBtn.setTextSize(12f);
        refreshBtn.setTextColor(getColor(R.color.muted));
        refreshBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        refreshBtn.setOnClickListener(v -> loadBili(false));
        header.addView(refreshBtn);

        root.addView(header);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(14), dp(10), dp(14), dp(6));
        hs.addView(chipRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(hs);

        biliStatus = new TextView(this);
        biliStatus.setTextColor(getColor(R.color.muted));
        biliStatus.setTextSize(11f);
        biliStatus.setPadding(dp(16), dp(4), dp(16), dp(8));
        biliStatus.setText("加载中…");
        root.addView(biliStatus);

        biliList = new RecyclerView(this);
        biliList.setPadding(dp(12), 0, dp(12), dp(12));
        biliList.setClipToPadding(true);
        biliList.setItemAnimator(null);
        biliList.setBackgroundColor(getColor(R.color.paper));
        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        biliList.setLayoutManager(layoutManager);
        adapter = new BiliRvAdapter(this, new BiliRvAdapter.Callbacks() {
            @Override
            public void onPlay(Video v) {
                playVideo(v);
            }

            @Override
            public void onOpen(Video v) {
                openDetail(v.url, v.title);
            }
        });
        biliList.setAdapter(adapter);
        biliList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView view, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    autoPaused = false;
                }
            }

            @Override
            public void onScrolled(RecyclerView view, int dx, int dy) {
                if (dy <= 0) return;
                if (loadingMore || !biliHasMore) return;
                if (System.currentTimeMillis() - lastLoadAt < 1200L) return;
                int last = layoutManager.findLastVisibleItemPosition();
                if (last >= adapter.getItemCount() - 8) {
                    loadBili(true);
                }
            }
        });
        root.addView(biliList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rebuildChips();
        return root;
    }

    private void rebuildChips() {
        if (chipRow == null) return;
        chipRow.removeAllViews();
        addChip("全部", category.equals("all"), () -> { category = "all"; rebuildChips(); loadBili(false); });
        addChip("游戏视频", category.equals("game"), () -> { category = "game"; rebuildChips(); loadBili(false); });
        addChip("同人视频", category.equals("fanwork"), () -> { category = "fanwork"; rebuildChips(); loadBili(false); });
        addChip("其他", category.equals("other"), () -> { category = "other"; rebuildChips(); loadBili(false); });
        addChip(blockAi ? "已屏蔽 AI" : "显示 AI", blockAi, () -> {
            blockAi = !blockAi;
            sp.edit().putBoolean("blockAi", blockAi).apply();
            rebuildChips();
            loadBili(false);
        });
    }

    private void addChip(String label, boolean active, Runnable onClick) {
        TextView chip = new TextView(this);
        chip.setText(label);
        chip.setTextSize(12f);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(13), dp(7), dp(13), dp(7));
        chip.setBackgroundResource(active ? R.drawable.card_bg : R.drawable.chip_bg);
        chip.setTextColor(active ? getColor(R.color.accent) : getColor(R.color.muted));
        if (active) chip.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> onClick.run());
        chipRow.addView(chip);
    }

    private void updateBiliLoginBtn() {
        if (biliLoginBtn == null) return;
        if (BiliAuth.isLoggedIn(this)) {
            String name = BiliAuth.userName(this);
            biliLoginBtn.setText(name == null || name.isEmpty() ? "已登录" : name);
            biliLoginBtn.setTextColor(getColor(R.color.ink));
        } else {
            biliLoginBtn.setText("登录");
            biliLoginBtn.setTextColor(getColor(R.color.accent));
        }
    }

    private void onBiliLoginClick() {
        if (BiliAuth.isLoggedIn(this)) {
            String name = BiliAuth.userName(this);
            new AlertDialog.Builder(this)
                    .setTitle("B 站账号")
                    .setMessage(name == null || name.isEmpty() ? "已登录" : "已登录：" + name)
                    .setPositiveButton("退出登录", (d, w) -> {
                        BiliAuth.logout(this);
                        lastLoggedIn = false;
                        updateBiliLoginBtn();
                        loadBili(false);
                    })
                    .setNegativeButton("关闭", null)
                    .show();
        } else {
            startActivity(new Intent(this, BiliLoginActivity.class));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean now = BiliAuth.isLoggedIn(this);
        updateBiliLoginBtn();
        if (now != lastLoggedIn) {
            lastLoggedIn = now;
            if (biliList != null) loadBili(false);
        }
    }

    private void loadBili(boolean more) {
        final int seq = ++loadSeq;
        String loginCookie = BiliAuth.isLoggedIn(this) ? BiliAuth.cookie(this) : null;
        DirectBili.setLoginCookie(loginCookie);
        BiliSearch.setLoginCookie(loginCookie);
        final String base = sp.getString("bff", "").trim();
        final List<Video> backup = new ArrayList<>(videos);
        final int page;
        if (more) {
            if (loadingMore) return;
            page = biliPage + 1;
        } else {
            page = 1;
            biliPage = 1;
            customBlockedTotal = 0;
            aiBlockedTotal = 0;
            emptyRounds = 0;
            autoPaused = false;
            videos.clear();
            videoIds.clear();
            if (adapter != null) adapter.submit(new ArrayList<>());
            biliStatus.setText("加载中…");
        }
        loadingMore = true;
        new Thread(() -> {
            try {
                Result r;
                String mode;
                if (base.isEmpty() || "direct".equalsIgnoreCase(base)) {
                    Result primary = null;
                    Exception primaryError = null;
                    try {
                        primary = DirectBili.fetch(category, blockAi, page, newestFirst);
                    } catch (Exception e) {
                        primaryError = e;
                    }
                    if (primary != null && !primary.items.isEmpty()) {
                        r = primary;
                        mode = "B 站抓取";
                    } else {
                        try {
                            r = BiliSearch.fetch(category, blockAi, page);
                            mode = primary == null ? "抓取失败，已用 wbi" : "抓取为空，已用 wbi";
                        } catch (Exception wbiError) {
                            if (primary != null) {
                                r = primary;
                                mode = "B 站抓取（本页无新内容）";
                            } else {
                                throw primaryError != null ? primaryError : wbiError;
                            }
                        }
                    }
                } else {
                    try {
                        r = BiliApi.fetch(base, category, blockAi, (page - 1) * 40);
                        mode = "BFF " + base;
                    } catch (Exception bffError) {
                        try {
                            r = DirectBili.fetch(category, blockAi, page, newestFirst);
                            mode = "BFF 不可用，已直连 B 站";
                        } catch (Exception directError) {
                            r = BiliSearch.fetch(category, blockAi, page);
                            mode = "BFF 与抓取均失败，已用搜索接口";
                        }
                    }
                }
                final Result result = r;
                final String modeText = mode;
                runOnUiThread(() -> {
                    if (seq != loadSeq) return;
                    loadingMore = false;
                    String[] anyWords = splitWords(sp.getString("blockWords", ""));
                    String[] titleWords = splitWords(sp.getString("blockTitleWords", ""));
                    int blockedCustom = 0;
                    int added = 0;
                    for (Video v : result.items) {
                        if (isBlockedVideo(v, anyWords, titleWords)) {
                            blockedCustom++;
                            continue;
                        }
                        if (videoIds.add(v.id)) {
                            videos.add(v);
                            added++;
                        }
                    }
                    videos.sort((a, b) -> String.valueOf(b.publishedAt)
                            .compareTo(String.valueOf(a.publishedAt)));
                    if (adapter != null) adapter.submit(videos);
                    if (!videos.isEmpty()) VideoCache.save(MainActivity.this, videos);
                    customBlockedTotal += blockedCustom;
                    aiBlockedTotal += result.aiDropped;
                    biliPage = page;
                    biliHasMore = result.hasMore;
                    lastLoadAt = System.currentTimeMillis();
                    if (videos.isEmpty()) {
                        biliStatus.setText(modeText + " · 没有拿到内容，点「刷新」或检查网络");
                    } else {
                        biliStatus.setText(modeText + " · 已加载 " + videos.size()
                                + " 条 · 屏蔽 " + customBlockedTotal);
                    }
                    if (added == 0 && !result.items.isEmpty()
                            && anyWords.length == 0 && titleWords.length == 0) {
                        int rescue = 0;
                        for (Video v : result.items) {
                            if (videoIds.add(v.id)) {
                                videos.add(v);
                                rescue++;
                            }
                            if (rescue >= 10) break;
                        }
                        videos.sort((a, b) -> String.valueOf(b.publishedAt)
                                .compareTo(String.valueOf(a.publishedAt)));
                        if (adapter != null) adapter.submit(videos);
                        biliStatus.setText("本页无新内容，已保底显示 " + rescue + " 条");
                    } else if (added == 0 && blockedCustom > 0 && !more) {
                        biliStatus.setText("本页内容均被屏蔽规则过滤（" + blockedCustom
                                + " 条），换个关键词或放宽规则");
                    }
                    if (more && added == 0 && result.hasMore && emptyRounds < 5) {
                        emptyRounds++;
                        if (biliList != null) biliList.postDelayed(() -> loadBili(true), 400);
                    } else if (added > 0) {
                        emptyRounds = 0;
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (seq != loadSeq) return;
                    loadingMore = false;
                    if (videos.isEmpty()) {
                        List<Video> cached = VideoCache.load(MainActivity.this);
                        if (!cached.isEmpty()) {
                            videos.addAll(cached);
                            for (Video v : cached) videoIds.add(v.id);
                            if (adapter != null) adapter.submit(videos);
                            biliStatus.setText("离线缓存 · 已加载 " + videos.size() + " 条");
                            return;
                        }
                    }
                    if (videos.isEmpty() && !backup.isEmpty()) {
                        videos.addAll(backup);
                        if (adapter != null) adapter.submit(videos);
                    }
                    biliStatus.setText("加载失败：" + e.getMessage());
                });
            }
        }, "bili-load").start();
    }
    // ================= Mine =================

    private ScrollView buildMineView() {
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));
        sv.addView(root);

        TextView title = new TextView(this);
        title.setText("我的");
        title.setTextSize(22f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColor(R.color.ink));
        root.addView(title);

        addMineRow(root, "收藏夹", () -> openFavorites());
        addMineRow(root, "屏蔽关键词", () -> editBlocks());
        addMineRow(root, "贴吧设置", () -> {
            showTab(4);
            Intent intent = new Intent();
            intent.setClassName(this, "com.huanchengfly.tieba.post.SettingsActivity");
            startActivity(intent);
        });
        addMineRow(root, "B 站账号", () -> {
            if (BiliAuth.isLoggedIn(this)) {
                String name = BiliAuth.userName(this);
                new AlertDialog.Builder(this)
                        .setTitle("B 站账号")
                        .setMessage(name.isEmpty() ? "已登录" : "已登录：" + name)
                        .setPositiveButton("退出登录", (d, w) -> {
                            BiliAuth.logout(this);
                            Toast.makeText(this, "已退出 B 站账号", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("关闭", null)
                        .show();
            } else {
                startActivity(new Intent(this, BiliLoginActivity.class));
            }
        });
        addMineRow(root, "崩溃日志", () -> showCrashLog());
        addMineRow(root, "BFF 地址", () -> editBff());
        addMineRow(root, "清除缓存与 Cookie", () -> {
            if (webF7 != null) webF7.clearCache(true);
            if (webWiki != null) webWiki.clearCache(true);
            CookieManager.getInstance().removeAllCookies(null);
            Toast.makeText(this, "已清除", Toast.LENGTH_SHORT).show();
        });
        addMineRow(root, "关于", () -> new AlertDialog.Builder(this)
                .setTitle("f7goods 聚合")
                .setMessage("v" + getAppVersionName() + "\n\n周边 / Wiki 使用网页直连，视频页由自建 BFF 聚合 B 站标签内容。\nBFF：" + sp.getString("bff", ""))
                .setPositiveButton("好", null)
                .show());
        return sv;
    }

    private String getAppVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "unknown";
        }
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences("f7agg_ui", MODE_PRIVATE);
    }

    private void showCrashLog() {
        java.io.File file = new java.io.File(getFilesDir(), "crash-last.txt");
        String text;
        try {
            text = file.exists()
                    ? new String(java.nio.file.Files.readAllBytes(file.toPath()), "UTF-8")
                    : "暂无崩溃记录";
        } catch (Exception e) {
            text = "读取失败: " + e;
        }
        final String content = text;
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        android.widget.TextView view = new android.widget.TextView(this);
        view.setText(text);
        view.setTextSize(11f);
        view.setTextIsSelectable(true);
        view.setPadding(dp(16), dp(16), dp(16), dp(16));
        scroll.addView(view);
        new android.app.AlertDialog.Builder(this)
                .setTitle("最近一次崩溃")
                .setView(scroll)
                .setPositiveButton("复制", (d, w) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", content));
                    android.widget.Toast.makeText(this, "已复制", android.widget.Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void editBlocks() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));

        String currentCustom = sp.getString("blockWords", "");
        String currentTitle = sp.getString("blockTitleWords", "");
        TextView summary = new TextView(this);
        StringBuilder current = new StringBuilder("当前生效：AI 关键词（" + (blockAi ? "开" : "关") + "）");
        if (!currentCustom.trim().isEmpty()) current.append(" · ").append(currentCustom.trim());
        if (!currentTitle.trim().isEmpty()) current.append(" · 仅标题：").append(currentTitle.trim());
        summary.setText(current.toString());
        summary.setTextSize(12f);
        summary.setTextColor(getColor(R.color.ink));
        summary.setPadding(0, 0, 0, dp(10));
        box.addView(summary);

        TextView label1 = new TextView(this);
        label1.setText("标题 + 标签命中即屏蔽（逗号分隔）");
        label1.setTextSize(12f);
        label1.setTextColor(getColor(R.color.muted));
        box.addView(label1);

        EditText any = new EditText(this);
        any.setText(sp.getString("blockWords", ""));
        any.setHint("例如：AI绘画, 广告, 代购");
        any.setSingleLine(false);
        box.addView(any);

        TextView label2 = new TextView(this);
        label2.setText("仅标题命中即屏蔽（逗号分隔）");
        label2.setTextSize(12f);
        label2.setTextColor(getColor(R.color.muted));
        label2.setPadding(0, dp(12), 0, 0);
        box.addView(label2);

        EditText titleOnly = new EditText(this);
        titleOnly.setText(sp.getString("blockTitleWords", ""));
        titleOnly.setHint("例如：录播, 低质");
        box.addView(titleOnly);

        new AlertDialog.Builder(this)
                .setTitle("屏蔽关键词")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    sp.edit()
                            .putString("blockWords", any.getText().toString())
                            .putString("blockTitleWords", titleOnly.getText().toString())
                            .apply();
                    customBlockedTotal = 0;
                    aiBlockedTotal = 0;
                    loadBili(false);
                    Toast.makeText(this, "屏蔽规则已生效", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

        private void addMineRow(LinearLayout parent, String label, Runnable onClick) {
        TextView row = new TextView(this);
        row.setText(label);
        row.setTextSize(14f);
        row.setTextColor(getColor(R.color.ink));
        row.setPadding(dp(14), dp(16), dp(14), dp(16));
        row.setBackgroundResource(R.drawable.card_bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        row.setLayoutParams(lp);
        row.setOnClickListener(v -> onClick.run());
        parent.addView(row);
    }

    private void editBff() {
        EditText input = new EditText(this);
        input.setText(sp.getString("bff", ""));
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("BFF 地址")
                .setView(input)
                .setPositiveButton("保存", (d, w) -> {
                    String value = input.getText().toString().trim();
                    if (!value.startsWith("http")) value = "http://" + value;
                    sp.edit().putString("bff", value).apply();
                    videos.clear();
                    loadBili(false);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ================= Favorites =================

    private void openFavorites() {
        List<Video> favs = Prefs.loadFavorites(this);
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(getColor(R.color.paper));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(getColor(R.color.card));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(getColor(R.color.ink));
        back.setPadding(dp(14), 0, dp(14), 0);
        back.setOnClickListener(v -> closeOverlay());
        bar.addView(back);
        TextView t = new TextView(this);
        t.setText("收藏夹 · " + favs.size());
        t.setTextSize(15f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(getColor(R.color.ink));
        bar.addView(t);
        page.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(8));
        list.setPadding(dp(12), dp(58), dp(12), dp(12));
        list.setClipToPadding(false);
        BiliAdapter favAdapter = new BiliAdapter(this, favs, false);
        list.setAdapter(favAdapter);
        list.setOnItemClickListener((p, v, pos, id) -> openDetail(favs.get(pos).url, favs.get(pos).title));
        page.addView(list);

        showOverlay(page);
    }

    // ================= Detail =================

    private void playVideo(Video v) {
        String detailBvid = v.url != null && v.url.contains("/video/")
                ? v.url.substring(v.url.indexOf("/video/") + 7).split("[?#/]")[0]
                : "";
        if (!detailBvid.isEmpty()) {
            Intent detail = new Intent(this, BiliVideoDetailActivity.class);
            detail.putExtra("bvid", detailBvid);
            detail.putExtra("title", v.title);
            startActivity(detail);
            return;
        }
        closeOverlay();
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(Color.BLACK);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor("#CC000000"));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(Color.WHITE);
        back.setPadding(dp(14), 0, dp(10), 0);
        back.setOnClickListener(x -> closeOverlay());
        bar.addView(back);
        TextView t = new TextView(this);
        t.setText(v.title);
        t.setTextSize(13f);
        t.setTextColor(Color.WHITE);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        page.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        final TextView status = new TextView(this);
        status.setText("解析中…");
        status.setTextColor(Color.WHITE);
        status.setTextSize(13f);
        status.setGravity(Gravity.CENTER);
        page.addView(status, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        playerView = new PlayerView(this);
        playerView.setBackgroundColor(Color.BLACK);
        page.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        showOverlay(page);

        final String bvid = v.url.contains("/video/")
                ? v.url.substring(v.url.indexOf("/video/") + 7).split("[?#/]")[0]
                : "";
        new Thread(() -> {
            try {
                String cid = BiliApi.fetchCid(bvid);
                String stream = BiliApi.fetchStream(bvid, cid);
                runOnUiThread(() -> {
                    status.setVisibility(View.GONE);
                    startPlayer(stream, v);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(this, "内置播放失败，改用网页", Toast.LENGTH_SHORT).show();
                    closeOverlay();
                    openDetail(v.url, v.title);
                });
            }
        }, "bili-play").start();
    }

    private void startPlayer(String stream, Video v) {
        try {
            if (player != null) {
                player.release();
                player = null;
            }
            player = new ExoPlayer.Builder(this).build();
            playerView.setPlayer(player);

            Map<String, String> headers = new HashMap<>();
            headers.put("Referer", "https://www.bilibili.com/");
            headers.put("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
            String cookie = CookieManager.getInstance().getCookie("https://www.bilibili.com");
            if (cookie != null && !cookie.isEmpty()) {
                headers.put("Cookie", cookie);
            }

            DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                    .setUserAgent(headers.get("User-Agent"))
                    .setDefaultRequestProperties(headers)
                    .setAllowCrossProtocolRedirects(true);
            ProgressiveMediaSource source = new ProgressiveMediaSource.Factory(http)
                    .createMediaSource(MediaItem.fromUri(stream));

            player.setMediaSource(source);
            player.addListener(new androidx.media3.common.Player.Listener() {
                @Override
                public void onPlayerError(androidx.media3.common.PlaybackException error) {
                    Toast.makeText(MainActivity.this, "播放失败，改用网页", Toast.LENGTH_SHORT).show();
                    closeOverlay();
                    openDetail(v.url, v.title);
                }
            });
            player.prepare();
            player.play();
        } catch (Exception e) {
            closeOverlay();
            openDetail(v.url, v.title);
        }
    }

    private static final String TIEBA_JS =
            "(function(){var m={};var as=document.querySelectorAll('a[href*=\"/p/\"]');"
            + "for(var i=0;i<as.length;i++){var a=as[i];var h=a.href;"
            + "if(!/\\/p\\/\\d+/.test(h))continue;"
            + "var t=(a.innerText||a.textContent||'').replace(/\\s+/g,' ').trim();"
            + "var c=t.indexOf('回复于');if(c>0)t=t.substring(0,c);"
            + "t=t.replace(/关注/g,'').trim();"
            + "if(t.length<8&&!/[【\\[]/.test(t))continue;"
            + "if(!m[h]||t.length>m[h].t.length)m[h]={t:t,h:h};}"
            + "var out=[];for(var k in m)out.push({t:m[k].t,h:m[k].h,a:'',r:'',d:''});"
            + "return JSON.stringify(out);})()";

    private View buildTiebaView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(12), dp(12), dp(6));

        TextView title = new TextView(this);
        title.setText("永远的7日之都吧");
        title.setTextSize(17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColor(R.color.ink));
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView more = new TextView(this);
        more.setText("下一页");        more.setTextSize(12f);
        more.setTextColor(getColor(R.color.accent));
        more.setPadding(dp(10), dp(8), dp(4), dp(8));
        more.setOnClickListener(v -> {
            tiebaPage++;
            tiebaList.setVisibility(View.GONE);
            tiebaWeb.setVisibility(View.VISIBLE);
            loadTiebaPage(tiebaPage);
        });
        header.addView(more);
        root.addView(header);

        FrameLayout stack = new FrameLayout(this);

        tiebaWeb = new WebView(this);
        WebSettings s = tiebaWeb.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
        tiebaWeb.setBackgroundColor(getColor(R.color.paper));
        tiebaWeb.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                view.postDelayed(() -> extractTieba(0), 1200);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                return openExternalIfNeeded(request.getUrl());
            }
        });
        stack.addView(tiebaWeb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        tiebaList = new ListView(this);
        tiebaList.setDividerHeight(dp(8));
        tiebaList.setDivider(null);
        tiebaList.setPadding(dp(10), dp(4), dp(10), dp(10));
        tiebaList.setClipToPadding(false);
        tiebaList.setVisibility(View.GONE);
        tiebaList.setAdapter(new TiebaAdapter());
        tiebaList.setOnItemClickListener((parent, view, position, id) -> {
            Video t = tiebaThreads.get(position);
            openDetail(t.url, t.title);
        });
        stack.addView(tiebaList, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(stack, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        loadTiebaPage(0);
        return root;
    }

    private void loadTiebaPage(int page) {
        try {
            String kw = java.net.URLEncoder.encode("永远的7日之都", "UTF-8");
            tiebaWeb.loadUrl("https://tieba.baidu.com/f?kw=" + kw + "&ie=utf-8&pn=" + (page * 50));
        } catch (Exception ignored) { }
    }

    private static String cleanTiebaTitle(String s) {
        if (s == null) return "";
        int cut = s.indexOf("回复于");
        if (cut > 0) s = s.substring(0, cut);
        s = s.replace("关注", " ").replaceAll("\\s+", " ").trim();
        return s;
    }

    private View buildTiebaLaunchView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(getColor(R.color.paper));

        TextView title = new TextView(this);
        title.setText("永远的7日之都吧");
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColor(R.color.ink));
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("已在「永七吧」中打开");
        hint.setTextSize(13f);
        hint.setTextColor(getColor(R.color.muted));
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(10), 0, dp(18));
        root.addView(hint);

        TextView open = new TextView(this);
        open.setText("再次打开");
        open.setTextSize(14f);
        open.setTextColor(getColor(R.color.accent));
        open.setGravity(Gravity.CENTER);
        open.setPadding(dp(18), dp(10), dp(18), dp(10));
        open.setOnClickListener(v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.f7goods.fluxtie");
            if (i != null) startActivity(i);
        });
        root.addView(open);
        return root;
    }

        private void extractTieba(int attempt) {
        tiebaWeb.evaluateJavascript(TIEBA_JS, result -> {
            try {
                Object decoded = new org.json.JSONTokener(result).nextValue();
                String json = decoded instanceof String ? (String) decoded : result;
                JSONArray arr = new JSONArray(json);
                if (arr.length() == 0) {
                    if (attempt < 3) {
                        tiebaWeb.postDelayed(() -> extractTieba(attempt + 1), 1200);
                        return;
                    }
                    tiebaWeb.setVisibility(View.VISIBLE);
                    tiebaList.setVisibility(View.GONE);
                    return;
                }
                int added = 0;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String href = o.optString("h");
                    boolean dup = false;
                    for (Video old : tiebaThreads) {
                        if (old.url.equals(href)) { dup = true; break; }
                    }
                    if (dup) continue;
                    Video t = new Video();
                    t.id = href;
                    t.title = cleanTiebaTitle(o.optString("t"));
                    t.author = o.optString("a");
                    t.tags = o.optString("r");
                    t.publishedAt = o.optString("d");
                    t.url = href;
                    t.category = "tieba";
                    tiebaThreads.add(t);
                    added++;
                }
                if (added > 0) {
                    tiebaList.setVisibility(View.VISIBLE);
                    tiebaWeb.setVisibility(View.GONE);
                    ((BaseAdapter) tiebaList.getAdapter()).notifyDataSetChanged();
                } else {
                    tiebaWeb.setVisibility(View.VISIBLE);
                    tiebaList.setVisibility(View.GONE);
                }
            } catch (Exception e) {
                if (attempt < 3) {
                    tiebaWeb.postDelayed(() -> extractTieba(attempt + 1), 1200);
                    return;
                }
                tiebaWeb.setVisibility(View.VISIBLE);
                tiebaList.setVisibility(View.GONE);
            }
        });
    }

    class TiebaAdapter extends BaseAdapter {
        @Override
        public int getCount() { return tiebaThreads.size(); }

        @Override
        public Object getItem(int position) { return tiebaThreads.get(position); }

        @Override
        public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout item = new LinearLayout(MainActivity.this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setBackgroundResource(R.drawable.card_bg);
            item.setPadding(dp(12), dp(10), dp(12), dp(10));

            Video t = tiebaThreads.get(position);
            TextView title = new TextView(MainActivity.this);
            title.setText(t.title);
            title.setTextSize(14f);
            title.setTextColor(getColor(R.color.ink));
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            item.addView(title);

            TextView meta = new TextView(MainActivity.this);
            StringBuilder sb = new StringBuilder();
            if (t.author != null && !t.author.isEmpty()) sb.append(t.author);
            if (t.tags != null && !t.tags.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(t.tags).append(" 回复");
            }
            if (t.publishedAt != null && !t.publishedAt.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(t.publishedAt);
            }
            meta.setText(sb.toString());
            meta.setTextSize(11f);
            meta.setTextColor(getColor(R.color.muted));
            meta.setPadding(0, dp(5), 0, 0);
            item.addView(meta);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            item.setLayoutParams(lp);
            return item;
        }
    }

        private void openDetail(String url, String title) {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(getColor(R.color.paper));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(getColor(R.color.card));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(getColor(R.color.ink));
        back.setPadding(dp(14), 0, dp(10), 0);
        back.setOnClickListener(v -> closeOverlay());
        bar.addView(back);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(13f);
        t.setTextColor(getColor(R.color.ink));
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        page.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        detailWeb = new WebView(this);
        WebSettings s = detailWeb.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUserAgentString(s.getUserAgentString() + " F7Agg/0.1.0");
        detailWeb.setBackgroundColor(getColor(R.color.paper));
        detailWeb.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                return openExternalIfNeeded(request.getUrl());
            }
        });
        detailWeb.loadUrl(url);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.topMargin = dp(52);
        page.addView(detailWeb, lp);

        showOverlay(page);
    }

    private void showOverlay(View page) {
        overlay.removeAllViews();
        overlay.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setVisibility(View.VISIBLE);
    }

    private void closeOverlay() {
        if (overlay.getVisibility() == View.VISIBLE) {
            overlay.removeAllViews();
            overlay.setVisibility(View.GONE);
        }
        detailWeb = null;
    }

    // ================= back =================

    @Override
    public void onBackPressed() {
        handleBackPressed();
    }

    private void handleBackPressed() {
        if (overlay.getVisibility() == View.VISIBLE) {
            if (detailWeb != null && detailWeb.canGoBack()) {
                detailWeb.goBack();
            } else {
                closeOverlay();
            }
            return;
        }
        if (tab == 0 && webF7 != null && webF7.canGoBack()) {
            webF7.goBack();
            return;
        }
        if (tab == 1 && webWiki != null && webWiki.canGoBack()) {
            webWiki.goBack();
            return;
        }
        if (tab != 0) {
            showTab(0);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - backAt < 2000) {
            // 退出请直接 finish()。不能调 super.onBackPressed()：
            // ComponentActivity.onBackPressed() 会经 OnBackPressedDispatcher 重新派发到
            // 本 Activity 注册的 OnBackPressedCallback（见上方 addCallback），回调又进入
            // handleBackPressed()，在“再按一次退出”的 2 秒窗口内形成
            // handleBackPressed -> super.onBackPressed -> callback -> handleBackPressed
            // 的无限递归，最终 StackOverflowError（item 12）。
            finish();
        } else {
            backAt = now;
            Toast.makeText(this, "再按一次退出", Toast.LENGTH_SHORT).show();
        }
    }

    private static String[] splitWords(String value) {
        if (value == null || value.trim().isEmpty()) return new String[0];
        return value.split("[,\\s，、;；]+");
    }

    static boolean isRelevantVideo(Video v) {
        if (v == null) return false;
        String text = ((v.title == null ? "" : v.title) + " "
                + (v.tags == null ? "" : v.tags) + " "
                + (v.author == null ? "" : v.author)).toLowerCase(java.util.Locale.ROOT);
        if (text.contains("永远的7日之都") || text.contains("永远的七日之都")
                || text.contains("七日之都") || text.contains("7日之都")) {
            return true;
        }
        boolean weak = text.contains("七都") || text.contains("永7") || text.contains("永七");
        if (!weak) return false;
        String[] lore = {
                "艾莉兹", "大零", "羽根", "月岛", "幽桐", "彼安汀", "提亚马特", "维恩",
                "观月绫", "奥露西娅", "交界都市", "神器使", "指挥使", "庭院", "公会战",
                "记忆殿堂", "影装", "契约", "琪拉", "伊萨克", "格雷穆", "瑟拉", "蕾娜",
                "沙耶", "露西", "安托涅瓦", "青檀", "夜刃", "黑门", "轮回"
        };
        for (String l : lore) {
            if (text.contains(l)) return true;
        }
        return false;
    }
    private boolean isBlockedVideo(Video v, String[] anyWords, String[] titleWords) {
        if (v == null) return true;
        if (containsAny(v.title, titleWords)) return true;
        String titleTags = (v.title == null ? "" : v.title) + " " + (v.tags == null ? "" : v.tags);
        String full = titleTags + " " + (v.author == null ? "" : v.author)
                + " " + (v.typename == null ? "" : v.typename);
        if (containsAny(full, anyWords)) return true;
        if (blockAi && (isAiLike(full) || hasAiWord(titleTags))) return true;
        return false;
    }

    private boolean hasAiWord(String text) {
        String s = text == null ? "" : text.toLowerCase(java.util.Locale.ROOT);
        return java.util.regex.Pattern.compile("(^|[^a-z])ai([^a-z]|$)").matcher(s).find();
    }

    private boolean isAiLike(String text) {
        String s = text == null ? "" : text.toLowerCase(java.util.Locale.ROOT);
        if (s.contains("ai绘画") || s.contains("ai画") || s.contains("ai翻唱")
                || s.contains("ai生成") || s.contains("ai视频") || s.contains("ai作画")
                || s.contains("ai配音") || s.contains("ai cover") || s.contains("suno")) {
            return true;
        }
        return false;
    }

    private static boolean containsAny(String haystack, String[] words) {
        if (haystack == null || words == null || words.length == 0) return false;
        String hay = haystack.toLowerCase(Locale.ROOT);
        for (String word : words) {
            String w = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
            if (!w.isEmpty() && hay.contains(w)) return true;
        }
        return false;
    }

        private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ================= model / api / adapter =================

    static class Video {
        String id, title, cover, author, publishedAt, category, duration, url, tags, typename;
        int play;

        String metaKey() {
            return (author == null ? "" : author) + "|" + (publishedAt == null ? "" : publishedAt)
                    + "|" + (category == null ? "" : category) + "|" + play
                    + "|" + (duration == null ? "" : duration) + "|" + (tags == null ? "" : tags);
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("title", title);
                o.put("cover", cover);
                o.put("author", author);
                o.put("publishedAt", publishedAt);
                o.put("category", category);
                o.put("duration", duration);
                o.put("url", url);
                o.put("play", play);
            } catch (Exception ignored) { }
            return o;
        }

        static Video fromJson(JSONObject o) {
            Video v = new Video();
            v.id = o.optString("id");
            v.title = o.optString("title");
            v.cover = o.optString("cover");
            v.author = o.optString("author");
            v.publishedAt = o.optString("publishedAt");
            v.category = o.optString("category");
            v.duration = o.optString("duration");
            v.url = o.optString("url");
            v.play = o.optInt("play");
            return v;
        }
    }

    static class Result {
        List<Video> items = new ArrayList<>();
        int total;
        int aiDropped;
        boolean hasMore;
    }

    static class DirectBili {
        private static final String API = "https://api.bilibili.com/x/web-interface/search/type";
        private static final String[] TERMS = {
                "永远的7日之都"
        };

        /** 只搜一个词，靠结果校验保精度：强关键词直接通过，弱简称必须带七都专有名词 */
        private static boolean isRelevant(Video v) {
            return MainActivity.isRelevantVideo(v);
        }

        static class TermResult {
            List<Video> items = new ArrayList<>();
            int aiDropped;
        }

        static class Query {
            final String term;
            final long begin;
            final long end;
            final int page;

            Query(String term, long begin, long end, int page) {
                this.term = term;
                this.begin = begin;
                this.end = end;
                this.page = page;
            }
        }

        private static final String[] GAME = {
                "实况", "攻略", "抽卡", "卡池", "强度", "版本", "战斗", "副本",
                "活动", "教学", "评测", "解说", "速通", "培养", "阵容", "开荒"
        };
        private static final String[] FAN_STRONG = {
                "同人", "手书", "mmd", "绘画", "插画", "曲绘", "翻唱", "配音",
                "广播剧", "同人曲", "二创", "剪辑", "动画", "漫画"
        };
        private static final String[] FAN_WEAK = {
                "同人", "手书", "mmd", "绘画", "插画", "二创", "剪辑", "曲绘", "翻唱", "配音"
        };

        private static final int FIRST_PAGE_SIZE = 30;
        private static final int NEXT_PAGE_SIZE = 40;
        private static final Object CURSOR_LOCK = new Object();
        private static final java.util.Set<String> EMITTED =
                java.util.Collections.synchronizedSet(new java.util.HashSet<>());
        private static int cursor = 0;
        private static String loginCookie = null;

        static void setLoginCookie(String cookie) {
            loginCookie = (cookie == null || cookie.trim().isEmpty()) ? null : cookie;
        }

        static Result fetch(String category, boolean blockAi, int page, boolean newestFirst) throws Exception {
            final int safePage = Math.max(1, page);
            if (safePage <= 1) {
                synchronized (EMITTED) {
                    EMITTED.clear();
                }
                synchronized (CURSOR_LOCK) {
                    cursor = 1;
                }
            }
            final int limit = safePage <= 1 ? FIRST_PAGE_SIZE : NEXT_PAGE_SIZE;

            List<Video> pool = new ArrayList<>();
            int aiDropped = 0;
            boolean reachedEnd = false;
            int rounds = 0;
            while (pool.size() < limit && rounds < 15) {
                int searchPage;
                synchronized (CURSOR_LOCK) {
                    searchPage = cursor;
                    if (searchPage > 50) {
                        reachedEnd = true;
                        break;
                    }
                    cursor = searchPage + 1;
                }
                TermResult tr = fetchQuery(
                        new Query(TERMS[0], 0, 0, searchPage), blockAi, newestFirst);
                aiDropped += tr.aiDropped;
                if (tr.items.isEmpty()) {
                    reachedEnd = true;
                    break;
                }
                for (Video v : tr.items) {
                    if (pool.size() >= limit) break;
                    if (!isRelevant(v)) continue;
                    if (!"all".equals(category) && !category.equals(v.category)) continue;
                    boolean fresh;
                    synchronized (EMITTED) {
                        fresh = EMITTED.add(v.id);
                    }
                    if (fresh) pool.add(v);
                }
                rounds++;
            }

            Result r = new Result();
            r.items = pool;
            r.total = pool.size();
            r.aiDropped = aiDropped;
            r.hasMore = !reachedEnd && !pool.isEmpty();
            return r;
        }
        private static TermResult fetchQuery(Query q, boolean blockAi, boolean newestFirst) {
            TermResult tr = new TermResult();
            try {
                String url = API + "?search_type=video&page=" + q.page
                        + "&order=" + (newestFirst ? "pubdate" : "totalrank")
                        + (q.begin > 0
                        ? "&pubtime_begin_s=" + q.begin + "&pubtime_end_s=" + q.end
                        : "")
                        + "&keyword=" + URLEncoder.encode(q.term, "UTF-8");
                String cookie = loginCookie != null ? loginCookie : fetchCookie();
                String body;
                try {
                    body = request(url, cookie);
                } catch (Exception first) {
                    Thread.sleep(1200);
                    cookie = fetchCookie();
                    body = request(url, cookie);
                }
                JSONObject o = new JSONObject(body);
                if (o.optInt("code") != 0) return tr;
                JSONObject data = o.optJSONObject("data");
                JSONArray arr = data == null ? null : data.optJSONArray("result");
                if (arr == null) return tr;

                for (int i = 0; i < arr.length(); i++) {
                    JSONObject raw = arr.getJSONObject(i);
                    Video v = new Video();
                    String bvid = raw.optString("bvid");
                    v.id = "bili:" + (bvid.isEmpty() ? String.valueOf(raw.optLong("aid")) : bvid);
                    v.title = strip(raw.optString("title"));
                    v.author = raw.optString("author");
                    long pub = raw.optLong("pubdate");
                    v.publishedAt = pub > 0 ? iso(pub) : "";
                    v.url = bvid.isEmpty() ? raw.optString("arcurl")
                            : "https://www.bilibili.com/video/" + bvid;
                    String pic = raw.optString("pic");
                    v.cover = pic.startsWith("//") ? "https:" + pic : pic;
                    v.duration = raw.optString("duration");
                    v.play = raw.optInt("play");
                    v.tags = raw.optString("tag");
                    v.typename = raw.optString("typename");
                    v.category = classify(v.title, v.tags, v.typename);

                    String haystack = v.title + " " + v.tags + " " + raw.optString("description");
                    boolean fanQuery = q.term.contains("同人") || q.term.contains("手书") || q.term.contains("MMD");
                    String hayLower = norm(haystack);
                    boolean fanTag = hayLower.contains("同人") || hayLower.contains("手书")
                            || hayLower.contains("mmd") || hayLower.contains("二创") || hayLower.contains("绘画");
                    if (!containsTerm(haystack) && !(fanQuery && fanTag)) continue;
                    if (blockAi && looksAi(haystack)) { tr.aiDropped++; continue; }
                    tr.items.add(v);
                }
            } catch (Exception ignored) {
            }
            return tr;
        }

        private static String request(String url, String cookie) throws Exception {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
            conn.setRequestProperty("Referer", "https://search.bilibili.com/");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            if (cookie != null && !cookie.isEmpty()) {
                conn.setRequestProperty("Cookie", cookie);
            }
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String body = BiliApi.readAll(in);
            if (code >= 400) throw new Exception("B 站 HTTP " + code);
            return body;
        }

        private static String fetchCookie() {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(
                        "https://api.bilibili.com/x/frontend/finger/spi").openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
                conn.setRequestProperty("Accept", "application/json");
                JSONObject o = new JSONObject(BiliApi.readAll(conn.getInputStream()));
                JSONObject data = o.optJSONObject("data");
                if (data != null) {
                    return "buvid3=" + data.optString("b_3") + "; buvid4=" + data.optString("b_4");
                }
            } catch (Exception ignored) { }
            return "";
        }

        private static String strip(String s) {
            return s == null ? "" : s.replaceAll("<[^>]+>", "")
                    .replace("&quot;", "\"").replace("&amp;", "&").trim();
        }

        private static String iso(long epochSec) {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            return f.format(new Date(epochSec * 1000));
        }

        private static String norm(String s) {
            return s == null ? "" : s.toLowerCase(Locale.ROOT)
                    .replaceAll("[\\s，。、；：！？（）【】「」《》·~\\-]", "");
        }

        private static boolean containsTerm(String text) {
            String hay = norm(text);
            if (hay.contains("永远的7日之都") || hay.contains("永远的七日之都")) return true;
            return hay.contains("七都") || hay.contains("永七");
        }

        private static boolean looksAi(String text) {
            String n = norm(text);
            return n.contains("ai绘画") || n.contains("ai生成") || n.contains("ai视频")
                    || n.contains("ai翻唱") || n.contains("aigc") || n.contains("人工智能")
                    || n.matches(".*(^|[^a-z])ai([^a-z]|$).*");
        }

        private static String classify(String title, String tags, String typename) {
            String all = norm(title + " " + tags);
            String t = norm(title);
            for (String k : FAN_STRONG) if (all.contains(norm(k))) return "fanwork";
            boolean gameZone = typename != null
                    && (typename.contains("游戏") || typename.contains("电竞"));
            if (gameZone) return "game";
            for (String k : FAN_WEAK) if (t.contains(norm(k))) return "fanwork";
            for (String k : GAME) if (all.contains(norm(k))) return "game";
            for (String k : FAN_WEAK) if (all.contains(norm(k))) return "fanwork";
            return "other";
        }
    }

    static class BiliApi {
        static Result fetch(String base, String category, boolean blockAi, int cursor) throws Exception {
            String url = base + "/agg/feed?source=bilibili&limit=40&category=" + category
                    + "&blockAi=" + (blockAi ? "1" : "0");
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "F7Agg/0.1.0");
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String body = readAll(in);
            if (code >= 400) throw new Exception("HTTP " + code + " " + body);
            JSONObject o = new JSONObject(body);
            Result r = new Result();
            r.total = o.optInt("total");
            JSONObject dropped = o.optJSONObject("dropped");
            if (dropped != null) r.aiDropped = dropped.optInt("ai");
            JSONArray items = o.optJSONArray("items");
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    r.items.add(Video.fromJson(items.getJSONObject(i)));
                }
            }
            return r;
        }

        static String fetchCid(String bvid) throws Exception {
            JSONObject o = getJson("https://api.bilibili.com/x/web-interface/view?bvid=" + bvid);
            if (o.optInt("code") != 0) throw new Exception("view " + o.optInt("code"));
            return String.valueOf(o.getJSONObject("data").optLong("cid"));
        }

        static String fetchStream(String bvid, String cid) throws Exception {
            JSONObject o = getJson("https://api.bilibili.com/x/player/playurl?bvid=" + bvid
                    + "&cid=" + cid + "&qn=64&fnval=0");
            if (o.optInt("code") != 0) throw new Exception("playurl " + o.optInt("code"));
            JSONArray durl = o.getJSONObject("data").optJSONArray("durl");
            if (durl == null || durl.length() == 0) throw new Exception("no stream");
            return durl.getJSONObject(0).optString("url");
        }

        private static JSONObject getJson(String url) throws Exception {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            conn.setRequestProperty("Accept", "application/json");
            String cookie = android.webkit.CookieManager.getInstance().getCookie("https://www.bilibili.com");
            if (cookie != null && !cookie.isEmpty()) {
                conn.setRequestProperty("Cookie", cookie);
            }
            return new JSONObject(readAll(conn.getInputStream()));
        }

                static String readAll(InputStream in) throws Exception {
            if (in == null) return "";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            in.close();
            return out.toString("UTF-8");
        }
    }

    static class Prefs {
        static List<Video> loadFavorites(Context context) {
            SharedPreferences sp = context.getSharedPreferences("agg", Context.MODE_PRIVATE);
            List<Video> list = new ArrayList<>();
            try {
                JSONArray arr = new JSONArray(sp.getString("favorites", "[]"));
                for (int i = 0; i < arr.length(); i++) list.add(Video.fromJson(arr.getJSONObject(i)));
            } catch (Exception ignored) { }
            return list;
        }

        static boolean isFavorite(Context context, String id) {
            for (Video v : loadFavorites(context)) if (v.id.equals(id)) return true;
            return false;
        }

        static void toggleFavorite(Context context, Video video) {
            SharedPreferences sp = context.getSharedPreferences("agg", Context.MODE_PRIVATE);
            List<Video> list = loadFavorites(context);
            boolean removed = false;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).id.equals(video.id)) {
                    list.remove(i);
                    removed = true;
                    break;
                }
            }
            if (!removed) list.add(0, video);
            JSONArray arr = new JSONArray();
            for (Video v : list) arr.put(v.toJson());
            sp.edit().putString("favorites", arr.toString()).apply();
        }
    }

    static class ImageLoader {
        private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
        private static final ExecutorService POOL = Executors.newFixedThreadPool(4);

        static void load(String url, ImageView view) {
            if (url == null || url.isEmpty()) {
                view.setImageDrawable(null);
                return;
            }
            view.setTag(url);
            Bitmap cached = CACHE.get(url);
            if (cached != null) {
                view.setImageBitmap(cached);
                return;
            }
            view.setImageDrawable(null);
            POOL.execute(() -> {
                Bitmap bmp = download(url);
                if (bmp == null) return;
                CACHE.put(url, bmp);
                view.post(() -> {
                    if (url.equals(view.getTag())) view.setImageBitmap(bmp);
                });
            });
        }

        private static Bitmap download(String url) {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(12000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0");
                conn.setRequestProperty("Referer", "https://www.bilibili.com/");
                InputStream in = conn.getInputStream();
                Bitmap bmp = BitmapFactory.decodeStream(in);
                in.close();
                return bmp;
            } catch (Exception e) {
                return null;
            }
        }
    }

    class BiliAdapter extends BaseAdapter {
        private final Context context;
        private final List<Video> data;
        private final boolean allowOpen;

        BiliAdapter(Context context, List<Video> data, boolean allowOpen) {
            this.context = context;
            this.data = data;
            this.allowOpen = allowOpen;
        }

        @Override
        public int getCount() { return data.size(); }

        @Override
        public Object getItem(int position) { return data.get(position); }

        @Override
        public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = getLayoutInflater().inflate(R.layout.item_bili, parent, false);
            }
            Video v = data.get(position);
            TextView title = view.findViewById(R.id.title);
            TextView meta = view.findViewById(R.id.meta);
            TextView categoryView = view.findViewById(R.id.category);
            TextView playView = view.findViewById(R.id.play);
            TextView durationView = view.findViewById(R.id.duration);
            TextView star = view.findViewById(R.id.star);
            ImageView cover = view.findViewById(R.id.cover);

            title.setText(v.title);
            StringBuilder sb = new StringBuilder();
            if (v.author != null && !v.author.isEmpty()) sb.append(v.author);
            String date = formatDate(v.publishedAt);
            if (!date.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(date);
            }
            meta.setText(sb.toString());

            if (v.duration != null && !v.duration.isEmpty()) {
                durationView.setText(v.duration);
                durationView.setVisibility(View.VISIBLE);
            } else {
                durationView.setVisibility(View.GONE);
            }

            categoryView.setText(categoryLabel(v.category));
            if ("fanwork".equals(v.category)) {
                categoryView.setTextColor(context.getColor(R.color.accent));
            } else if ("game".equals(v.category)) {
                categoryView.setTextColor(0xFF3D8B6E);
            } else {
                categoryView.setTextColor(context.getColor(R.color.muted));
            }
            playView.setText(formatPlay(v.play));
            ImageLoader.load(v.cover, cover);

            boolean fav = Prefs.isFavorite(context, v.id);
            star.setText(fav ? "★" : "☆");
            star.setOnClickListener(x -> {
                Prefs.toggleFavorite(context, v);
                notifyDataSetChanged();
                Toast.makeText(context, fav ? "已取消收藏" : "已收藏", Toast.LENGTH_SHORT).show();
            });
            return view;
        }

        private String formatPlay(int play) {
            if (play <= 0) return "";
            if (play >= 10000) return (play / 10000) + "万播放";
            return play + " 播放";
        }

        private String categoryLabel(String c) {
            if ("game".equals(c)) return "游戏视频";
            if ("fanwork".equals(c)) return "同人视频";
            return "视频";
        }

        private String formatDate(String iso) {
            if (iso == null || iso.length() < 10) return "";
            return iso.substring(0, 10).replace('-', '.');
        }
    }
}

package com.f7goods.agg;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import dagger.hilt.android.AndroidEntryPoint;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.util.Log;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.BaseAdapter;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.widget.ScrollView;
import android.widget.Switch;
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
import java.lang.ref.WeakReference;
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
    /** 全局搜索跳页签：目标 tab（0 周边 / 1 Wiki）与要加载的搜索 URL */
    static final String EXTRA_OPEN_TAB = "open_tab";
    static final String EXTRA_OPEN_URL = "open_url";
    private static final String DEFAULT_BFF = "http://10.0.2.2:3001";
    private static final int REQ_FILE = 1001;

    private FrameLayout content;
    private ActivityResultLauncher<Intent> settingsLauncher;
    private ActivityResultLauncher<String> exportFavoritesLauncher;
    private ActivityResultLauncher<String[]> importFavoritesLauncher;
    private FrameLayout overlay;
    private final TextView[] tabs = new TextView[5];
    private int tab = 0;

    private WebView webF7;
    private WebView webWiki;
    private WebView detailWeb;
    private ExoPlayer player;
    private PlayerView playerView;

    /** 贴吧原生 tab 的宿主 View：与周边 / Wiki 一样只建一次、之后复用（见 createTiebaView） */
    private View tiebaView;
    /** 最近一个存活的 MainActivity：全局搜索页跳原生贴吧搜索时用它切 tab、透传关键词 */
    private static WeakReference<MainActivity> INSTANCE = new WeakReference<>(null);
    /** 待交付给内嵌贴吧搜索的关键词；composition 是异步起来的，跨帧重试期间先留在这里 */
    private String pendingTiebaSearch;
    private int tiebaSearchAttempt;
    /** 约 2s 的交付窗口：首次切到贴吧 tab 时要等 ComposeView 建好并挂上窗口 */
    private static final int TIEBA_SEARCH_MAX_ATTEMPTS = 40;
    private static final long TIEBA_SEARCH_RETRY_MS = 50L;
    private WebView tiebaWeb;
    private ListView tiebaList;
    private final List<Video> tiebaThreads = new ArrayList<>();
    private int tiebaPage = 0;

    private LinearLayout biliView;
    private LinearLayout chipRow;
    private RecyclerView biliList;
    private TextView biliStatus;
    private TextView biliLoginBtn;
    /** masthead 常驻的「屏蔽 N」入口 */
    private TextView biliBlockBtn;
    private boolean lastLoggedIn = false;
    /** 「我的」页上次渲染时的登录态，用于从登录页/退出登录返回后刷新 */
    private boolean lastMineLoggedIn = false;
    private BiliRvAdapter adapter;
    /** 已加载的完整列表：屏蔽规则只过滤视图，不删这里的数据 */
    private final List<Video> videos = new ArrayList<>();
    /** 当前实际展示的列表（videos 按规则过滤后的视图） */
    private final List<Video> visibleVideos = new ArrayList<>();
    /** 当前被规则过滤掉的条目及原因，供「查看已屏蔽」使用 */
    private final List<BlockRules.Decision> blockedDecisions = new ArrayList<>();
    private final java.util.Set<String> videoIds = new java.util.HashSet<>();
    private int biliPage = 1;
    private int loadSeq = 0;
    private int emptyRounds = 0;
    private boolean newestFirst = true;
    private boolean biliHasMore = false;

    // ===== 「加载更多」单一状态机（item 23；2.12.1 item 36 弱化 412 熔断）=====
    private enum LoadState {IDLE, LOADING, RETRYABLE, BACKOFF, END, ERROR}

    private static final String LOAD_TAG = "F7Load";
    /** 单轮总时长硬上限：到点中断在飞请求，落回 Retryable */
    private static final int LOAD_HARD_TIMEOUT_MS = 22000;
    /** 用户连点合并窗口 */
    private static final long LOAD_CLICK_DEBOUNCE_MS = 300L;
    /**
     * 412 只对「加载更多」做 3–10s 短退避（带随机抖动）；「刷新」永远可用。
     * 不再有 60–120s 全局冷却，也不再有「10 分钟内再次 412 翻倍」。
     */
    private static final long BACKOFF_MIN_MS = 3000L;
    private static final long BACKOFF_MAX_MS = 10000L;
    /** 一次 412 退避结束后最多自动探测 1 次；仍 412 就转手动重试，避免放大请求量 */
    private static final int MAX_AUTO_PROBES = 1;

    private LoadState loadState = LoadState.IDLE;
    private final Handler loadHandler = new Handler(Looper.getMainLooper());
    private Runnable loadTimeoutTask;
    private Runnable backoffTask;
    private int autoProbeCount = 0;
    private final java.util.Random backoffRandom = new java.util.Random();
    private long lastLoadStartAt = 0L;
    private long lastLoadClickAt = 0L;
    private LoadToken loadToken;
    private boolean lastLoadWasMore = false;
    private String lastLoadErrorUrl = "";
    private LinearLayout biliErrorBox;
    private View biliErrorView;
    /** 412 的一行提示：可关闭 / 可重试 / 详情折叠（不再用大错误框和常驻倒计时） */
    private LinearLayout bili412Box;
    private TextView bili412Text;
    private TextView bili412Detail;
    private TextView bili412DetailToggle;
    private Runnable bili412Retry;
    private boolean bili412DetailShown = false;
    private String lastLoadMoreText = "";
    private boolean pendingBiliRefresh = false;
    private boolean autoPaused = false;
    private long lastLoadAt = 0L;
    private TextView loadMoreView;
    private String category = "all";
    private SharedPreferences sp;
    private BlockRules blockRules;
    private String statusMode = "";
    private String statusWarning = null;
    private View snackbar;
    private Dialog blockSheet;
    private LinearLayout blockSheetBox;
    private Dialog blockedListDialog;
    private LinearLayout blockedListBox;
    private EditText sheetKwAny;
    private EditText sheetKwTitle;
    private String draftKwAny = null;
    private String draftKwTitle = null;
    private ValueCallback<Uri[]> fileCallback;
    private View overlayPage;
    private long backAt = 0L;
    /** 关于页版本号连点计数：满 DEV_TAPS 次解锁开发者选项 */
    private static final int DEV_TAPS = 7;
    private int versionTapCount = 0;
    private long versionTapAt = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        INSTANCE = new WeakReference<>(this);
        setContentView(R.layout.activity_main);
        sp = getSharedPreferences("agg", MODE_PRIVATE);
        blockRules = new BlockRules(sp);
        // 老配置（blockWords / blockTitleWords / blockAi）会在这里迁移到新键，读不到老值用默认值兜底
        blockRules.ensureMigrated();

        content = findViewById(R.id.content);
        settingsLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> showTab(4));
        exportFavoritesLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                uri -> {
                    if (uri == null) return;
                    FavoritesIO.ExportResult result = FavoritesIO.exportTo(this, uri);
                    if (result.error == null) {
                        Toast.makeText(this, "已导出 " + result.count + " 条收藏",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "导出失败：" + result.error,
                                Toast.LENGTH_LONG).show();
                    }
                });
        importFavoritesLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri == null) return;
                    FavoritesIO.importFrom(this, uri, (imported, skipped, error) -> {
                        if (error != null) {
                            new AlertDialog.Builder(this)
                                    .setTitle("导入失败")
                                    .setMessage(error)
                                    .setPositiveButton("好", null)
                                    .show();
                            return;
                        }
                        String message = "导入 " + imported + " 条，跳过 " + skipped
                                + " 条（重复/无效）";
                        if (imported == 0 && skipped == 0) {
                            message += "\n文件里没有收藏条目。";
                        }
                        new AlertDialog.Builder(this)
                                .setTitle("导入收藏")
                                .setMessage(message)
                                .setPositiveButton("好", null)
                                .show();
                        if (imported > 0 && overlay.getVisibility() == View.VISIBLE) {
                            openFavorites();
                        }
                    });
                });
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
        if (!handleOpenIntent(getIntent())) {
            showTab(getPrefs().getInt("last_tab", 0));
        }
        // 冷启动静默检查更新：24 小时内最多一次，失败不打扰（手动入口在「我的 → 关于」）
        UpdateChecker.maybeCheckOnStartup(this);
        // 首次启动（含覆盖升级后第一次）自动显示一次新手引导；完成/跳过后不再自动出现
        if (savedInstanceState == null && !OnboardingActivity.hasSeen(this)) {
            Intent onboarding = new Intent(this, OnboardingActivity.class);
            onboarding.putExtra(OnboardingActivity.EXTRA_FIRST_RUN, true);
            startActivity(onboarding);
        }
    }

    @Override
    protected void onDestroy() {
        cancelLoad("destroy");
        loadHandler.removeCallbacksAndMessages(null);
        if (content != null) content.removeCallbacks(tiebaSearchTick);
        pendingTiebaSearch = null;
        if (INSTANCE.get() == this) INSTANCE.clear();
        if (detailWeb != null) {
            HumanError.clearWebError(detailWeb);
            detailWeb.destroy();
            detailWeb = null;
        }
        super.onDestroy();
    }

    private void showTab(int index) {
        // 切走视频页时取消在飞请求 / 退避探测，避免迟到结果和后台重试继续占网络
        if (index != 2) {
            if (loadState == LoadState.LOADING) {
                cancelLoad("switch_tab");
            } else if (loadState == LoadState.BACKOFF) {
                stopBackoff();
            }
        }
        // 切离贴吧时放弃还没交付的带词搜索，避免回到贴吧时突然弹搜索页
        if (index != 3 && pendingTiebaSearch != null) {
            pendingTiebaSearch = null;
            content.removeCallbacks(tiebaSearchTick);
        }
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
            if (videos.isEmpty() || pendingBiliRefresh) {
                pendingBiliRefresh = false;
                loadBili(false);
            }
            maybeShowLongPressTip();
        } else if (index == 3) {
            if (tiebaView == null) tiebaView = createTiebaView();
            target = tiebaView;
        } else {
            target = buildMineView();
        }
        content.addView(target, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applyTabChrome();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOpenIntent(intent);
    }

    /**
     * 处理全局搜索「周边 / Wiki」跳页签：open_tab=0 周边 / 1 Wiki，open_url 为搜索页。
     * 先确保对应 WebView 已创建再 showTab；返回 true 表示本次 Intent 已被消费。
     */
    private boolean handleOpenIntent(Intent intent) {
        if (intent == null) return false;
        int target = intent.getIntExtra(EXTRA_OPEN_TAB, -1);
        if (target != 0 && target != 1) return false;
        String extraUrl = intent.getStringExtra(EXTRA_OPEN_URL);
        // 按目标页签做域名白名单：周边只认 f7goods.com、Wiki 只认 huijiwiki.com。
        // 不匹配 / 解析失败 / 非 http(s) / 为空时作废本次 URL 并回退到对应首页，
        // 避免外部显式 Intent 把 App 内 WebView 带到任意站点（钓鱼 / 诱导点击）。
        String url = isAllowedUrlForTab(extraUrl, target)
                ? extraUrl.trim()
                : (target == 0 ? HOME_F7 : HOME_WIKI);
        boolean created = false;
        WebView web;
        if (target == 0) {
            if (webF7 == null) {
                webF7 = buildWebView(url);
                created = true;
            }
            web = webF7;
        } else {
            if (webWiki == null) {
                webWiki = buildWebView(url);
                created = true;
            }
            web = webWiki;
        }
        // 新建时 buildWebView 已加载 url；已有 WebView 才需要再 loadUrl
        if (!created && web != null) web.loadUrl(url);
        showTab(target);
        return true;
    }

    private static boolean isWebUrl(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://");
    }

    /**
     * 目标页签的 URL 白名单：只接受目标站点的 http(s) 地址。
     * tab 0（周边）限定 f7goods.com 及其子域；tab 1（Wiki）限定 huijiwiki.com 及其子域。
     * host 统一小写、去掉端口后比较（{@code Uri#getHost()} 一般已排除端口，这里兜底）；
     * 其它页签、空值、无法解析的 URL 一律返回 false。
     */
    static boolean isAllowedUrlForTab(String url, int tab) {
        if (!isWebUrl(url)) return false;
        String host;
        try {
            host = Uri.parse(url.trim()).getHost();
        } catch (Exception e) {
            return false;
        }
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        int colon = host.indexOf(':');
        if (colon >= 0) host = host.substring(0, colon);
        if (host.isEmpty()) return false;
        if (tab == 0) {
            return host.equals("f7goods.com") || host.endsWith(".f7goods.com");
        }
        if (tab == 1) {
            return host.equals("huijiwiki.com") || host.endsWith(".huijiwiki.com");
        }
        return false;
    }

    /** 底栏纸色、选中朱印与文字色：代码取色，切换深浅色后立即生效。 */
    private void applyTabChrome() {
        LinearLayout tabbar = findViewById(R.id.tabbar);
        if (tabbar != null) tabbar.setBackground(Washi.tabbarBackground(this));
        for (int i = 0; i < tabs.length; i++) {
            boolean selected = i == tab;
            tabs[i].setTextColor(selected ? getColor(R.color.accent) : getColor(R.color.muted));
            tabs[i].setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tabs[i].setBackground(selected ? Washi.tabUnderline(this) : null);
        }
    }

    /**
     * 贴吧 tab 的原生宿主（item 54 第一阶段）。
     *
     * <p>周边 / Wiki 的 WebView 用字段缓存，切走再切回来页面还在；贴吧以前每次
     * {@code showTab(3)} 都新建一个 ComposeView，{@code content.removeAllViews()} 之后
     * composition 被销毁，于是切走再回来永远停在贴吧首页。这里改成和周边 / Wiki 一样
     * 只建一次、之后复用。detach 不再销毁 composition 由 FluxTie 在
     * {@code createEmbeddedForumView()} 里显式指定的
     * {@code ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed} 保证。</p>
     */
    private View createTiebaView() {
        return com.huanchengfly.tieba.post.EmbeddedForumHostKt.createEmbeddedForumView(this);
    }

    // ================= 全局搜索 → 贴吧原生搜索（item 54 第二阶段） =================

    /**
     * 全局搜索页点「贴吧」结果行：带关键词切到主界面贴吧 tab，交给内嵌 FluxTie 的原生搜索。
     *
     * <p>只有主界面还活着才走原生入口；返回 false 表示调用方应该退回网页版搜索
     * （{@link WebSearchActivity}），不做白屏兜底。</p>
     */
    static boolean openTiebaSearchFrom(Activity from, String keyword) {
        MainActivity main = INSTANCE.get();
        if (main == null || main.isFinishing() || main.isDestroyed()) return false;
        if (!main.startTiebaSearch(keyword)) return false;
        // 原生入口已经接住，关掉全局搜索页，用户直接落在主界面的贴吧 tab 上
        if (from != null && from != main && !from.isFinishing()) from.finish();
        return true;
    }

    private boolean startTiebaSearch(String keyword) {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return false;
        pendingTiebaSearch = kw;
        tiebaSearchAttempt = 0;
        if (tab != 3) showTab(3);
        content.removeCallbacks(tiebaSearchTick);
        content.postDelayed(tiebaSearchTick, TIEBA_SEARCH_RETRY_MS);
        return true;
    }

    /**
     * 内嵌贴吧的 composition 是异步起来的（首次切到贴吧 tab 要等 ComposeView 建好并挂上窗口），
     * 所以按 50ms 间隔重试：拿到 NavHostController 就把关键词导航过去；超时则退回网页版搜索。
     */
    private final Runnable tiebaSearchTick = new Runnable() {
        @Override
        public void run() {
            final String kw = pendingTiebaSearch;
            if (kw == null) return;
            if (tab != 3) {
                pendingTiebaSearch = null;
                return;
            }
            if (openEmbeddedSearchSafe(kw)) {
                pendingTiebaSearch = null;
                return;
            }
            if (++tiebaSearchAttempt >= TIEBA_SEARCH_MAX_ATTEMPTS) {
                pendingTiebaSearch = null;
                openTiebaWebSearch(kw);
                return;
            }
            content.postDelayed(this, TIEBA_SEARCH_RETRY_MS);
        }
    };

    private boolean openEmbeddedSearchSafe(String keyword) {
        try {
            return com.huanchengfly.tieba.post.EmbeddedForumHostKt.openEmbeddedSearch(keyword);
        } catch (Throwable t) {
            // FluxTie 侧已经自己兜底成 false，这里再包一层，避免宿主崩溃
            Log.e("F7TiebaSearch", "openEmbeddedSearch failed", t);
            return false;
        }
    }

    /** 原生入口不可用时的兜底：仍是全局搜索页用过的那个网页版贴吧搜索。 */
    private void openTiebaWebSearch(String keyword) {
        String url = "https://tieba.baidu.com/f/search/res?ie=utf-8&qw=" + Uri.encode(keyword);
        WebSearchActivity.start(this, "贴吧", keyword, url);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Washi.applySystemBars(this);
        // manifest 里声明了自处理 uiMode：等框架完成资源切换后再重建原生页，
        // 否则 drawable 可能仍取到上一套配置的颜色。WebView 不重建、不注入。
        content.post(() -> {
            Washi.applySystemBars(this);
            View tabbar = findViewById(R.id.tabbar);
            if (tabbar != null) tabbar.setBackground(Washi.tabbarBackground(this));
            if (webF7 != null) webF7.setBackgroundColor(getColor(R.color.paper));
            if (webWiki != null) webWiki.setBackgroundColor(getColor(R.color.paper));
            biliView = null;
            chipRow = null;
            biliList = null;
            biliStatus = null;
            biliBlockBtn = null;
            bili412Box = null;
            bili412Text = null;
            bili412Detail = null;
            bili412DetailToggle = null;
            biliErrorBox = null;
            biliErrorView = null;
            loadMoreView = null;
            if (snackbar != null) hideUndoSnackbar();
            if (blockSheet != null && blockSheet.isShowing()) blockSheet.dismiss();
            if (blockedListDialog != null && blockedListDialog.isShowing()) {
                blockedListDialog.dismiss();
            }
            showTab(tab);
        });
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
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                HumanError.clearWebError(view);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request == null || !request.isForMainFrame()) return;
                HumanError.loadWebError(view, error == null ? null
                        : String.valueOf(error.getDescription()));
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse response) {
                if (request == null || !request.isForMainFrame() || response == null) return;
                if (response.getStatusCode() >= 400) {
                    HumanError.httpWebError(view, response.getStatusCode());
                }
            }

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
        header.setGravity(Gravity.BOTTOM);
        header.setPadding(dp(16), dp(9), dp(16), 0);

        TextView title = new TextView(this);
        title.setText("视频");
        title.setTextSize(22f);
        Washi.serif(title, true);
        title.setLetterSpacing(0.03f);
        title.setTextColor(getColor(R.color.ink));
        title.setPadding(0, 0, 0, dp(3));
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右上只留「屏蔽 N」与「刷新」；B 站登录入口统一收进「我的 → B 站账号」
        biliBlockBtn = new TextView(this);
        biliBlockBtn.setTextSize(12f);
        biliBlockBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        biliBlockBtn.setOnClickListener(v -> showBlockSettings());
        header.addView(biliBlockBtn);
        updateBlockCountLabel();

        TextView refreshBtn = new TextView(this);
        refreshBtn.setText("刷新");
        refreshBtn.setTextSize(12f);
        refreshBtn.setTextColor(getColor(R.color.muted));
        refreshBtn.setPadding(dp(6), dp(6), dp(2), dp(6));
        refreshBtn.setOnClickListener(v -> loadBili(false));
        header.addView(refreshBtn);

        root.addView(header);

        // 纸面搜索栏：34dp，点开全局搜索页
        LinearLayout search = new LinearLayout(this);
        search.setOrientation(LinearLayout.HORIZONTAL);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setBackgroundResource(R.drawable.search_bg);
        search.setPadding(dp(10), 0, dp(10), 0);
        ImageView searchIcon = new ImageView(this);
        searchIcon.setImageResource(R.drawable.ic_search);
        searchIcon.setAlpha(0.6f);
        search.addView(searchIcon, new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView searchHint = new TextView(this);
        searchHint.setText("搜七都、UP 主、标签");
        searchHint.setTextSize(12f);
        searchHint.setTextColor(getColor(R.color.muted));
        searchHint.setPadding(dp(7), 0, 0, 0);
        searchHint.setSingleLine(true);
        searchHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        search.addView(searchHint, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        search.setOnClickListener(v -> startActivity(new Intent(this, SearchActivity.class)));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        searchLp.setMargins(dp(16), dp(9), dp(16), 0);
        root.addView(search, searchLp);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(16), dp(10), dp(16), 0);
        hs.addView(chipRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(hs);

        biliStatus = new TextView(this);
        biliStatus.setTextColor(getColor(R.color.muted));
        biliStatus.setTextSize(11f);
        biliStatus.setPadding(dp(16), dp(8), dp(16), dp(7));
        biliStatus.setText("加载中…");
        root.addView(biliStatus);

        // 412 一行提示：可关闭 / 重试 / 详情折叠；不使用大错误框，也不锁其它入口
        bili412Box = new LinearLayout(this);
        bili412Box.setOrientation(LinearLayout.VERTICAL);
        bili412Box.setPadding(dp(12), 0, dp(12), dp(8));
        bili412Box.setVisibility(View.GONE);

        LinearLayout noticeRow = new LinearLayout(this);
        noticeRow.setOrientation(LinearLayout.HORIZONTAL);
        noticeRow.setGravity(Gravity.CENTER_VERTICAL);
        noticeRow.setBackgroundResource(R.drawable.chip_outline_bg);
        noticeRow.setPadding(dp(12), dp(8), dp(6), dp(8));

        bili412Text = new TextView(this);
        bili412Text.setTextSize(12f);
        bili412Text.setTextColor(getColor(R.color.ink));
        noticeRow.addView(bili412Text, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView retry412 = new TextView(this);
        retry412.setText("重试");
        retry412.setTextSize(12f);
        retry412.setTextColor(getColor(R.color.accent));
        retry412.setPadding(dp(10), dp(6), dp(10), dp(6));
        retry412.setOnClickListener(v -> {
            Runnable r = bili412Retry;
            if (r != null) r.run();
        });
        noticeRow.addView(retry412);

        bili412DetailToggle = new TextView(this);
        bili412DetailToggle.setText("详情");
        bili412DetailToggle.setTextSize(12f);
        bili412DetailToggle.setTextColor(getColor(R.color.muted));
        bili412DetailToggle.setPadding(dp(10), dp(6), dp(10), dp(6));
        bili412DetailToggle.setOnClickListener(v -> toggleBili412Detail());
        noticeRow.addView(bili412DetailToggle);

        TextView close412 = new TextView(this);
        close412.setText("×");
        close412.setTextSize(14f);
        close412.setTextColor(getColor(R.color.muted));
        close412.setPadding(dp(8), dp(4), dp(8), dp(4));
        close412.setOnClickListener(v -> hideBili412Notice());
        noticeRow.addView(close412);

        bili412Box.addView(noticeRow);

        bili412Detail = new TextView(this);
        bili412Detail.setTextSize(10f);
        bili412Detail.setTextColor(getColor(R.color.muted));
        bili412Detail.setPadding(dp(4), dp(4), dp(4), 0);
        bili412Detail.setVisibility(View.GONE);
        bili412Box.addView(bili412Detail);
        root.addView(bili412Box);

        // 统一错误视图：一句话 + 原因 + 重试 + 可折叠诊断信息
        biliErrorBox = new LinearLayout(this);
        biliErrorBox.setOrientation(LinearLayout.VERTICAL);
        biliErrorBox.setPadding(dp(12), 0, dp(12), dp(8));
        biliErrorBox.setVisibility(View.GONE);
        root.addView(biliErrorBox);

        biliList = new RecyclerView(this);
        biliList.setPadding(dp(16), 0, dp(16), dp(12));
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

            @Override
            public void onBlockTag(String tag) {
                confirmBlockTag(tag);
            }

            @Override
            public void onBlockAuthor(Video v) {
                confirmBlockAuthor(v);
            }

            @Override
            public void onMore(Video v, int position) {
                showCardMenu(v, position);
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
                if (isBiliLoading() || !biliHasMore) return;
                if (loadState == LoadState.BACKOFF || loadState == LoadState.END) return;
                if (emptyRounds >= 5) return;
                if (System.currentTimeMillis() - lastLoadAt < 1200L) return;
                int last = layoutManager.findLastVisibleItemPosition();
                if (last >= adapter.getItemCount() - 8) {
                    loadBili(true);
                }
            }
        });
        root.addView(biliList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 列表底部的「加载更多」兜底：滑到最底后仍可点，到底时明确写「没有更多了」
        loadMoreView = new TextView(this);
        loadMoreView.setTextSize(12f);
        loadMoreView.setGravity(Gravity.CENTER);
        loadMoreView.setPadding(0, dp(12), 0, dp(12));
        loadMoreView.setTextColor(getColor(R.color.accent));
        loadMoreView.setText("加载更多");
        loadMoreView.setOnClickListener(v -> onLoadMoreClicked());
        root.addView(loadMoreView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 深色切换重建视图时，把已加载的数据重新挂回新 adapter，避免列表空白
        if (!videos.isEmpty()) applyBlockFilter();
        rebuildChips();
        return root;
    }

    private void updateLoadMoreView() {
        if (loadMoreView == null) return;
        String text;
        int color;
        if (loadState == LoadState.LOADING) {
            text = "加载中…";
            color = getColor(R.color.muted);
        } else if (loadState == LoadState.BACKOFF) {
            text = backoffText();
            color = getColor(R.color.muted);
        } else if (loadState == LoadState.END && videos.isEmpty()) {
            text = "没有更多了";
            color = getColor(R.color.muted);
        } else if (videos.isEmpty()) {
            text = "点「刷新」或「重试」继续";
            color = getColor(R.color.accent);
        } else if (loadState == LoadState.END || !biliHasMore) {
            text = "没有更多了";
            color = getColor(R.color.muted);
        } else {
            text = "加载更多";
            color = getColor(R.color.accent);
        }
        loadMoreView.setText(text);
        loadMoreView.setTextColor(color);
        if (!text.equals(lastLoadMoreText)) {
            lastLoadMoreText = text;
            logLoad(loadSeq, lastLoadWasMore, 0L, "ui:" + text);
        }
    }

    private boolean isBiliLoading() {
        return loadState == LoadState.LOADING;
    }

    /** 412 退避中的固定文案：不做秒级倒计时（避免“常驻倒计时”）。 */
    private String backoffText() {
        return "B 站风控 412，稍后自动重试";
    }

    /** 底部「加载更多」点击：同步占位 + 300ms 连点合并 + 退避期不发请求。 */
    private void onLoadMoreClicked() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastLoadClickAt < LOAD_CLICK_DEBOUNCE_MS) {
            lastLoadClickAt = now;
            return;
        }
        lastLoadClickAt = now;
        if (isBiliLoading()) return;
        if (loadState == LoadState.BACKOFF) {
            // 退避中不连点；退避结束会自动探测一次，也可点 412 提示里的「重试」
            updateLoadMoreView();
            return;
        }
        if (videos.isEmpty()) {
            // 列表为空时「加载更多」没有意义，退化为重新拉首屏
            emptyRounds = 0;
            loadBili(false);
            return;
        }
        if (!biliHasMore || loadState == LoadState.END) return;
        emptyRounds = 0;
        loadBili(true);
    }

    private void rebuildChips() {
        if (chipRow == null) return;
        chipRow.removeAllViews();
        addChip("全部", category.equals("all"), () -> { category = "all"; rebuildChips(); loadBili(false); });
        addChip("游戏视频", category.equals("game"), () -> { category = "game"; rebuildChips(); loadBili(false); });
        addChip("同人视频", category.equals("fanwork"), () -> { category = "fanwork"; rebuildChips(); loadBili(false); });
        addChip("其他", category.equals("other"), () -> { category = "other"; rebuildChips(); loadBili(false); });
        // AI / 默认屏蔽统一只在屏蔽弹层里改，这里不再重复一个开关
    }

    private void addChip(String label, boolean active, Runnable onClick) {
        TextView chip = new TextView(this);
        chip.setText(label);
        chip.setTextSize(11.5f);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(9), 0, dp(9), 0);
        chip.setBackgroundResource(active ? R.drawable.chip_on_bg : R.drawable.chip_outline_bg);
        chip.setTextColor(active ? getColor(R.color.accent) : getColor(R.color.muted));
        if (active) chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        lp.rightMargin = dp(6);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> onClick.run());
        chipRow.addView(chip);
    }

    /** masthead 的「屏蔽 N」：前缀次墨、数字墨色，点击打开屏蔽弹层。 */
    private void updateBlockCountLabel() {
        if (biliBlockBtn == null) return;
        SpannableString text = new SpannableString("屏蔽 " + blockedDecisions.size());
        text.setSpan(new ForegroundColorSpan(getColor(R.color.muted)),
                0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(getColor(R.color.ink)),
                3, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new TypefaceSpan("sans-serif-medium"),
                3, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        biliBlockBtn.setText(text);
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
        // 从 B 站登录页/退出登录返回后，刷新「我的」里的账号状态
        if (tab == 4 && overlay.getVisibility() != View.VISIBLE && now != lastMineLoggedIn) {
            showTab(4);
        }
    }

    private void loadBili(boolean more) {
        // 视频页还没建出来（例如在「我的」里改了 BFF 地址/屏蔽词）：标记待刷新，
        // 切到「视频」页时再加载，避免空指针也不丢设置
        if (biliStatus == null) {
            pendingBiliRefresh = true;
            return;
        }
        // 「刷新」永远可用（含切分类 / 登录态变化）：先撤掉上一轮 412 退避，避免退避把刷新也拦住。
        // 只有「加载更多」在 412 短退避内不发请求；退避结束会自动探测一次。
        final boolean doMore = more && !videos.isEmpty();
        if (!doMore) {
            if (loadState == LoadState.LOADING) cancelLoad("refresh");
            stopBackoff();
            hideBili412Notice();
        } else {
            if (loadState == LoadState.BACKOFF) {
                updateLoadMoreView();
                updateBiliStatus(null);
                return;
            }
            if (loadState == LoadState.LOADING) return;
            if (loadState == LoadState.END || !biliHasMore) return;
            if (emptyRounds >= 5) return;
        }
        final int seq = ++loadSeq;
        final LoadToken token = new LoadToken(seq);
        loadToken = token;
        loadState = LoadState.LOADING;
        lastLoadWasMore = doMore;
        lastLoadStartAt = SystemClock.elapsedRealtime();
        hideBiliError();
        hideBili412Notice();
        String loginCookie = BiliAuth.isLoggedIn(this) ? BiliAuth.cookie(this) : null;
        DirectBili.setLoginCookie(loginCookie);
        BiliSearch.setLoginCookie(loginCookie);
        final String base = sp.getString("bff", "").trim();
        final List<Video> backup = new ArrayList<>(videos);
        final int page;
        if (doMore) {
            page = biliPage + 1;
        } else {
            page = 1;
            biliPage = 1;
            emptyRounds = 0;
            autoPaused = false;
            videos.clear();
            videoIds.clear();
            visibleVideos.clear();
            blockedDecisions.clear();
            if (adapter != null) adapter.submit(new ArrayList<>());
            biliStatus.setText("加载中…");
        }
        lastLoadErrorUrl = (base.isEmpty() || "direct".equalsIgnoreCase(base))
                ? "https://api.bilibili.com" : base;
        updateLoadMoreView();
        scheduleLoadTimeout(seq, token);
        logLoad(seq, doMore, 0L, "start");
        new Thread(() -> {
            final long startedAt = SystemClock.elapsedRealtime();
            String mode;
            try {
                Result r;
                if (base.isEmpty() || "direct".equalsIgnoreCase(base)) {
                    // 直连优先。分页游标由 DirectBili 自己按「时间窗口 + 页码」维护。
                    // 2.12.1：wbi 兜底只给「首屏」，且 5 分钟内最多 1 次；后续页失败只给
                    // warning、保留原游标继续重试（恢复 2.11 语义，避免 direct 抖动被放大成 wbi 请求）。
                    try {
                        // AI 内容不再在抓取阶段丢弃：保留完整列表，交给客户端规则统一过滤
                        r = DirectBili.fetch(category, false, page, newestFirst, token);
                        mode = "B 站抓取";
                        if (r.items.isEmpty() && r.error != null) {
                            token.check();
                            Result fb = tryWbiFallbackOnFirstPage(category, page, token);
                            if (fb != null) {
                                r = fb;
                                mode = "抓取失败，已用 wbi";
                            } else {
                                r = warningResult(r.error, r.hasMore);
                            }
                        }
                    } catch (LoadCancelledException | Bili412Exception e) {
                        throw e;
                    } catch (Exception directError) {
                        token.check();
                        Result fb = tryWbiFallbackOnFirstPage(category, page, token);
                        if (fb != null) {
                            r = fb;
                            mode = "抓取失败，已用 wbi";
                        } else {
                            r = warningResult(directError, true);
                            mode = "B 站抓取";
                        }
                    }
                } else {
                    try {
                        // 让 BFF 原样返回，AI 过滤同样放在客户端，保证「查看已屏蔽」能看到原因
                        r = BiliApi.fetch(base, category, false, (page - 1) * 40, token);
                        mode = "BFF " + base;
                    } catch (LoadCancelledException | Bili412Exception e) {
                        throw e;
                    } catch (Exception bffError) {
                        token.check();
                        try {
                            r = DirectBili.fetch(category, false, page, newestFirst, token);
                            mode = "BFF 不可用，已直连 B 站";
                            if (r.items.isEmpty() && r.error != null) {
                                token.check();
                                Result fb = tryWbiFallbackOnFirstPage(category, page, token);
                                if (fb != null) {
                                    r = fb;
                                    mode = "BFF 与抓取均失败，已用搜索接口";
                                } else {
                                    r = warningResult(r.error, r.hasMore);
                                }
                            }
                        } catch (LoadCancelledException | Bili412Exception e) {
                            throw e;
                        } catch (Exception directError) {
                            token.check();
                            Result fb = tryWbiFallbackOnFirstPage(category, page, token);
                            if (fb != null) {
                                r = fb;
                                mode = "BFF 与抓取均失败，已用搜索接口";
                            } else {
                                r = warningResult(directError, true);
                                mode = "BFF 不可用，已直连 B 站";
                            }
                        }
                    }
                }
                token.check();
                final Result result = r;
                if (result.items.isEmpty() && result.error != null) {
                    throw result.error;
                }
                final String modeText = mode;
                runOnUiThread(() -> applyLoadSuccess(seq, doMore, page, result, modeText,
                        SystemClock.elapsedRealtime() - startedAt));
            } catch (Bili412Exception e) {
                runOnUiThread(() -> onLoad412(seq, doMore, SystemClock.elapsedRealtime() - startedAt));
            } catch (LoadCancelledException ignored) {
                // 超时 / 切 tab / 刷新 / 412 已经写好对应状态，这里不落 UI，避免迟到结果回写
            } catch (Exception e) {
                final Exception error = e;
                runOnUiThread(() -> applyLoadError(seq, doMore, error, backup,
                        SystemClock.elapsedRealtime() - startedAt));
            }
        }, "bili-load").start();
    }

    /**
     * 首屏（page == 1）direct 失败时才允许一次 wbi 签名接口兜底；5 分钟内最多 1 次
     * （限流在 BiliSearch 内），page > 1 一律返回 null，交给 warning 路径。
     * nav / cookie 没成功时也不抛给上层，保持 2.11 的「只给 warning」语义。
     */
    private Result tryWbiFallbackOnFirstPage(String category, int page, LoadToken token)
            throws LoadCancelledException, Bili412Exception {
        if (page != 1) return null;
        if (!BiliSearch.tryAcquireWbiFallback()) return null;
        try {
            Result r = BiliSearch.fetch(category, false, page, token);
            token.check();
            return r;
        } catch (LoadCancelledException | Bili412Exception e) {
            throw e;
        } catch (Exception wbiError) {
            return null;
        }
    }

    /** 非 412 失败只给 warning（不清空已显示内容），保留游标，交给 5 次上限的自动重试。 */
    private static Result warningResult(Exception e, boolean hasMore) {
        Result r = new Result();
        r.warning = describeError(e);
        r.hasMore = hasMore;
        return r;
    }

    private void applyLoadSuccess(int seq, boolean more, int page, Result result,
                                  String modeText, long elapsed) {
        if (seq != loadSeq || isFinishing() || isDestroyed()) return;
        cancelLoadTimeout();
        loadToken = null;
        hideBili412Notice();
        autoProbeCount = 0;
        int added = 0;
        for (Video v : result.items) {
            if (videoIds.add(v.id)) {
                videos.add(v);
                added++;
            }
        }
        videos.sort((a, b) -> String.valueOf(b.publishedAt)
                .compareTo(String.valueOf(a.publishedAt)));
        if (!videos.isEmpty()) VideoCache.save(MainActivity.this, videos);
        biliPage = page;
        biliHasMore = result.hasMore;
        lastLoadAt = System.currentTimeMillis();
        statusMode = modeText;
        statusWarning = result.warning;
        if (more && added == 0 && result.hasMore) {
            emptyRounds++;
        } else if (added > 0) {
            emptyRounds = 0;
        }
        if (!result.hasMore) {
            loadState = LoadState.END;
        } else if (emptyRounds >= 5) {
            loadState = LoadState.RETRYABLE;
        } else {
            loadState = LoadState.IDLE;
        }
        if (videos.isEmpty() && !result.hasMore) loadState = LoadState.ERROR;
        String extra = null;
        if (added == 0 && result.hasMore && emptyRounds >= 5) {
            extra = "多次没有新内容，点「加载更多」重试";
        }
        applyBlockFilter();
        if (videos.isEmpty() && biliStatus != null) {
            String text = withWarning(
                    (statusMode.isEmpty() ? "" : statusMode + " · ")
                            + "没有拿到内容，点「刷新」或检查网络", statusWarning);
            if (extra != null) text = text + " · " + extra;
            biliStatus.setText(text);
        } else if (extra != null) {
            updateBiliStatus(extra);
        }
        logLoad(seq, more, elapsed, added > 0 ? "success" : "empty");
        if (more && added == 0 && result.hasMore && emptyRounds < 5 && biliList != null) {
            // 本页全是重复/被接口过滤的内容：自动再翻几页（有上限，不会死循环）
            biliList.postDelayed(() -> {
                if (seq == loadSeq && loadState == LoadState.IDLE) {
                    loadBili(true);
                }
            }, 500L);
        }
    }

    private void applyLoadError(int seq, boolean more, Exception e, List<Video> backup,
                                long elapsed) {
        if (seq != loadSeq || isFinishing() || isDestroyed()) return;
        cancelLoadTimeout();
        loadToken = null;
        loadState = LoadState.RETRYABLE;
        autoProbeCount = 0;
        HumanError error = HumanError.from(e, lastLoadErrorUrl);
        if (videos.isEmpty()) {
            List<Video> cached = VideoCache.load(MainActivity.this);
            if (!cached.isEmpty()) {
                videos.addAll(cached);
                for (Video v : cached) videoIds.add(v.id);
                statusMode = "离线缓存";
                statusWarning = null;
                applyBlockFilter();
                showBiliError(error, more);
                logLoad(seq, more, elapsed, "network");
                return;
            }
        }
        if (videos.isEmpty() && !backup.isEmpty()) {
            videos.addAll(backup);
            applyBlockFilter();
        }
        showBiliError(error, more);
        if (videos.isEmpty()) {
            biliStatus.setText("加载失败：" + error.title);
        } else {
            updateBiliStatus("加载失败：" + error.title);
        }
        updateLoadMoreView();
        logLoad(seq, more, elapsed, "network");
    }

    /**
     * 412 处理（2.12.1）：
     * - 刷新：不进冷却，立即恢复可操作，只给一行提示 + 「重试」；
     * - 加载更多：3–10s 短退避（随机抖动），结束自动探测 1 次；仍 412 转手动重试；
     * - 不修改 biliHasMore / biliPage，保留游标，成功后按正常逻辑推进。
     */
    private void onLoad412(int seq, boolean more, long elapsed) {
        if (seq != loadSeq || isFinishing() || isDestroyed()) return;
        cancelLoadTimeout();
        loadToken = null;
        hideBiliError();
        final boolean moreRound = more;
        if (!moreRound) {
            // 刷新永远可用：不锁入口，只提示并可立即重试
            loadState = LoadState.RETRYABLE;
            autoProbeCount = 0;
            updateLoadMoreView();
            updateBiliStatus(null);
            showBili412Notice("B 站风控 412，点「重试」或「刷新」继续", () -> loadBili(false));
            logLoad(seq, false, elapsed, "412_refresh");
            return;
        }
        long backoff = BACKOFF_MIN_MS
                + (long) (backoffRandom.nextDouble() * (BACKOFF_MAX_MS - BACKOFF_MIN_MS));
        loadState = LoadState.BACKOFF;
        updateLoadMoreView();
        updateBiliStatus(null);
        if (autoProbeCount < MAX_AUTO_PROBES) {
            autoProbeCount++;
            showBili412Notice(backoffText(), () -> {
                stopBackoff();
                emptyRounds = 0;
                loadBili(true);
            });
            scheduleBackoffProbe(seq, backoff);
        } else {
            // 自动探测过仍 412：不再自动打接口，等用户点「重试」，避免放大请求量
            autoProbeCount = 0;
            loadState = LoadState.RETRYABLE;
            updateLoadMoreView();
            updateBiliStatus(null);
            showBili412Notice("B 站风控 412，仍在限制中，点「重试」继续", () -> {
                stopBackoff();
                emptyRounds = 0;
                loadBili(true);
            });
        }
        logLoad(seq, true, elapsed, "412_more_backoff=" + backoff + "ms");
    }

    /** 单飞取消：切 tab / 刷新 / 新轮次 / 退出时中断在飞请求，迟到结果按 epoch 丢弃。 */
    private void cancelLoad(String reason) {
        if (loadState != LoadState.LOADING) return;
        LoadToken token = loadToken;
        loadToken = null;
        if (token != null) token.abort();
        final int epoch = loadSeq;
        loadSeq++;
        cancelLoadTimeout();
        stopBackoff();
        loadState = LoadState.RETRYABLE;
        updateLoadMoreView();
        updateBiliStatus(null);
        logLoad(epoch, lastLoadWasMore, 0L, "cancelled:" + reason);
    }

    private void scheduleLoadTimeout(int seq, LoadToken token) {
        cancelLoadTimeout();
        loadTimeoutTask = () -> {
            loadTimeoutTask = null;
            if (seq != loadSeq || loadState != LoadState.LOADING) return;
            token.abort();
            loadToken = null;
            loadSeq++;
            loadState = LoadState.RETRYABLE;
            HumanError error = HumanError.from(
                    new java.net.SocketTimeoutException("load timeout"), lastLoadErrorUrl);
            updateLoadMoreView();
            updateBiliStatus("加载超时，请重试");
            showBiliError(error, lastLoadWasMore);
            logLoad(seq, lastLoadWasMore, LOAD_HARD_TIMEOUT_MS, "timeout");
        };
        loadHandler.postDelayed(loadTimeoutTask, LOAD_HARD_TIMEOUT_MS);
    }

    private void cancelLoadTimeout() {
        if (loadTimeoutTask != null) {
            loadHandler.removeCallbacks(loadTimeoutTask);
            loadTimeoutTask = null;
        }
    }

    /** 412 短退避结束后自动探测一次；只探测 MAX_AUTO_PROBES 次，避免放大请求量。 */
    private void scheduleBackoffProbe(final int epoch, long delayMs) {
        if (backoffTask != null) loadHandler.removeCallbacks(backoffTask);
        backoffTask = () -> {
            backoffTask = null;
            if (epoch != loadSeq || loadState != LoadState.BACKOFF) return;
            loadState = LoadState.RETRYABLE;
            hideBili412Notice();
            logLoad(epoch, true, 0L, "412_backoff_probe");
            loadBili(true);
        };
        loadHandler.postDelayed(backoffTask, delayMs);
    }

    private void stopBackoff() {
        if (backoffTask != null) {
            loadHandler.removeCallbacks(backoffTask);
            backoffTask = null;
        }
        if (loadState == LoadState.BACKOFF) loadState = LoadState.RETRYABLE;
    }

    /** 412 一行提示：消息 + 重试 + 详情折叠 + 关闭；不用大错误框，也不禁用其它入口。 */
    private void showBili412Notice(String message, Runnable retry) {
        if (bili412Box == null) return;
        bili412Text.setText(message);
        bili412Retry = retry;
        if (bili412Detail != null) {
            bili412Detail.setText(HumanError.risk412(
                    HumanError.hostOf(lastLoadErrorUrl)).diagnostics(this));
            bili412Detail.setVisibility(View.GONE);
        }
        bili412DetailShown = false;
        if (bili412DetailToggle != null) bili412DetailToggle.setText("详情");
        bili412Box.setVisibility(View.VISIBLE);
    }

    private void hideBili412Notice() {
        if (bili412Box == null) return;
        bili412Box.setVisibility(View.GONE);
        bili412Retry = null;
        bili412DetailShown = false;
        if (bili412Detail != null) bili412Detail.setVisibility(View.GONE);
        if (bili412DetailToggle != null) bili412DetailToggle.setText("详情");
    }

    private void toggleBili412Detail() {
        if (bili412Detail == null) return;
        bili412DetailShown = !bili412DetailShown;
        bili412Detail.setVisibility(bili412DetailShown ? View.VISIBLE : View.GONE);
        if (bili412DetailToggle != null) {
            bili412DetailToggle.setText(bili412DetailShown ? "收起" : "详情");
        }
    }

    private void showBiliError(HumanError error, boolean more) {
        showBiliError(error, more ? () -> {
            stopBackoff();
            emptyRounds = 0;
            loadBili(true);
        } : () -> loadBili(false));
    }

    private void showBiliError(HumanError error, Runnable retry) {
        if (biliErrorBox == null) return;
        biliErrorBox.removeAllViews();
        biliErrorView = error.buildView(this, retry);
        biliErrorBox.addView(biliErrorView);
        biliErrorBox.setVisibility(View.VISIBLE);
    }

    private void hideBiliError() {
        if (biliErrorBox == null) return;
        biliErrorBox.removeAllViews();
        biliErrorBox.setVisibility(View.GONE);
        biliErrorView = null;
    }

    private void logLoad(int epoch, boolean more, long elapsedMs, String reason) {
        try {
            ApplicationInfo info = getApplicationInfo();
            if ((info.flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) return;
        } catch (Exception ignored) {
            return;
        }
        Log.d(LOAD_TAG, "epoch=" + epoch + " round=" + (more ? "more" : "refresh")
                + " elapsed=" + elapsedMs + "ms reason=" + reason);
    }

    /**
     * 用当前规则重新过滤「已加载的完整列表」。增删规则、撤销、恢复白名单都只走这里，
     * 不重新请求；同时产出过滤结果和被过滤原因，列表与「查看已屏蔽」共用一份判定。
     */
    private void applyBlockFilter() {
        if (biliStatus == null) return;
        blockedDecisions.clear();
        visibleVideos.clear();
        for (Video v : videos) {
            BlockRules.Decision d = blockRules.evaluate(v);
            if (d.blocked()) {
                blockedDecisions.add(d);
            } else {
                visibleVideos.add(v);
            }
        }
        if (adapter != null) adapter.submit(visibleVideos);
        updateBiliStatus(null);
        updateLoadMoreView();
    }

    /** 状态栏固定展示「已加载 N · 屏蔽 M」，其余提示作为附加信息。 */
    private void updateBiliStatus(String extra) {
        if (biliStatus == null) return;
        updateBlockCountLabel();
        if (videos.isEmpty()) {
            if (loadState == LoadState.BACKOFF) {
                biliStatus.setText(backoffText());
            } else if (loadState == LoadState.LOADING) {
                biliStatus.setText("加载中…");
            } else if (loadState == LoadState.END) {
                biliStatus.setText("没有更多了");
            } else if (loadState == LoadState.IDLE || loadState == LoadState.RETRYABLE) {
                biliStatus.setText("点「刷新」或「重试」继续");
            }
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (statusMode != null && !statusMode.isEmpty()) sb.append(statusMode).append(" · ");
        sb.append("已加载 ").append(videos.size()).append(" 条");
        sb.append(" · 屏蔽 ").append(blockedDecisions.size());
        if (loadState == LoadState.LOADING) {
            sb.append(" · 继续加载…");
        } else if (loadState == LoadState.BACKOFF) {
            sb.append(" · ").append(backoffText());
        } else if (loadState == LoadState.END || !biliHasMore) {
            sb.append(" · 没有更多了");
        }
        if (extra != null && !extra.isEmpty()) sb.append(" · ").append(extra);
        biliStatus.setText(withWarning(sb.toString(), statusWarning));
    }

    private void maybeShowLongPressTip() {
        if (blockRules == null || blockRules.isTipShown()) return;
        blockRules.markTipShown();
        Toast.makeText(this, "长按标签或作者可屏蔽，底部可撤销", Toast.LENGTH_LONG).show();
    }

    private static String describeError(Exception e) {
        return HumanError.from(e, null).title;
    }

    private static String withWarning(String text, String warning) {
        if (warning == null || warning.trim().isEmpty()) return text;
        return text + " · " + warning;
    }

    // ================= Mine =================

    private ScrollView buildMineView() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(getColor(R.color.paper));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), 0, dp(16), dp(24));
        sv.addView(root);

        // masthead：页名 + 右上「七」印（全页唯一的装饰）
        LinearLayout mast = new LinearLayout(this);
        mast.setOrientation(LinearLayout.HORIZONTAL);
        mast.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("我的");
        title.setTextSize(22f);
        Washi.serif(title, true);
        title.setLetterSpacing(0.03f);
        title.setTextColor(getColor(R.color.ink));
        mast.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView seal = new TextView(this);
        seal.setText("七");
        seal.setTextSize(17f);
        Washi.serif(seal, true);
        seal.setTextColor(getColor(R.color.card));
        seal.setGravity(Gravity.CENTER);
        seal.setBackgroundResource(R.drawable.seal_square);
        mast.addView(seal, new LinearLayout.LayoutParams(dp(34), dp(34)));
        root.addView(mast, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        boolean loggedIn = BiliAuth.isLoggedIn(this);
        lastMineLoggedIn = loggedIn;
        String accountStatus;
        if (loggedIn) {
            String name = BiliAuth.userName(this);
            accountStatus = name == null || name.trim().isEmpty()
                    ? "已登录" : name.trim();
        } else {
            accountStatus = "未登录";
        }

        // —— 内容 ——
        addMineSection(root, "内容");
        int favCount = Prefs.loadFavorites(this).size();
        addMineRow(root, "收藏夹", favCount > 0 ? favCount + " 条" : null,
                () -> openFavorites());
        int historyCount = WatchHistory.load(this).size();
        addMineRow(root, "观看历史", historyCount > 0 ? historyCount + " 条" : null,
                () -> startActivity(new Intent(this, WatchHistoryActivity.class)));
        addMineRow(root, "B 站账号", accountStatus, () -> {
            if (BiliAuth.isLoggedIn(this)) {
                String name = BiliAuth.userName(this);
                new AlertDialog.Builder(this)
                        .setTitle("B 站账号")
                        .setMessage(name == null || name.isEmpty() ? "已登录" : "已登录：" + name)
                        .setPositiveButton("退出登录", (d, w) -> {
                            BiliAuth.logout(this);
                            lastLoggedIn = false;
                            updateBiliLoginBtn();
                            Toast.makeText(this, "已退出 B 站账号", Toast.LENGTH_SHORT).show();
                            showTab(4);
                        })
                        .setNegativeButton("关闭", null)
                        .show();
            } else {
                startActivity(new Intent(this, BiliLoginActivity.class));
            }
        });
        endMineGroup(root);

        // —— 屏蔽 ——
        addMineSection(root, "屏蔽");
        int blockedCount = blockedDecisions.size();
        addMineRow(root, "屏蔽管理", blockedCount > 0 ? blockedCount + " 条" : null,
                () -> showBlockSettings());
        endMineGroup(root);

        // —— 通用 ——
        addMineSection(root, "通用");
        addMineRow(root, "贴吧设置", null, () -> {
            showTab(4);
            Intent intent = new Intent();
            intent.setClassName(this, "com.huanchengfly.tieba.post.SettingsActivity");
            startActivity(intent);
        });
        addMineRow(root, "播放设置", PlaybackPrefs.defaultQualityLabel(this),
                () -> startActivity(new Intent(this, PlaybackSettingsActivity.class)));
        addMineRow(root, "清除缓存与 Cookie", null, () -> {
            if (webF7 != null) webF7.clearCache(true);
            if (webWiki != null) webWiki.clearCache(true);
            CookieManager.getInstance().removeAllCookies(null);
            Toast.makeText(this, "已清除", Toast.LENGTH_SHORT).show();
        });
        addMineRow(root, "检查更新", null, () -> UpdateChecker.check(this, true));
        // BFF 地址不再是普通设置项：解锁开发者选项后才出现（连点「关于」里的版本号 7 次）
        if (sp.getBoolean("devUnlocked", false)) {
            addMineRow(root, "开发者选项", null, () -> showDevOptions());
        }
        endMineGroup(root);

        // —— 关于 ——
        addMineSection(root, "关于");
        addMineRow(root, "隐私说明", null, () -> AboutPage.showPrivacy(this));
        addMineRow(root, "开源许可", null, () -> AboutPage.showLicenses(this));
        addMineRow(root, "版本", getAppVersionName(), () -> showAbout());
        endMineGroup(root);
        return sv;
    }

    private void addMineSection(LinearLayout parent, String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        View tick = new View(this);
        tick.setBackgroundColor(getColor(R.color.accent));
        LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(dp(2), dp(10));
        tickLp.rightMargin = dp(7);
        row.addView(tick, tickLp);
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextSize(12.5f);
        Washi.serif(label, true);
        label.setLetterSpacing(0.05f);
        label.setTextColor(getColor(R.color.ink));
        row.addView(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(20));
        lp.topMargin = dp(14);
        parent.addView(row, lp);
    }

    /** 组内最后一行不画装订线，靠留白分组。 */
    private void endMineGroup(LinearLayout parent) {
        if (parent.getChildCount() == 0) return;
        parent.getChildAt(parent.getChildCount() - 1).setBackground(null);
    }

    private String getAppVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "unknown";
        }
    }

    // ================= About / developer options =================

    /**
     * 关于页：版本、构建时间、数据来源、隐私说明、开源许可、检查更新。
     * 版本号连点 7 次解锁「开发者选项」（与 Android 系统「关于手机」的解锁方式一致），
     * 聚合服务地址（BFF）只出现在开发者选项里，普通用户看不到。
     */
    private void showAbout() {
        AboutPage.show(this, this::onVersionTap);
    }

    private void onVersionTap() {
        long now = System.currentTimeMillis();
        if (now - versionTapAt > 2000L) {
            versionTapCount = 0;
        }
        versionTapAt = now;
        versionTapCount++;
        int left = DEV_TAPS - versionTapCount;
        if (versionTapCount >= DEV_TAPS) {
            versionTapCount = 0;
            if (!sp.getBoolean("devUnlocked", false)) {
                sp.edit().putBoolean("devUnlocked", true).apply();
                Toast.makeText(this, "开发者选项已开启，可在「我的」中进入", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "开发者选项已开启", Toast.LENGTH_SHORT).show();
            }
            showTab(4);
        } else if (versionTapCount >= DEV_TAPS - 3) {
            Toast.makeText(this, "再连点 " + left + " 次开启开发者选项", Toast.LENGTH_SHORT).show();
        }
    }

    private void showDevOptions() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(4), dp(16), dp(4));

        String current = sp.getString("bff", "").trim();
        TextView summary = new TextView(this);
        summary.setText("聚合服务（BFF）：" + (current.isEmpty() ? "未设置，直连 B 站" : current));
        summary.setTextSize(12f);
        summary.setTextColor(getColor(R.color.muted));
        summary.setPadding(dp(2), dp(2), dp(2), dp(6));
        box.addView(summary);

        final AlertDialog[] holder = new AlertDialog[1];
        addMineRow(box, "BFF 地址", () -> {
            if (holder[0] != null) holder[0].dismiss();
            editBff();
        });
        addMineRow(box, "关闭开发者选项", () -> {
            sp.edit().putBoolean("devUnlocked", false).apply();
            if (holder[0] != null) holder[0].dismiss();
            showTab(4);
            Toast.makeText(this, "开发者选项已关闭", Toast.LENGTH_SHORT).show();
        });

        holder[0] = new AlertDialog.Builder(this)
                .setTitle("开发者选项")
                .setView(box)
                .setNegativeButton("关闭", null)
                .create();
        holder[0].show();
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences("f7agg_ui", MODE_PRIVATE);
    }

    void showCrashLog() {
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

    // ================= 屏蔽设置（底部弹层） =================

    private void showBlockSettings() {
        if (blockSheet != null && blockSheet.isShowing()) return;
        blockSheet = new Dialog(this);
        blockSheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        blockSheet.setCanceledOnTouchOutside(true);
        blockSheetBox = new LinearLayout(this);
        blockSheetBox.setOrientation(LinearLayout.VERTICAL);
        blockSheetBox.setBackgroundResource(R.drawable.sheet_bg);
        blockSheetBox.setPadding(dp(18), dp(10), dp(18), dp(14));
        buildBlockSettingsContent(blockSheetBox);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(blockSheetBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        blockSheet.setContentView(scroll);
        Window win = blockSheet.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.gravity = Gravity.BOTTOM;
            lp.dimAmount = 0.36f;
            win.setAttributes(lp);
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            win.setWindowAnimations(R.style.SheetAnimation);
        }
        blockSheet.setOnShowListener(d -> resizeBlockSheet());
        blockSheet.setOnDismissListener(d -> {
            blockSheet = null;
            blockSheetBox = null;
            sheetKwAny = null;
            sheetKwTitle = null;
            draftKwAny = null;
            draftKwTitle = null;
        });
        blockSheet.show();
        resizeBlockSheet();
    }

    private void resizeBlockSheet() {
        if (blockSheet == null || blockSheetBox == null) return;
        Window win = blockSheet.getWindow();
        if (win == null) return;
        int width = getResources().getDisplayMetrics().widthPixels;
        int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.85f);
        blockSheetBox.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        win.setLayout(width, Math.min(blockSheetBox.getMeasuredHeight(), maxHeight));
    }

    private void rebuildBlockSheet() {
        if (blockSheetBox == null) return;
        if (sheetKwAny != null) draftKwAny = sheetKwAny.getText().toString();
        if (sheetKwTitle != null) draftKwTitle = sheetKwTitle.getText().toString();
        blockSheetBox.removeAllViews();
        buildBlockSettingsContent(blockSheetBox);
        resizeBlockSheet();
    }

    private void buildBlockSettingsContent(LinearLayout box) {
        // 顶部拖动指示条
        View handle = new View(this);
        handle.setBackgroundColor(getColor(R.color.line));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(36), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.topMargin = dp(2);
        handleLp.bottomMargin = dp(8);
        box.addView(handle, handleLp);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("屏蔽设置");
        title.setTextSize(17f);
        Washi.serif(title, true);
        title.setLetterSpacing(0.04f);
        title.setTextColor(getColor(R.color.ink));
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView done = actionText("完成", getColor(R.color.accent), () -> {
            if (blockSheet != null) blockSheet.dismiss();
        });
        titleRow.addView(done);
        box.addView(titleRow);

        // 规则作用范围写在标题下，先说清只作用于已加载内容
        TextView summary = hintText("已加载 " + videos.size()
                + " · 屏蔽 " + blockedDecisions.size());
        summary.setPadding(0, dp(1), 0, dp(9));
        box.addView(summary);
        box.addView(divider());

        // —— AI ——
        sheetSectionHeader(box, "AI", null, null, null);
        box.addView(switchRow("屏蔽 AI 内容", "标题或标签命中 AI 关键词时隐藏",
                blockRules.isBlockAi(), (button, checked) -> {
                    blockRules.setBlockAi(checked);
                    applyBlockFilter();
                    rebuildChips();
                    if (blockedListDialog != null && blockedListDialog.isShowing()) {
                        rebuildBlockedList();
                    }
                }));

        // —— 默认屏蔽 ——
        sheetSectionHeader(box, "默认屏蔽", null, null, null);
        box.addView(switchRow("屏蔽「单机 / 破解」", null,
                blockRules.isBlockDefaults(), (button, checked) -> {
                    blockRules.setBlockDefaults(checked);
                    applyBlockFilter();
                }));

        // —— 标签 ——
        sheetSectionHeader(box, "标签", blockRules.tags().size() + " 条",
                "添加", this::addTagDialog);
        box.addView(tagChipFlow(new ArrayList<>(blockRules.tags())));

        // —— 作者 ——
        sheetSectionHeader(box, "作者", blockRules.authors().size() + " 条",
                "添加", this::addAuthorDialog);
        if (blockRules.authors().isEmpty()) {
            box.addView(hintText("暂无。长按视频卡上的作者也能屏蔽，按 mid + 名字记录。"));
        } else {
            TagFlowLayout authorFlow = newFlow();
            for (BlockRules.Author author : new ArrayList<>(blockRules.authors())) {
                authorFlow.addView(makeSheetChip(author.display(), () -> {
                    blockRules.removeAuthor(author);
                    applyBlockFilter();
                    rebuildBlockSheet();
                }));
            }
            box.addView(authorFlow);
        }

        // —— 关键词 ——
        sheetSectionHeader(box, "关键词", null, "保存", () -> {
            blockRules.saveKeywords(sheetKwAny == null ? "" : sheetKwAny.getText().toString(),
                    sheetKwTitle == null ? "" : sheetKwTitle.getText().toString());
            draftKwAny = null;
            draftKwTitle = null;
            applyBlockFilter();
            Toast.makeText(this, "关键词已生效", Toast.LENGTH_SHORT).show();
            rebuildBlockSheet();
        });
        box.addView(sheetFieldLabel("标题 + 标签命中"));
        sheetKwAny = sheetKeywordField("例如：AI绘画, 广告, 代购",
                draftKwAny != null ? draftKwAny : blockRules.keywordsAnyText());
        box.addView(sheetKwAny);
        box.addView(sheetFieldLabel("仅标题命中"));
        sheetKwTitle = sheetKeywordField("例如：录播, 低质",
                draftKwTitle != null ? draftKwTitle : blockRules.keywordsTitleText());
        box.addView(sheetKwTitle);

        // —— 查看已屏蔽 / 清空：收成一行，不再各占一块卡片 ——
        box.addView(divider());
        LinearLayout footerRow = new LinearLayout(this);
        footerRow.setOrientation(LinearLayout.HORIZONTAL);
        footerRow.setGravity(Gravity.CENTER_VERTICAL);
        footerRow.setPadding(0, dp(4), 0, 0);
        TextView viewBlocked = new TextView(this);
        viewBlocked.setText("查看已屏蔽（" + blockedDecisions.size() + " 条）  ›");
        viewBlocked.setTextSize(12.5f);
        viewBlocked.setTextColor(getColor(R.color.ink));
        viewBlocked.setOnClickListener(v -> showBlockedItems());
        footerRow.addView(viewBlocked, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        footerRow.addView(actionText("清空", getColor(R.color.muted), this::confirmClearBlocks));
        box.addView(footerRow);

        TextView footer = hintText("规则只过滤已加载的内容，增删立即生效；"
                + "长按标签或作者也能屏蔽，底部可撤销。");
        footer.setPadding(0, dp(8), 0, 0);
        box.addView(footer);
    }

    /** 弹层分区标题：2×9 朱色小签 + 12.5sp 衬线；右侧可带条数与动作。 */
    private void sheetSectionHeader(LinearLayout parent, String title, String count,
                                    String action, Runnable onAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(11), 0, 0);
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
            actionView.setTextColor(getColor(R.color.accent));
            actionView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            actionView.setPadding(dp(10), dp(2), 0, dp(2));
            if (onAction != null) actionView.setOnClickListener(v -> onAction.run());
            row.addView(actionView);
        }
        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View tagChipFlow(List<String> tags) {
        if (tags.isEmpty()) {
            return hintText("暂无。长按视频卡上的标签也能屏蔽。");
        }
        TagFlowLayout flow = newFlow();
        for (String tag : tags) {
            flow.addView(makeSheetChip(tag, () -> {
                blockRules.removeTag(tag);
                applyBlockFilter();
                rebuildBlockSheet();
            }));
        }
        return flow;
    }

    private TagFlowLayout newFlow() {
        TagFlowLayout flow = new TagFlowLayout(this);
        flow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        flow.setPadding(0, dp(6), 0, 0);
        return flow;
    }

    /** 可删 Chip：名字墨色、× 朱色；点一下即移除这条规则。 */
    private TextView makeSheetChip(String text, Runnable onRemove) {
        TextView chip = new TextView(this);
        SpannableString label = new SpannableString(text + "  ×");
        label.setSpan(new ForegroundColorSpan(getColor(R.color.ink)),
                0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new ForegroundColorSpan(getColor(R.color.accent)),
                text.length(), label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        chip.setText(label);
        chip.setTextSize(11.5f);
        chip.setSingleLine(true);
        chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setMaxWidth(dp(160));
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setBackgroundResource(R.drawable.chipx_bg);
        chip.setPadding(dp(9), 0, dp(8), 0);
        chip.setOnClickListener(v -> {
            if (onRemove != null) onRemove.run();
        });
        chip.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(26)));
        return chip;
    }

    private TextView sheetFieldLabel(String text) {
        TextView view = hintText(text);
        view.setPadding(0, dp(7), 0, 0);
        return view;
    }

    private EditText sheetKeywordField(String hint, String value) {
        EditText field = new EditText(this);
        field.setSingleLine(false);
        field.setHint(hint);
        field.setText(value);
        field.setTextSize(12.5f);
        field.setTextColor(getColor(R.color.ink));
        field.setHintTextColor(getColor(R.color.muted));
        field.setBackgroundResource(R.drawable.field_underline);
        field.setPadding(0, dp(7), 0, dp(7));
        return field;
    }

    private View divider() {
        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.line));
        line.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return line;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.row_bottom_line);
        card.setPadding(dp(2), dp(8), dp(2), dp(8));
        return card;
    }

    private View switchRow(String text, String note, boolean checked,
                           CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(13.5f);
        label.setTextColor(getColor(R.color.ink));
        texts.addView(label);
        if (note != null && !note.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(note);
            sub.setTextSize(11f);
            sub.setTextColor(getColor(R.color.muted));
            sub.setPadding(0, dp(1), 0, 0);
            texts.addView(sub);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        Washi.styleSwitch(sw);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        return row;
    }

    private TextView actionText(String text, int color, Runnable onClick) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(12.5f);
        view.setTextColor(color);
        view.setPadding(dp(8), dp(6), dp(2), dp(6));
        view.setOnClickListener(v -> onClick.run());
        return view;
    }

    private TextView hintText(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(11f);
        view.setTextColor(getColor(R.color.muted));
        view.setPadding(0, dp(4), 0, dp(4));
        return view;
    }

    private void addTagDialog() {
        EditText input = new EditText(this);
        input.setHint("输入要屏蔽的标签（精确匹配）");
        input.setSingleLine(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), dp(4));
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("添加屏蔽标签")
                .setView(box)
                .setPositiveButton("添加", (d, w) -> {
                    String tag = input.getText().toString().trim();
                    if (tag.isEmpty()) return;
                    blockRules.addTag(tag);
                    applyBlockFilter();
                    rebuildBlockSheet();
                    if (blockedListDialog != null && blockedListDialog.isShowing()) rebuildBlockedList();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void addAuthorDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), dp(4));
        EditText name = new EditText(this);
        name.setHint("作者名字（必填）");
        name.setSingleLine(true);
        box.addView(name);
        EditText mid = new EditText(this);
        mid.setHint("mid（可选，填了按 mid 精确匹配）");
        mid.setSingleLine(true);
        box.addView(mid);
        new AlertDialog.Builder(this)
                .setTitle("添加屏蔽作者")
                .setView(box)
                .setPositiveButton("添加", (d, w) -> {
                    String n = name.getText().toString().trim();
                    String m = mid.getText().toString().trim();
                    if (n.isEmpty() && m.isEmpty()) return;
                    blockRules.addAuthor(m, n);
                    applyBlockFilter();
                    rebuildBlockSheet();
                    if (blockedListDialog != null && blockedListDialog.isShowing()) rebuildBlockedList();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmClearBlocks() {
        new AlertDialog.Builder(this)
                .setTitle("清空所有屏蔽规则？")
                .setMessage("将清空标签、作者、关键词和临时白名单，并把 AI / 默认屏蔽恢复为开启。")
                .setPositiveButton("清空", (d, w) -> {
                    blockRules.clearAll();
                    applyBlockFilter();
                    rebuildChips();
                    rebuildBlockSheet();
                    if (blockedListDialog != null && blockedListDialog.isShowing()) rebuildBlockedList();
                    Toast.makeText(this, "已清空屏蔽规则", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmBlockTag(String tag) {
        new AlertDialog.Builder(this)
                .setTitle("屏蔽标签")
                .setMessage("屏蔽标签「" + tag + "」？")
                .setPositiveButton("屏蔽", (d, w) -> {
                    blockRules.addTag(tag);
                    applyBlockFilter();
                    if (blockSheet != null && blockSheet.isShowing()) rebuildBlockSheet();
                    showUndoSnackbar("已屏蔽标签「" + tag + "」", () -> {
                        blockRules.removeTag(tag);
                        applyBlockFilter();
                        if (blockSheet != null && blockSheet.isShowing()) rebuildBlockSheet();
                    });
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmBlockAuthor(Video v) {
        final String name = v.author == null ? "" : v.author.trim();
        final String mid = v.mid == null ? "" : v.mid.trim();
        if (name.isEmpty() && mid.isEmpty()) return;
        final String label = name.isEmpty() ? "mid " + mid : name;
        new AlertDialog.Builder(this)
                .setTitle("屏蔽作者")
                .setMessage("屏蔽作者「" + label + "」？")
                .setPositiveButton("屏蔽", (d, w) -> {
                    blockRules.addAuthor(mid, name);
                    applyBlockFilter();
                    if (blockSheet != null && blockSheet.isShowing()) rebuildBlockSheet();
                    showUndoSnackbar("已屏蔽作者「" + label + "」", () -> {
                        blockRules.removeAuthor(new BlockRules.Author(mid, name));
                        applyBlockFilter();
                        if (blockSheet != null && blockSheet.isShowing()) rebuildBlockSheet();
                    });
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ================= 视频卡「⋯」菜单 =================

    /**
     * 卡片右上「⋯」的底部菜单：收藏 / 分享 / 分享作者 / 屏蔽作者 / 屏蔽标签。
     * 复用现有收藏与屏蔽逻辑；动作都在独立 Dialog 里完成，不会落到卡片的点击/长按。
     */
    private void showCardMenu(Video v, int position) {
        if (v == null) return;
        final Dialog sheet = new Dialog(this);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        sheet.setCanceledOnTouchOutside(true);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.sheet_bg);
        box.setPadding(dp(18), dp(10), dp(18), dp(18));

        View handle = new View(this);
        handle.setBackgroundColor(getColor(R.color.line));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(36), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.topMargin = dp(2);
        handleLp.bottomMargin = dp(8);
        box.addView(handle, handleLp);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("视频操作");
        title.setTextSize(17f);
        Washi.serif(title, true);
        title.setTextColor(getColor(R.color.ink));
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(actionText("完成", getColor(R.color.accent), sheet::dismiss));
        box.addView(titleRow);

        final boolean fav = Prefs.isFavorite(this, v.id);
        addMineRow(box, fav ? "取消收藏" : "收藏", () -> {
            sheet.dismiss();
            Prefs.toggleFavorite(this, v);
            boolean now = Prefs.isFavorite(this, v.id);
            Toast.makeText(this, now ? "已收藏" : "已取消收藏", Toast.LENGTH_SHORT).show();
            if (adapter != null && position >= 0 && position < adapter.getItemCount()) {
                adapter.notifyItemChanged(position);
            }
        });

        addMineRow(box, "分享视频", () -> {
            sheet.dismiss();
            ShareUtil.shareVideo(this, v);
        });

        final String author = v.author == null ? "" : v.author.trim();
        final String mid = v.mid == null ? "" : v.mid.trim();
        if (!author.isEmpty() || ShareUtil.isValidMid(mid)) {
            addMineRow(box, "分享作者", () -> {
                sheet.dismiss();
                ShareUtil.shareAuthor(this, mid, author);
            });
        }

        if (ShareUtil.isValidMid(mid)) {
            addMineRow(box, "屏蔽作者", () -> {
                sheet.dismiss();
                confirmBlockAuthor(v);
            });
        }

        final String[] tags = BlockRules.splitTags(v.tags);
        if (tags.length == 1) {
            addMineRow(box, "屏蔽标签「" + tags[0] + "」", () -> {
                sheet.dismiss();
                confirmBlockTag(tags[0]);
            });
        } else if (tags.length > 1) {
            addMineRow(box, "屏蔽标签…", () -> {
                sheet.dismiss();
                new AlertDialog.Builder(this)
                        .setTitle("屏蔽哪个标签")
                        .setItems(tags, (d, which) -> confirmBlockTag(tags[which]))
                        .setNegativeButton("取消", null)
                        .show();
            });
        }

        sheet.setContentView(box);
        Window win = sheet.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.gravity = Gravity.BOTTOM;
            lp.dimAmount = 0.36f;
            win.setAttributes(lp);
            win.setWindowAnimations(R.style.SheetAnimation);
        }
        sheet.show();
        if (win != null) {
            win.setLayout(getResources().getDisplayMetrics().widthPixels,
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    // ================= 底部撤销提示 =================

    private void showUndoSnackbar(String message, Runnable undo) {
        hideUndoSnackbar();
        if (content == null) return;
        final TextView bar = new TextView(this);
        bar.setText(message + "    点此撤销");
        bar.setTextSize(12.5f);
        bar.setTextColor(getColor(R.color.paper));
        bar.setPadding(dp(16), dp(12), dp(16), dp(12));
        bar.setBackgroundResource(R.drawable.snackbar_bg);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.setMargins(dp(12), 0, dp(12), dp(12));
        snackbar = bar;
        content.addView(bar, lp);
        bar.setOnClickListener(v -> {
            if (snackbar != bar) return;
            hideUndoSnackbar();
            undo.run();
            Toast.makeText(this, "已撤销", Toast.LENGTH_SHORT).show();
        });
        bar.postDelayed(() -> {
            if (snackbar == bar) hideUndoSnackbar();
        }, 5000L);
    }

    private void hideUndoSnackbar() {
        if (snackbar == null) return;
        ViewGroup parent = (ViewGroup) snackbar.getParent();
        if (parent != null) parent.removeView(snackbar);
        snackbar = null;
    }

    // ================= 查看已屏蔽 =================

    private void showBlockedItems() {
        if (blockedListDialog != null && blockedListDialog.isShowing()) {
            rebuildBlockedList();
            return;
        }
        blockedListDialog = new Dialog(this);
        blockedListDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        blockedListDialog.setCanceledOnTouchOutside(true);
        blockedListBox = new LinearLayout(this);
        blockedListBox.setOrientation(LinearLayout.VERTICAL);
        blockedListBox.setBackgroundResource(R.drawable.sheet_bg);
        blockedListBox.setPadding(dp(18), dp(10), dp(18), dp(18));
        buildBlockedListContent(blockedListBox);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(blockedListBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        blockedListDialog.setContentView(scroll);
        Window win = blockedListDialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.gravity = Gravity.BOTTOM;
            lp.dimAmount = 0.36f;
            win.setAttributes(lp);
            win.setWindowAnimations(R.style.SheetAnimation);
        }
        blockedListDialog.setOnDismissListener(d -> {
            blockedListDialog = null;
            blockedListBox = null;
        });
        blockedListDialog.show();
        resizeBlockedList();
    }

    private void resizeBlockedList() {
        if (blockedListDialog == null || blockedListBox == null) return;
        Window win = blockedListDialog.getWindow();
        if (win == null) return;
        int width = getResources().getDisplayMetrics().widthPixels;
        int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.85f);
        blockedListBox.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        win.setLayout(width, Math.min(blockedListBox.getMeasuredHeight(), maxHeight));
    }

    private void rebuildBlockedList() {
        if (blockedListBox == null) return;
        blockedListBox.removeAllViews();
        buildBlockedListContent(blockedListBox);
        resizeBlockedList();
    }

    private void buildBlockedListContent(LinearLayout box) {
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("查看已屏蔽");
        title.setTextSize(17f);
        Washi.serif(title, true);
        title.setTextColor(getColor(R.color.ink));
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(actionText("关闭", getColor(R.color.muted), () -> {
            if (blockedListDialog != null) blockedListDialog.dismiss();
        }));
        box.addView(titleRow);

        TextView summary = hintText("当前屏蔽 " + blockedDecisions.size() + " 条 · 临时白名单 "
                + blockRules.whitelistSize() + " 条");
        summary.setPadding(0, dp(2), 0, dp(8));
        box.addView(summary);

        if (blockRules.whitelistSize() > 0) {
            TextView clear = actionText("清除临时白名单（" + blockRules.whitelistSize() + "）",
                    getColor(R.color.accent), () -> {
                        blockRules.clearWhitelist();
                        applyBlockFilter();
                        rebuildBlockedList();
                        rebuildBlockSheet();
                    });
            box.addView(clear);
        }

        if (blockedDecisions.isEmpty()) {
            TextView empty = hintText("当前没有条目被规则过滤。");
            empty.setPadding(0, dp(16), 0, dp(8));
            box.addView(empty);
            return;
        }

        for (BlockRules.Decision d : new ArrayList<>(blockedDecisions)) {
            LinearLayout item = card();
            item.setPadding(dp(2), dp(10), dp(2), dp(10));
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            itemLp.topMargin = dp(8);
            item.setLayoutParams(itemLp);

            TextView itemTitle = new TextView(this);
            itemTitle.setText(d.video == null ? "" : d.video.title);
            itemTitle.setTextSize(12.5f);
            itemTitle.setTextColor(getColor(R.color.ink));
            itemTitle.setMaxLines(2);
            itemTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            item.addView(itemTitle);

            TextView reason = new TextView(this);
            String author = d.video == null || d.video.author == null || d.video.author.isEmpty()
                    ? "" : "作者 " + d.video.author + " · ";
            reason.setText(author + "原因：" + d.reason());
            reason.setTextSize(11f);
            reason.setTextColor(getColor(R.color.accent));
            reason.setPadding(0, dp(4), 0, dp(2));
            item.addView(reason);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.END);
            actions.addView(actionText("恢复这条", getColor(R.color.accent), () -> {
                if (d.video == null) return;
                blockRules.addWhitelist(d.video.id);
                applyBlockFilter();
                rebuildBlockedList();
                rebuildBlockSheet();
                Toast.makeText(this, "已恢复，可在弹层顶部清除临时白名单",
                        Toast.LENGTH_SHORT).show();
            }));
            actions.addView(actionText("取消该规则", getColor(R.color.muted), () -> {
                blockRules.removeRuleFor(d);
                applyBlockFilter();
                rebuildChips();
                rebuildBlockedList();
                rebuildBlockSheet();
            }));
            item.addView(actions);
            box.addView(item);
        }

        TextView footer = hintText("「恢复这条」会加入临时白名单，重启后仍保留；"
                + "「取消该规则」会让同类条目一起恢复。");
        footer.setPadding(0, dp(12), 0, 0);
        box.addView(footer);
    }


    private void addMineRow(LinearLayout parent, String label, Runnable onClick) {
        addMineRow(parent, label, null, onClick);
    }

    /** 42dp 设置行：左标签 13.5sp，右侧 11.5sp 状态 + 「›」，底部 1dp 装订线。 */
    private void addMineRow(LinearLayout parent, String label, String value, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.row_bottom_line);
        row.setMinimumHeight(dp(42));

        TextView name = new TextView(this);
        name.setText(label);
        name.setTextSize(13.5f);
        name.setTextColor(getColor(R.color.ink));
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && !value.trim().isEmpty()) {
            TextView status = new TextView(this);
            status.setText(value);
            status.setTextSize(11.5f);
            status.setTextColor(getColor(R.color.muted));
            status.setSingleLine(true);
            status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            status.setMaxWidth(dp(150));
            status.setPadding(dp(8), 0, 0, 0);
            row.addView(status);
        }

        if (onClick != null) {
            TextView chevron = new TextView(this);
            chevron.setText("›");
            chevron.setTextSize(16f);
            chevron.setTextColor(getColor(R.color.muted));
            chevron.setAlpha(0.42f);
            chevron.setPadding(dp(6), 0, 0, 0);
            row.addView(chevron);
            row.setOnClickListener(v -> onClick.run());
        }

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
    }

    private void editBff() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), dp(4));
        EditText input = new EditText(this);
        input.setText(sp.getString("bff", ""));
        input.setHint("http://192.168.1.10:3001");
        input.setSingleLine(true);
        box.addView(input);
        TextView note = new TextView(this);
        note.setText("留空表示直连 B 站；保存后视频页按新地址重新加载。");
        note.setTextSize(11f);
        note.setTextColor(getColor(R.color.muted));
        box.addView(note);
        new AlertDialog.Builder(this)
                .setTitle("BFF 地址")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    String value = input.getText().toString().trim();
                    // 留空就是直连：不要把空值补成 "http://"
                    if (!value.isEmpty() && !value.startsWith("http")) value = "http://" + value;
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
        bar.addView(t, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView export = new TextView(this);
        export.setText("导出");
        export.setTextSize(13f);
        export.setTextColor(getColor(R.color.accent));
        export.setPadding(dp(10), dp(12), dp(10), dp(12));
        export.setOnClickListener(v ->
                exportFavoritesLauncher.launch(FavoritesIO.suggestedFileName()));
        bar.addView(export);

        TextView importBtn = new TextView(this);
        importBtn.setText("导入");
        importBtn.setTextSize(13f);
        importBtn.setTextColor(getColor(R.color.accent));
        importBtn.setPadding(dp(10), dp(12), dp(14), dp(12));
        importBtn.setOnClickListener(v ->
                importFavoritesLauncher.launch(new String[]{"*/*"}));
        bar.addView(importBtn);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(8));
        list.setPadding(dp(12), dp(58), dp(12), dp(12));
        list.setClipToPadding(false);
        BiliAdapter favAdapter = new BiliAdapter(this, favs, false);
        list.setAdapter(favAdapter);
        list.setOnItemClickListener((p, v, pos, id) -> openDetail(favs.get(pos).url, favs.get(pos).title));
        page.addView(list);
        // 顶栏最后加，保证盖在列表之上，返回/导出/导入可点
        page.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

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
                int defaultQn = PlaybackPrefs.defaultQuality(MainActivity.this);
                String stream = BiliApi.fetchStream(bvid, cid, defaultQn > 0 ? defaultQn : 64);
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
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                HumanError.clearWebError(view);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request == null || !request.isForMainFrame()) return;
                HumanError.loadWebError(view, error == null ? null
                        : String.valueOf(error.getDescription()));
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse response) {
                if (request == null || !request.isForMainFrame() || response == null) return;
                if (response.getStatusCode() >= 400) {
                    HumanError.httpWebError(view, response.getStatusCode());
                }
            }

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
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                HumanError.clearWebError(view);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request == null || !request.isForMainFrame()) return;
                HumanError.loadWebError(view, error == null ? null
                        : String.valueOf(error.getDescription()));
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse response) {
                if (request == null || !request.isForMainFrame() || response == null) return;
                if (response.getStatusCode() >= 400) {
                    HumanError.httpWebError(view, response.getStatusCode());
                }
            }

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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ================= model / api / adapter =================

    static class Video {
        String id, title, cover, author, publishedAt, category, duration, url, tags, typename;
        /** UP 主 mid：作者屏蔽按 mid + 名字存，名字改了也能命中 */
        String mid;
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
                o.put("tags", tags);
                o.put("typename", typename);
                o.put("mid", mid);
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
            v.tags = o.optString("tags");
            v.typename = o.optString("typename");
            v.mid = o.optString("mid");
            v.play = o.optInt("play");
            return v;
        }
    }

    /**
     * 一轮加载的取消令牌：网络层把当前 HttpURLConnection 挂进来，
     * 超时 / 切 tab / 刷新 / 412 时 abort() 直接断开连接，配合 epoch 丢弃迟到结果。
     */
    static final class LoadToken {
        final int epoch;
        volatile boolean aborted;
        volatile HttpURLConnection conn;

        LoadToken(int epoch) {
            this.epoch = epoch;
        }

        void check() throws LoadCancelledException {
            if (aborted) throw new LoadCancelledException();
        }

        void attach(HttpURLConnection connection) throws LoadCancelledException {
            conn = connection;
            if (aborted) {
                disconnect();
                throw new LoadCancelledException();
            }
        }

        void detach(HttpURLConnection connection) {
            if (conn == connection) conn = null;
        }

        void abort() {
            aborted = true;
            disconnect();
        }

        private void disconnect() {
            HttpURLConnection connection = conn;
            conn = null;
            if (connection != null) {
                try {
                    connection.disconnect();
                } catch (Exception ignored) {
                }
            }
        }
    }

    static class Result {
        List<Video> items = new ArrayList<>();
        int total;
        /** 过滤前的原始条数（全局搜索用于判断是否还有下一页，避免标签过滤后少翻页） */
        int rawCount;
        int aiDropped;
        boolean hasMore;
        /** 非空表示这次加载有可重试的失败（网络 / 风控 / 接口错误），不是「到底」 */
        String warning;
        /** 抓取层吞掉的异常：空结果时抛回上层，走统一错误视图与重试 */
        Exception error;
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
            /** 接口这一页返回的原始条数（过滤前），用来判断窗口是否真的没内容了 */
            int rawCount;
            /** 接口给的该窗口结果总量，>=1000 表示被单 query 上限截断 */
            int total;
            /** 这一页里最老一条的发布时间，用作「时间游标」继续往更早翻 */
            long minPub;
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
        /** B 站搜索单页条数（接口默认 20） */
        private static final int PAGE_SIZE = 20;
        /** B 站搜索单个 query 的硬上限：50 页 × 20 条 = 1000 条（实测 numResults=1000/numPages=50） */
        private static final int RESULT_CAP = 1000;
        private static final int MAX_PAGES = 50;
        /** 时间窗口最早追到 2015 年（该作 2017 年上线，更早的窗口基本为空） */
        private static final int FIRST_YEAR = 2015;
        /** 单次「加载更多」最多请求几张接口页，避免一次拉太多触发风控 */
        private static final int MAX_ROUNDS = 8;
        /** 单个窗口被 1000 条上限截断时，用时间游标继续往更早翻的最大次数 */
        private static final int MAX_CURSOR_RESTARTS = 8;

        private static final Object LOCK = new Object();
        /** 待拉取的时间窗口，按「新 → 旧」排列，全部翻了才算到底 */
        private static final List<Window> WINDOWS = new ArrayList<>();
        private static final java.util.Set<String> EMITTED =
                java.util.Collections.synchronizedSet(new java.util.HashSet<>());
        private static volatile int generation = 0;
        private static String loginCookie = null;

        static void setLoginCookie(String cookie) {
            loginCookie = (cookie == null || cookie.trim().isEmpty()) ? null : cookie;
        }

        /** 一个时间窗口（[begin, end]，B 站 pubtime_begin_s/pubtime_end_s）里的翻页状态 */
        static class Window {
            final long begin;
            final long end;
            int page = 1;
            int restarts = 0;

            Window(long begin, long end, int restarts) {
                this.begin = begin;
                this.end = end;
                this.restarts = restarts;
            }
        }

        private static long monthStart(int year, int month) {
            java.util.Calendar c = java.util.Calendar.getInstance(
                    java.util.TimeZone.getTimeZone("Asia/Shanghai"));
            c.clear();
            c.set(year, month - 1, 1, 0, 0, 0);
            return c.getTimeInMillis() / 1000L;
        }

        /**
         * 按月切时间窗口（新 → 旧）。单 query 最多只能翻到 1000 条，按月分窗后每个窗口
         * 都有独立的 page 1..50，才能一直翻到更早的内容；当前月窗口留到明天，避免漏新视频。
         */
        private static void resetWindows() {
            synchronized (LOCK) {
                generation++;
                EMITTED.clear();
                WINDOWS.clear();
                java.util.Calendar now = java.util.Calendar.getInstance(
                        java.util.TimeZone.getTimeZone("Asia/Shanghai"));
                int year = now.get(java.util.Calendar.YEAR);
                int month = now.get(java.util.Calendar.MONTH) + 1;
                long nowSec = System.currentTimeMillis() / 1000L;
                for (int y = year; y >= FIRST_YEAR; y--) {
                    int lastMonth = (y == year) ? month : 12;
                    for (int m = lastMonth; m >= 1; m--) {
                        long begin = monthStart(y, m);
                        long end;
                        if (y == year && m == month) {
                            end = Math.max(nowSec + 86400L, begin + 86400L);
                        } else if (m == 12) {
                            end = monthStart(y + 1, 1);
                        } else {
                            end = monthStart(y, m + 1);
                        }
                        WINDOWS.add(new Window(begin, end, 0));
                    }
                }
            }
        }

        static Result fetch(String category, boolean blockAi, int page, boolean newestFirst,
                            LoadToken token) throws Exception {
            final int safePage = Math.max(1, page);
            if (safePage <= 1) resetWindows();
            final int myGeneration = generation;
            final int limit = safePage <= 1 ? FIRST_PAGE_SIZE : NEXT_PAGE_SIZE;

            List<Video> pool = new ArrayList<>();
            int aiDropped = 0;
            String warning = null;
            Exception failure = null;
            int rounds = 0;
            while (rounds < MAX_ROUNDS && pool.size() < limit && myGeneration == generation) {
                token.check();
                Window w;
                synchronized (LOCK) {
                    if (WINDOWS.isEmpty()) break;
                    w = WINDOWS.get(0);
                }
                TermResult tr;
                try {
                    tr = fetchQuery(new Query(TERMS[0], w.begin, w.end, w.page),
                            blockAi, newestFirst, token);
                } catch (LoadCancelledException | Bili412Exception e) {
                    throw e;
                } catch (Exception e) {
                    // 网络失败：窗口与页码原地保留，下次刷新还是这一页，不当成「到底」
                    warning = describeError(e);
                    failure = e;
                    break;
                }
                token.check();
                rounds++;
                if (myGeneration != generation) break;
                aiDropped += tr.aiDropped;
                for (Video v : tr.items) {
                    if (!isRelevant(v)) continue;
                    if (!"all".equals(category) && !category.equals(v.category)) continue;
                    boolean fresh;
                    synchronized (EMITTED) {
                        fresh = EMITTED.add(v.id);
                    }
                    if (fresh) pool.add(v);
                }

                int pages = tr.total > 0
                        ? Math.min(MAX_PAGES, (tr.total + PAGE_SIZE - 1) / PAGE_SIZE)
                        : MAX_PAGES;
                boolean lastPage = tr.rawCount == 0 || w.page >= pages;
                if (!lastPage) {
                    w.page++;
                    continue;
                }

                // 这个窗口翻完了。若正好撞上 1000 条上限，用「本页最老一条」当游标继续往更早翻。
                boolean capped = tr.total >= RESULT_CAP && w.page >= MAX_PAGES;
                boolean moved = false;
                if (capped && tr.minPub > 0 && tr.minPub > w.begin + 60L && tr.minPub < w.end
                        && w.restarts < MAX_CURSOR_RESTARTS) {
                    synchronized (LOCK) {
                        if (!WINDOWS.isEmpty() && WINDOWS.get(0) == w) {
                            WINDOWS.set(0, new Window(w.begin, tr.minPub, w.restarts + 1));
                        }
                    }
                    moved = true;
                }
                if (capped && !moved) {
                    warning = "B 站接口在该时间段达到 1000 条上限，更早部分已跳过";
                }
                if (!moved) {
                    synchronized (LOCK) {
                        if (!WINDOWS.isEmpty() && WINDOWS.get(0) == w) WINDOWS.remove(0);
                    }
                }
            }

            Result r = new Result();
            r.items = pool;
            r.total = pool.size();
            r.aiDropped = aiDropped;
            r.warning = warning;
            r.error = failure;
            r.hasMore = !WINDOWS.isEmpty();
            return r;
        }
        private static TermResult fetchQuery(Query q, boolean blockAi, boolean newestFirst,
                                             LoadToken token) throws Exception {
            TermResult tr = new TermResult();
            String url = API + "?search_type=video&page=" + q.page
                    + "&order=" + (newestFirst ? "pubdate" : "totalrank")
                    + "&page_size=" + PAGE_SIZE
                    + (q.begin > 0
                    ? "&pubtime_begin_s=" + q.begin + "&pubtime_end_s=" + q.end
                    : "")
                    + "&keyword=" + URLEncoder.encode(q.term, "UTF-8");
            String cookie = loginCookie != null ? loginCookie : fetchCookie(token);
            String body;
            try {
                body = request(url, cookie, token);
            } catch (Bili412Exception e) {
                throw e;
            } catch (LoadCancelledException e) {
                throw e;
            } catch (Exception first) {
                token.check();
                Thread.sleep(800);
                token.check();
                cookie = fetchCookie(token);
                body = request(url, cookie, token);
            }
            JSONObject o = new JSONObject(body);
            int code = o.optInt("code");
            if (code == -412) {
                throw new Bili412Exception("B 站搜索返回 -412（风控限流）");
            }
            if (code != 0) {
                throw new Exception("B 站搜索返回 " + code + " " + o.optString("message"));
            }
            JSONObject data = o.optJSONObject("data");
            if (data == null) return tr;
            tr.total = data.optInt("numResults", 0);
            JSONArray arr = data.optJSONArray("result");
            if (arr == null) return tr;
            tr.rawCount = arr.length();

            for (int i = 0; i < arr.length(); i++) {
                JSONObject raw = arr.getJSONObject(i);
                long pub = raw.optLong("pubdate");
                if (pub > 0 && (tr.minPub == 0 || pub < tr.minPub)) tr.minPub = pub;
                Video v = new Video();
                String bvid = raw.optString("bvid");
                v.id = "bili:" + (bvid.isEmpty() ? String.valueOf(raw.optLong("aid")) : bvid);
                v.title = strip(raw.optString("title"));
                v.author = raw.optString("author");
                v.mid = raw.optString("mid");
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
                // AI 内容不在抓取阶段丢弃：保留完整列表，由客户端 BlockRules 统一过滤，
                // 这样「查看已屏蔽」才拿得到 AI 命中的条目和原因。
                tr.items.add(v);
            }
            return tr;
        }

        private static String request(String url, String cookie, LoadToken token) throws Exception {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            token.attach(conn);
            try {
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
                if (code == 412) throw new Bili412Exception("B 站 HTTP 412（风控限流）");
                if (code >= 400) throw new HttpStatusException(code, "B 站搜索");
                return body;
            } finally {
                token.detach(conn);
                try {
                    conn.disconnect();
                } catch (Exception ignored) {
                }
            }
        }

        private static String fetchCookie(LoadToken token) throws Exception {
            HttpURLConnection conn = (HttpURLConnection) new URL(
                    "https://api.bilibili.com/x/frontend/finger/spi").openConnection();
            token.attach(conn);
            try {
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
            } catch (Exception ignored) {
            } finally {
                token.detach(conn);
                try {
                    conn.disconnect();
                } catch (Exception ignored) {
                }
            }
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
        static Result fetch(String base, String category, boolean blockAi, int cursor,
                            LoadToken token) throws Exception {
            // 把游标真正带给 BFF：之前算出了 offset 却没放进 URL，服务端每次只能返回第一页，
            // 客户端又永远拿不到 hasMore，于是 BFF 模式只能加载 40 条。
            String url = base + "/agg/feed?source=bilibili&limit=40&category=" + category
                    + "&blockAi=" + (blockAi ? "1" : "0")
                    + "&cursor=" + cursor + "&page=" + (cursor / 40 + 1);
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            token.attach(conn);
            try {
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Accept", "application/json");
                conn.setRequestProperty("User-Agent", "F7Agg/0.1.0");
                int code = conn.getResponseCode();
                InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                String body = readAll(in);
                if (code == 412) throw new Bili412Exception("BFF HTTP 412（风控限流）");
                if (code >= 400) throw new HttpStatusException(code, "BFF");
                return parse(body);
            } finally {
                token.detach(conn);
                try {
                    conn.disconnect();
                } catch (Exception ignored) {
                }
            }
        }

        private static Result parse(String body) throws Exception {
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
            // 服务端给了分页字段就按它的；没给就按「满 40 条认为还有下一页」的保守估计，
            // 真到底时由上层把「没有更多了」显示出来，不会静默停住。
            boolean hasMore;
            if (o.has("has_more")) {
                hasMore = o.optBoolean("has_more");
            } else if (o.has("hasMore")) {
                hasMore = o.optBoolean("hasMore");
            } else if (o.has("next")) {
                Object next = o.opt("next");
                hasMore = next != null && next != JSONObject.NULL
                        && !"".equals(String.valueOf(next));
            } else {
                hasMore = r.items.size() >= 40;
            }
            r.hasMore = hasMore;
            return r;
        }

        static String fetchCid(String bvid) throws Exception {
            JSONObject o = getJson("https://api.bilibili.com/x/web-interface/view?bvid=" + bvid);
            if (o.optInt("code") != 0) throw new Exception("view " + o.optInt("code"));
            return String.valueOf(o.getJSONObject("data").optLong("cid"));
        }

        static String fetchStream(String bvid, String cid, int qn) throws Exception {
            JSONObject o = getJson("https://api.bilibili.com/x/player/playurl?bvid=" + bvid
                    + "&cid=" + cid + "&qn=" + qn + "&fnval=0");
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
            saveFavorites(context, list);
        }

        static void saveFavorites(Context context, List<Video> list) {
            SharedPreferences sp = context.getSharedPreferences("agg", Context.MODE_PRIVATE);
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
            TextView author = view.findViewById(R.id.author);
            TextView meta = view.findViewById(R.id.meta);
            TextView durationView = view.findViewById(R.id.duration);
            TextView star = view.findViewById(R.id.star);
            TextView moreView = view.findViewById(R.id.cardMore);
            View faved = view.findViewById(R.id.faved);
            ImageView cover = view.findViewById(R.id.cover);
            View rightColumn = (View) star.getParent();

            title.setText(v.title);
            if (v.author != null && !v.author.trim().isEmpty()) {
                author.setVisibility(View.VISIBLE);
                author.setText(Washi.authorLine(context, v.author));
            } else {
                author.setVisibility(View.GONE);
            }
            meta.setText(formatDate(v.publishedAt));
            meta.setVisibility(formatDate(v.publishedAt).isEmpty() ? View.GONE : View.VISIBLE);

            if (v.duration != null && !v.duration.isEmpty()) {
                durationView.setText(v.duration);
                durationView.setVisibility(View.VISIBLE);
            } else {
                durationView.setVisibility(View.GONE);
            }

            // 收藏夹页保留 ☆ 取消收藏：⋯ 与「藏」印只在视频列表里出现
            moreView.setVisibility(View.GONE);
            faved.setVisibility(View.GONE);
            rightColumn.setVisibility(View.VISIBLE);
            star.setVisibility(View.VISIBLE);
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

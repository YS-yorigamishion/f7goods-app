package com.f7goods.agg;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

/**
 * 应用内打开第三方搜索页（周边 / Wiki / 贴吧）。
 *
 * <p>只负责加载外部 URL；不改站点页面、不注入站点快捷导航。加载失败沿用
 * {@link HumanError} 的统一错误页；返回键先回退网页历史，再退出本页。</p>
 */
public class WebSearchActivity extends ComponentActivity {

    private static final String EXTRA_LABEL = "label";
    private static final String EXTRA_QUERY = "query";
    private static final String EXTRA_URL = "url";

    private WebView web;
    private String homeUrl = "";

    static void start(Activity activity, String label, String query, String url) {
        Intent intent = new Intent(activity, WebSearchActivity.class);
        intent.putExtra(EXTRA_LABEL, label);
        intent.putExtra(EXTRA_QUERY, query);
        intent.putExtra(EXTRA_URL, url);
        activity.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String label = getIntent().getStringExtra(EXTRA_LABEL);
        String query = getIntent().getStringExtra(EXTRA_QUERY);
        homeUrl = getIntent().getStringExtra(EXTRA_URL);
        if (label == null || label.trim().isEmpty()) label = "搜索";
        if (homeUrl == null || homeUrl.trim().isEmpty()) {
            finish();
            return;
        }
        android.util.Log.i("F7SearchUrl", label + " " + homeUrl);
        buildUi(label, query == null ? "" : query);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBack();
            }
        });
        web.loadUrl(homeUrl);
    }

    private void buildUi(String label, String query) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(getColor(R.color.card));
        bar.setPadding(dp(14), 0, dp(14), 0);

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(getColor(R.color.ink));
        back.setPadding(0, 0, dp(12), 0);
        back.setOnClickListener(v -> handleBack());
        bar.addView(back);

        String title = query.trim().isEmpty() ? label + "搜索" : label + " · " + query.trim();
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(14f);
        titleView.setTextColor(getColor(R.color.ink));
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView reload = new TextView(this);
        reload.setText("刷新");
        reload.setTextSize(12f);
        reload.setTextColor(getColor(R.color.accent));
        reload.setPadding(dp(12), dp(10), 0, dp(10));
        reload.setOnClickListener(v -> {
            HumanError.clearWebError(web);
            web.reload();
        });
        bar.addView(reload);

        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        FrameLayout frame = new FrameLayout(this);
        web = new WebView(this);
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
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return openExternalIfNeeded(request == null ? null : request.getUrl());
            }
        });
        frame.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(frame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    @SuppressLint("UnsafeImplicitIntentLaunch")
    private boolean openExternalIfNeeded(Uri uri) {
        if (uri == null) return false;
        String host = uri.getHost() == null ? "" : uri.getHost();
        if (host.endsWith("f7goods.com") || host.endsWith("huijiwiki.com")
                || host.endsWith("baidu.com") || host.endsWith("bdimg.com")) {
            return false;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception ignored) {
        }
        return true;
    }

    private void handleBack() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            HumanError.clearWebError(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

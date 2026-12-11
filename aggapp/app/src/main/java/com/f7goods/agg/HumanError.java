package com.f7goods.agg;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 统一的错误文案与错误视图。
 *
 * <p>一句话说明 + 简短原因 + 「重试」；「诊断信息」可折叠、可复制（错误码 / URL 域名 /
 * 时间 / 版本号），不采集任何个人数据。所有界面共用这一份映射，避免把
 * {@code java.net.*} 类名直接丢给用户。</p>
 */
final class HumanError {

    enum Kind {RISK_412, DNS, CONNECT, TIMEOUT, SERVER, FORBIDDEN, CLOUDFLARE, PARSE, CANCELLED, OTHER}

    private static final Map<WebView, View> WEB_ERRORS = new WeakHashMap<>();

    final Kind kind;
    final String title;
    final String reason;
    final String code;
    final String host;

    private HumanError(Kind kind, String title, String reason, String code, String host) {
        this.kind = kind;
        this.title = title;
        this.reason = reason;
        this.code = code;
        this.host = host == null ? "" : host;
    }

    static boolean is412(Throwable t) {
        Throwable cur = t;
        while (cur != null) {
            if (cur instanceof Bili412Exception) return true;
            if (cur instanceof HttpStatusException && ((HttpStatusException) cur).status == 412) {
                return true;
            }
            cur = cur.getCause();
        }
        String msg = messageOf(t);
        return msg.contains("412") && (msg.contains("http") || msg.contains("风控")
                || msg.contains("拦截") || msg.contains("搜索返回"));
    }

    static HumanError from(Throwable t, String url) {
        String host = hostOf(url);
        Throwable cur = t;
        while (cur != null) {
            if (cur instanceof LoadCancelledException) {
                return new HumanError(Kind.CANCELLED, "已取消", "请求被新的操作打断", "CANCELLED", host);
            }
            if (cur instanceof Bili412Exception) {
                return risk412(host);
            }
            if (cur instanceof HttpStatusException) {
                return ofHttp(((HttpStatusException) cur).status, host);
            }
            if (cur instanceof UnknownHostException) {
                return new HumanError(Kind.DNS, "网络似乎不可用",
                        "无法解析服务器地址，请检查网络连接", "DNS", host);
            }
            if (cur instanceof SocketTimeoutException) {
                return new HumanError(Kind.TIMEOUT, "请求超时了",
                        "服务器响应太慢，请稍后重试", "TIMEOUT", host);
            }
            if (cur instanceof ConnectException) {
                return new HumanError(Kind.CONNECT, "连接不上服务器",
                        "网络被拒绝或服务器暂时不可用，请重试", "CONNECT", host);
            }
            if (cur instanceof JSONException) {
                return new HumanError(Kind.PARSE, "数据没读懂",
                        "服务器返回的内容格式异常，请稍后重试", "PARSE", host);
            }
            cur = cur.getCause();
        }

        String msg = messageOf(t);
        if (msg.contains("412") && (msg.contains("http") || msg.contains("风控")
                || msg.contains("拦截") || msg.contains("搜索返回"))) {
            return risk412(host);
        }
        if (msg.contains("403") || msg.contains("challenge") || msg.contains("cloudflare")) {
            return ofHttp(403, host);
        }
        if (msg.contains("http 5") || msg.contains(" 500") || msg.contains(" 502")
                || msg.contains(" 503") || msg.contains(" 504")) {
            return ofHttp(500, host);
        }
        if (msg.contains("timeout") || msg.contains("timed out")) {
            return new HumanError(Kind.TIMEOUT, "请求超时了",
                    "服务器响应太慢，请稍后重试", "TIMEOUT", host);
        }
        if (msg.contains("unable to resolve host") || msg.contains("no address associated")) {
            return new HumanError(Kind.DNS, "网络似乎不可用",
                    "无法解析服务器地址，请检查网络连接", "DNS", host);
        }
        if (msg.contains("failed to connect") || msg.contains("connection refused")
                || msg.contains("econnrefused")) {
            return new HumanError(Kind.CONNECT, "连接不上服务器",
                    "网络被拒绝或服务器暂时不可用，请重试", "CONNECT", host);
        }
        if (msg.contains("json") || msg.contains("parse") || msg.contains("end of input")) {
            return new HumanError(Kind.PARSE, "数据没读懂",
                    "服务器返回的内容格式异常，请稍后重试", "PARSE", host);
        }
        return new HumanError(Kind.OTHER, "加载失败", "请稍后重试", "UNKNOWN", host);
    }

    static HumanError risk412(String host) {
        return new HumanError(Kind.RISK_412, "B 站暂时限制了访问",
                "触发了站点风控（412），请等一会儿再试", "412", host);
    }

    /** 播放器错误码 → 人话；不显示 ExoPlayer 内部错误码名。 */
    static HumanError playback(String codeName) {
        String code = codeName == null ? "" : codeName.toUpperCase(Locale.ROOT);
        String host = "www.bilibili.com";
        if (code.contains("NETWORK") || code.contains("TIMEOUT") || code.contains("CONNECT")) {
            return new HumanError(Kind.CONNECT, "视频流连接失败",
                    "网络不稳定或视频流暂时不可用，请重试", "PLAYBACK", host);
        }
        if (code.contains("403") || code.contains("HTTP")) {
            return new HumanError(Kind.FORBIDDEN, "视频流被拒绝",
                    "站点拒绝了播放请求，可能需要登录或稍后再试", "PLAYBACK", host);
        }
        if (code.contains("DECOD")) {
            return new HumanError(Kind.OTHER, "这台设备解不了这个视频",
                    "视频编码不受支持，可改用网页播放", "PLAYBACK", host);
        }
        return new HumanError(Kind.OTHER, "播放失败",
                "视频流没有加载成功，可重试或改用网页播放", "PLAYBACK", host);
    }

    private static HumanError ofHttp(int status, String host) {
        if (status == 412) return risk412(host);
        if (status == 403) {
            return new HumanError(Kind.FORBIDDEN, "站点需要验证",
                    "访问被拒绝（403），可能需要在浏览器里完成人机验证", "403", host);
        }
        if (status == 429) {
            return new HumanError(Kind.FORBIDDEN, "请求太频繁",
                    "站点限流了，请稍后再试", "429", host);
        }
        if (status >= 500) {
            return new HumanError(Kind.SERVER, "服务器开小差了",
                    "服务端暂时出错（" + status + "），请稍后重试", "HTTP " + status, host);
        }
        return new HumanError(Kind.OTHER, "加载失败",
                "请求返回了异常状态（" + status + "），请重试", "HTTP " + status, host);
    }

    private static String messageOf(Throwable t) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = t;
        while (cur != null) {
            if (cur.getMessage() != null) sb.append(cur.getMessage()).append(' ');
            cur = cur.getCause();
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    static String hostOf(String url) {
        if (url == null || url.trim().isEmpty()) return "";
        try {
            String h = Uri.parse(url).getHost();
            return h == null ? "" : h;
        } catch (Exception e) {
            return "";
        }
    }

    String diagnostics(Context ctx) {
        String version = "unknown";
        try {
            android.content.pm.PackageInfo info = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            version = info.versionName + " (" + versionCodeOf(info) + ")";
        } catch (Exception ignored) {
        }
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date());
        return "错误码 " + code
                + " · 域名 " + (host.isEmpty() ? "未知" : host)
                + " · 时间 " + time
                + " · 版本 " + version;
    }

    static long versionCodeOf(android.content.pm.PackageInfo info) {
        if (info == null) return 0;
        if (android.os.Build.VERSION.SDK_INT >= 28) return info.getLongVersionCode();
        return info.versionCode;
    }

    /** 一句话 + 原因 + 重试 + 可折叠诊断信息。retry 为 null 时不显示重试按钮。 */
    View buildView(Context ctx, Runnable retry) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);

        // 错误页也不套卡片：一条 1dp 线 + 留白分层
        View topLine = new View(ctx);
        topLine.setBackgroundColor(ctx.getColor(R.color.line));
        box.addView(topLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1)));

        LinearLayout inner = new LinearLayout(ctx);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(0, dp(ctx, 12), 0, dp(ctx, 4));
        box.addView(inner);

        TextView titleView = new TextView(ctx);
        titleView.setText(title);
        titleView.setTextSize(13.5f);
        titleView.setTypeface(android.graphics.Typeface.create(
                "sans-serif-medium", android.graphics.Typeface.NORMAL));
        titleView.setTextColor(ctx.getColor(R.color.ink));
        inner.addView(titleView);

        TextView reasonView = new TextView(ctx);
        reasonView.setText(reason);
        reasonView.setTextSize(12f);
        reasonView.setTextColor(ctx.getColor(R.color.muted));
        reasonView.setPadding(0, dp(ctx, 4), 0, dp(ctx, 6));
        inner.addView(reasonView);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        if (retry != null) {
            TextView retryView = new TextView(ctx);
            retryView.setText("重试");
            retryView.setTextSize(12.5f);
            retryView.setTypeface(android.graphics.Typeface.create(
                    "sans-serif-medium", android.graphics.Typeface.NORMAL));
            retryView.setTextColor(ctx.getColor(R.color.accent));
            retryView.setPadding(0, dp(ctx, 4), dp(ctx, 16), dp(ctx, 4));
            retryView.setOnClickListener(v -> retry.run());
            actions.addView(retryView);
        }

        TextView diagToggle = new TextView(ctx);
        diagToggle.setText("诊断信息");
        diagToggle.setTextSize(11.5f);
        diagToggle.setTextColor(ctx.getColor(R.color.muted));
        diagToggle.setPadding(0, dp(ctx, 4), dp(ctx, 16), dp(ctx, 4));
        actions.addView(diagToggle);

        TextView copy = new TextView(ctx);
        copy.setText("复制");
        copy.setTextSize(11.5f);
        copy.setTextColor(ctx.getColor(R.color.muted));
        copy.setPadding(0, dp(ctx, 4), 0, dp(ctx, 4));
        copy.setVisibility(View.GONE);
        actions.addView(copy);
        inner.addView(actions);

        TextView diag = new TextView(ctx);
        diag.setText(diagnostics(ctx));
        diag.setTextSize(11f);
        diag.setTextColor(ctx.getColor(R.color.muted));
        diag.setTextIsSelectable(true);
        diag.setPadding(0, dp(ctx, 6), 0, 0);
        diag.setVisibility(View.GONE);
        inner.addView(diag);

        diagToggle.setOnClickListener(v -> {
            boolean show = diag.getVisibility() != View.VISIBLE;
            diag.setVisibility(show ? View.VISIBLE : View.GONE);
            copy.setVisibility(show ? View.VISIBLE : View.GONE);
        });
        copy.setOnClickListener(v -> copyText(ctx, diag.getText().toString()));
        return box;
    }

    private static void copyText(Context ctx, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("诊断信息", text));
                Toast.makeText(ctx, "诊断信息已复制", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception ignored) {
        }
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    // ================= WebView 主文档错误页 =================

    /** WebView 主文档加载失败：只认错误描述里的网络类型，不展示系统类名。 */
    static void loadWebError(WebView web, String description) {
        if (web == null) return;
        String url = web.getUrl();
        HumanError error;
        String lower = description == null ? "" : description.toLowerCase(Locale.ROOT);
        if (lower.contains("timeout") || lower.contains("timed out")) {
            error = from(new SocketTimeoutException(description), url);
        } else if (lower.contains("host") || lower.contains("resolve")) {
            error = from(new UnknownHostException(description), url);
        } else if (lower.contains("connect") || lower.contains("refused")) {
            error = from(new ConnectException(description), url);
        } else {
            error = new HumanError(Kind.OTHER, "网页没能打开",
                    "网络或站点暂时不可用，请重试", "WEB", hostOf(url));
        }
        showWebError(web, error, url);
    }

    /** WebView 主文档 HTTP 错误：403 单独提示人机验证，412 走风控提示。 */
    static void httpWebError(WebView web, int status) {
        if (web == null) return;
        String url = web.getUrl();
        HumanError error;
        if (status == 403) {
            error = new HumanError(Kind.CLOUDFLARE, "站点需要人机验证",
                    "访问被拒绝（403），可重试或在浏览器里完成验证", "403", hostOf(url));
        } else {
            error = ofHttp(status, hostOf(url));
        }
        showWebError(web, error, url);
    }

    /**
     * 在 WebView 的父容器上盖一层错误页：一句话 + 原因 + 重试 / 浏览器打开 + 诊断信息。
     * 不改站点页面本身。
     */
    static void showWebError(WebView web, HumanError error, String url) {
        if (web == null || !(web.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) web.getParent();
        clearWebError(web);

        LinearLayout box = new LinearLayout(web.getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(web.getContext().getColor(R.color.paper));
        int p = dp(web.getContext(), 24);
        box.setPadding(p, p, p, p);

        TextView title = new TextView(web.getContext());
        title.setText(error.title);
        title.setTextSize(17f);
        title.setTypeface(android.graphics.Typeface.create(
                android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD));
        title.setTextColor(web.getContext().getColor(R.color.ink));
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView reason = new TextView(web.getContext());
        reason.setText(error.reason);
        reason.setTextSize(12f);
        reason.setTextColor(web.getContext().getColor(R.color.muted));
        reason.setGravity(Gravity.CENTER);
        reason.setPadding(0, dp(web.getContext(), 8), 0, dp(web.getContext(), 16));
        box.addView(reason);

        TextView retry = new TextView(web.getContext());
        retry.setText("重试");
        retry.setTextSize(13.5f);
        retry.setTypeface(android.graphics.Typeface.create(
                "sans-serif-medium", android.graphics.Typeface.NORMAL));
        retry.setTextColor(web.getContext().getColor(R.color.accent));
        retry.setGravity(Gravity.CENTER);
        retry.setPadding(dp(web.getContext(), 18), dp(web.getContext(), 8),
                dp(web.getContext(), 18), dp(web.getContext(), 8));
        retry.setOnClickListener(v -> {
            clearWebError(web);
            if (url != null && !url.isEmpty()) {
                web.loadUrl(url);
            } else {
                web.reload();
            }
        });
        box.addView(retry);

        TextView browser = new TextView(web.getContext());
        browser.setText("用浏览器打开");
        browser.setTextSize(12.5f);
        browser.setTextColor(web.getContext().getColor(R.color.muted));
        browser.setGravity(Gravity.CENTER);
        browser.setPadding(dp(web.getContext(), 18), dp(web.getContext(), 8),
                dp(web.getContext(), 18), dp(web.getContext(), 8));
        browser.setOnClickListener(v -> {
            try {
                String target = (url == null || url.isEmpty()) ? web.getUrl() : url;
                if (target != null && !target.isEmpty()) {
                    web.getContext().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(target)));
                }
            } catch (Exception ignored) {
            }
        });
        box.addView(browser);

        String diagText = error.diagnostics(web.getContext());
        TextView diagToggle = new TextView(web.getContext());
        diagToggle.setText("诊断信息");
        diagToggle.setTextSize(11.5f);
        diagToggle.setTextColor(web.getContext().getColor(R.color.muted));
        diagToggle.setGravity(Gravity.CENTER);
        diagToggle.setPadding(0, dp(web.getContext(), 12), 0, dp(web.getContext(), 4));
        box.addView(diagToggle);

        TextView diag = new TextView(web.getContext());
        diag.setText(diagText);
        diag.setTextSize(11f);
        diag.setTextColor(web.getContext().getColor(R.color.muted));
        diag.setGravity(Gravity.CENTER);
        diag.setTextIsSelectable(true);
        diag.setVisibility(View.GONE);
        box.addView(diag);

        TextView copy = new TextView(web.getContext());
        copy.setText("复制诊断信息");
        copy.setTextSize(11.5f);
        copy.setTextColor(web.getContext().getColor(R.color.accent));
        copy.setGravity(Gravity.CENTER);
        copy.setPadding(0, dp(web.getContext(), 4), 0, 0);
        copy.setVisibility(View.GONE);
        box.addView(copy);

        diagToggle.setOnClickListener(v -> {
            boolean show = diag.getVisibility() != View.VISIBLE;
            diag.setVisibility(show ? View.VISIBLE : View.GONE);
            copy.setVisibility(show ? View.VISIBLE : View.GONE);
        });
        copy.setOnClickListener(v -> copyText(web.getContext(), diagText));

        ViewGroup.LayoutParams src = web.getLayoutParams();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (src instanceof FrameLayout.LayoutParams) {
            lp.topMargin = ((FrameLayout.LayoutParams) src).topMargin;
        } else if (src instanceof ViewGroup.MarginLayoutParams) {
            lp.topMargin = ((ViewGroup.MarginLayoutParams) src).topMargin;
        }
        parent.addView(box, lp);
        WEB_ERRORS.put(web, box);
    }

    static void clearWebError(WebView web) {
        if (web == null) return;
        View old = WEB_ERRORS.remove(web);
        if (old != null && old.getParent() instanceof ViewGroup) {
            ((ViewGroup) old.getParent()).removeView(old);
        }
    }
}

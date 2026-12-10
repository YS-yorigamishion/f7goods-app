package com.f7goods.agg;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 检查更新：只提示 + 浏览器下载，不做应用内下载 / 安装 / 静默更新 / 增量包。
 *
 * <p>数据源固定为 GitHub Releases 的最新正式版本；冷启动 24 小时最多静默检查一次，
 * 手动入口在「我的 → 关于 → 检查更新」。15 秒超时，不重试。</p>
 */
final class UpdateChecker {

    private static final String API =
            "https://api.github.com/repos/YS-yorigamishion/f7goods-app/releases/latest";
    private static final String RELEASES_PAGE =
            "https://github.com/YS-yorigamishion/f7goods-app/releases";
    private static final String PREFS = "f7agg_update";
    private static final String KEY_LAST_CHECK = "last_check";
    private static final String KEY_SKIPPED_VERSION = "skipped_version";
    private static final long INTERVAL_MS = 24L * 60L * 60L * 1000L;

    private UpdateChecker() {
    }

    /** 冷启动静默检查：24 小时内最多一次，失败不打扰。 */
    static void maybeCheckOnStartup(Activity activity) {
        if (activity == null) return;
        SharedPreferences sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long last = sp.getLong(KEY_LAST_CHECK, 0L);
        long now = System.currentTimeMillis();
        if (now - last >= 0 && now - last < INTERVAL_MS) return;
        check(activity, false);
    }

    /** 手动检查：一定会给出反馈（新版对话框或失败提示）。 */
    static void check(Activity activity, boolean manual) {
        if (activity == null) return;
        SharedPreferences sp = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply();

        new Thread(() -> {
            Release release = null;
            Exception failure = null;
            try {
                release = fetchLatest();
            } catch (Exception e) {
                failure = e;
            }
            final Release found = release;
            final Exception error = failure;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing()) return;
                if (found == null) {
                    if (manual) showFailure(activity);
                    return;
                }
                if (!isNewer(activity, found)) {
                    if (manual) {
                        new AlertDialog.Builder(activity)
                                .setTitle("已是最新版本")
                                .setMessage("当前已是最新版本 " + localVersionName(activity))
                                .setPositiveButton("好", null)
                                .show();
                    }
                    return;
                }
                String skipped = sp.getString(KEY_SKIPPED_VERSION, "");
                if (!manual && found.versionName.equals(skipped)) return;
                showNewVersion(activity, found);
            });
        }, "update-check").start();
    }

    static class Release {
        String versionName = "";
        String htmlUrl = "";
        String publishedAt = "";
        long apkSize = 0L;
        int versionCode = 0;
    }

    private static Release fetchLatest() throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(API).openConnection();
        conn.setConnectTimeout(7000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "F7Agg-UpdateCheck");
        int status = conn.getResponseCode();
        if (status < 200 || status >= 300) {
            throw new HttpStatusException(status, "GitHub Releases");
        }
        String body;
        try (InputStream in = conn.getInputStream()) {
            body = readAll(in);
        } finally {
            conn.disconnect();
        }
        JSONObject o = new JSONObject(body);
        if (o.optBoolean("draft") || o.optBoolean("prerelease")) {
            throw new Exception("跳过草稿/预发布版本");
        }
        Release r = new Release();
        String tag = o.optString("tag_name");
        r.versionName = tag != null && tag.startsWith("v") ? tag.substring(1) : tag;
        r.htmlUrl = o.optString("html_url");
        r.publishedAt = o.optString("published_at");
        r.versionCode = parseVersionCode(o.optString("body"));
        JSONArray assets = o.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null) continue;
                String name = asset.optString("name");
                if (name != null && name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    if (r.apkSize == 0L) r.apkSize = asset.optLong("size");
                    if (r.versionCode == 0) r.versionCode = parseVersionCode(name);
                }
            }
        }
        if (TextUtils.isEmpty(r.htmlUrl)) r.htmlUrl = RELEASES_PAGE;
        return r;
    }

    static boolean isNewer(Activity activity, Release r) {
        String localName = localVersionName(activity);
        int cmp = compareVersion(r.versionName, localName);
        if (cmp > 0) return true;
        if (cmp < 0) return false;
        int localCode = localVersionCode(activity);
        return r.versionCode > 0 && localCode > 0 && r.versionCode > localCode;
    }

    private static void showNewVersion(Activity activity, Release r) {
        StringBuilder msg = new StringBuilder();
        msg.append("版本 ").append(r.versionName);
        if (r.apkSize > 0) msg.append("\nAPK 大小 ").append(formatSize(r.apkSize));
        if (!TextUtils.isEmpty(r.publishedAt)) {
            msg.append("\n发布时间 ").append(formatTime(r.publishedAt));
        }
        msg.append("\n\n是否前往 GitHub Releases 下载？");
        new AlertDialog.Builder(activity)
                .setTitle("发现新版本")
                .setMessage(msg.toString())
                .setPositiveButton("去下载", (d, w) -> openUrl(activity, r.htmlUrl))
                .setNegativeButton("以后再说", (d, w) -> {
                    SharedPreferences sp = activity.getSharedPreferences(
                            PREFS, Context.MODE_PRIVATE);
                    sp.edit().putString(KEY_SKIPPED_VERSION, r.versionName).apply();
                })
                .show();
    }

    private static void showFailure(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("暂时无法检查更新")
                .setMessage("暂时无法检查更新，可到 GitHub Releases 查看。")
                .setPositiveButton("打开 Releases", (d, w) -> openUrl(activity, RELEASES_PAGE))
                .setNegativeButton("关闭", null)
                .show();
    }

    private static void openUrl(Context ctx, String url) {
        try {
            ctx.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            android.widget.Toast.makeText(ctx, "没有可用的浏览器", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    static String localVersionName(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "unknown";
        }
    }

    static int localVersionCode(Context ctx) {
        try {
            android.content.pm.PackageInfo info = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            long code = HumanError.versionCodeOf(info);
            return code > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) code;
        } catch (Exception e) {
            return 0;
        }
    }

    /** 只比较数字段，忽略 "v" 前缀与后缀（如 -beta）。 */
    static int compareVersion(String a, String b) {
        int[] x = versionParts(a);
        int[] y = versionParts(b);
        int len = Math.max(x.length, y.length);
        for (int i = 0; i < len; i++) {
            int xi = i < x.length ? x[i] : 0;
            int yi = i < y.length ? y[i] : 0;
            if (xi != yi) return xi > yi ? 1 : -1;
        }
        return 0;
    }

    private static int[] versionParts(String v) {
        if (v == null) return new int[0];
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int cut = s.indexOf('-');
        if (cut > 0) s = s.substring(0, cut);
        String[] pieces = s.split("\\.");
        int[] out = new int[pieces.length];
        for (int i = 0; i < pieces.length; i++) {
            try {
                String digits = pieces[i].replaceAll("[^0-9].*$", "");
                out[i] = digits.isEmpty() ? 0 : Integer.parseInt(digits);
            } catch (Exception e) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static final Pattern CODE_PATTERN = Pattern.compile(
            "(?i)(?:version[ _-]?code[^0-9]{0,16}|\\()(\\d{2,6})\\)?");

    static int parseVersionCode(String text) {
        if (text == null || text.isEmpty()) return 0;
        Matcher m = CODE_PATTERN.matcher(text);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (Exception ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static String formatTime(String iso) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date date = in.parse(iso);
            SimpleDateFormat out = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
            return out.format(date);
        } catch (Exception e) {
            return iso;
        }
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.CHINA, "%.1f MB", bytes / (1024f * 1024f));
        }
        if (bytes >= 1024L) return String.format(Locale.CHINA, "%.1f KB", bytes / 1024f);
        return bytes + " B";
    }

    private static String readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }
}

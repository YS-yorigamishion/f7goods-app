package com.f7goods.agg;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 关于页：版本、构建时间、数据来源、隐私说明、开源许可、检查更新。
 * 不提供反馈入口，不放邮箱或表单。
 */
final class AboutPage {

    private static final String RELEASES_PAGE =
            "https://github.com/YS-yorigamishion/f7goods-app/releases";

    private AboutPage() {
    }

    static void show(Activity activity, Runnable onVersionTap) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(activity, 20);
        box.setPadding(p, dp(activity, 4), p, dp(activity, 12));
        scroll.addView(box);

        TextView app = new TextView(activity);
        app.setText("f7goods 聚合");
        app.setTextSize(20f);
        Washi.serif(app, true);
        app.setTextColor(activity.getColor(R.color.ink));
        box.addView(app);

        TextView version = new TextView(activity);
        version.setText("版本 " + versionText(activity));
        version.setTextSize(13f);
        version.setTextColor(activity.getColor(R.color.accent));
        version.setPadding(0, dp(activity, 4), 0, dp(activity, 2));
        version.setOnClickListener(v -> {
            if (onVersionTap != null) onVersionTap.run();
        });
        box.addView(version);

        TextView build = new TextView(activity);
        build.setText("构建时间 " + buildTime(activity));
        build.setTextSize(12f);
        build.setTextColor(activity.getColor(R.color.muted));
        box.addView(build);

        section(box, activity, "数据来源", "f7goods 周边站（f7goods.com）\n"
                + "B 站（bilibili.com）\n"
                + "Wiki（f7d.huijiwiki.com）\n"
                + "贴吧（tieba.baidu.com）");

        section(box, activity, "隐私说明", "所有收藏、屏蔽规则与播放进度只保存在本机，不上传。\n"
                + "B 站登录 Cookie 仅保存在本机，只用于本机请求 B 站。\n"
                + "本应用不做统计上报，不采集设备信息。");

        section(box, activity, "开源许可", "本应用以 GNU GPL-3.0 分发。\n"
                + "第三方项目：FluxTie（基于 HuanCheng65/TiebaLite 二次开发，GPL-3.0）。");

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setPadding(0, dp(activity, 8), 0, 0);
        actions.addView(linkRow(activity, "GNU GPL-3.0 全文", () -> showLicense(activity)));
        actions.addView(linkRow(activity, "检查更新", () -> UpdateChecker.check(activity, true)));
        // 「崩溃日志」「新手引导」并入关于，我的页只保留四组常用入口
        actions.addView(linkRow(activity, "最近一次崩溃", () -> {
            if (activity instanceof MainActivity) {
                ((MainActivity) activity).showCrashLog();
            }
        }));
        actions.addView(linkRow(activity, "新手引导", () ->
                activity.startActivity(new Intent(activity, OnboardingActivity.class))));
        box.addView(actions);

        TextView footer = new TextView(activity);
        footer.setText("数据仅本地 · 无统计上报 · GPL-3.0");
        footer.setTextSize(11f);
        footer.setTextColor(activity.getColor(R.color.muted));
        footer.setPadding(0, dp(activity, 14), 0, 0);
        box.addView(footer);

        new AlertDialog.Builder(activity)
                .setTitle("关于")
                .setView(scroll)
                .setPositiveButton("好", null)
                .show();
    }

    static void showPrivacy(Activity activity) {
        ScrollView scroll = new ScrollView(activity);
        TextView text = new TextView(activity);
        int p = dp(activity, 20);
        text.setPadding(p, dp(activity, 8), p, dp(activity, 8));
        text.setTextSize(13f);
        text.setTextColor(activity.getColor(R.color.ink));
        text.setLineSpacing(dp(activity, 4), 1f);
        text.setText("数据仅保存在本机\n\n"
                + "· 收藏、屏蔽规则、播放进度与清晰度记忆只写入本机存储，不会上传。\n"
                + "· B 站登录 Cookie 仅保存在本机，只用于本机向 B 站发起请求。\n"
                + "· 清除缓存与 Cookie 后，本机保存的登录状态会一起清除。\n"
                + "· 本应用不做统计上报，不采集设备信息，也不包含广告 SDK。\n"
                + "· 「检查更新」只会访问 GitHub Releases 的公开接口，用来读取版本号。");
        scroll.addView(text);
        new AlertDialog.Builder(activity)
                .setTitle("隐私说明")
                .setView(scroll)
                .setPositiveButton("好", null)
                .show();
    }

    static void showLicenses(Activity activity) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(activity, 20);
        box.setPadding(p, dp(activity, 8), p, dp(activity, 8));

        TextView notice = new TextView(activity);
        notice.setTextSize(13f);
        notice.setTextColor(activity.getColor(R.color.ink));
        notice.setLineSpacing(dp(activity, 4), 1f);
        notice.setText("本应用以 GNU General Public License v3.0 分发。\n\n"
                + "FluxTie\n"
                + "用于贴吧浏览的第三方客户端，fork 自 HuanCheng65/TiebaLite，"
                + "以 GPL-3.0 分发。\n"
                + "https://github.com/YS-yorigamishion/FluxTie\n\n"
                + "TiebaLite\n"
                + "作者 HuanCheng65，贴吧接口签名与请求方式参考该项目，"
                + "以 GPL-3.0 分发。\n"
                + "https://github.com/HuanCheng65/TiebaLite\n\n"
                + "完整许可文本可通过下方入口查看。");
        Linkify.addLinks(notice, Linkify.WEB_URLS);
        notice.setMovementMethod(LinkMovementMethod.getInstance());
        box.addView(notice);

        LinearLayout full = linkRow(activity, "查看 GNU GPL-3.0 全文", () -> showLicense(activity));
        full.setPadding(0, dp(activity, 12), 0, 0);
        box.addView(full);
        scroll.addView(box);

        new AlertDialog.Builder(activity)
                .setTitle("开源许可")
                .setView(scroll)
                .setPositiveButton("好", null)
                .show();
    }

    static void showLicense(Activity activity) {
        String text;
        try {
            text = readRaw(activity, R.raw.gpl3);
        } catch (Exception e) {
            text = "许可文本读取失败，可到 https://www.gnu.org/licenses/gpl-3.0.txt 查看。";
        }
        ScrollView scroll = new ScrollView(activity);
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(10f);
        view.setTextColor(activity.getColor(R.color.ink));
        view.setTextIsSelectable(true);
        int p = dp(activity, 16);
        view.setPadding(p, p, p, p);
        scroll.addView(view);
        new AlertDialog.Builder(activity)
                .setTitle("GNU GPL-3.0")
                .setView(scroll)
                .setPositiveButton("好", null)
                .show();
    }

    // ================= 工具 =================

    static String versionText(Activity activity) {
        try {
            android.content.pm.PackageInfo info = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0);
            return info.versionName + " (" + HumanError.versionCodeOf(info) + ")";
        } catch (Exception e) {
            return "unknown";
        }
    }

    static String buildTime(Activity activity) {
        try {
            String path = activity.getPackageManager()
                    .getApplicationInfo(activity.getPackageName(), 0).sourceDir;
            if (!TextUtils.isEmpty(path)) {
                long t = new File(path).lastModified();
                if (t > 0) {
                    return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
                            .format(new Date(t));
                }
            }
        } catch (Exception ignored) {
        }
        return "未知";
    }

    private static void section(LinearLayout parent, Activity activity, String title, String body) {
        TextView label = new TextView(activity);
        label.setText(title);
        label.setTextSize(12f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(activity.getColor(R.color.ink));
        label.setPadding(0, dp(activity, 16), 0, dp(activity, 4));
        parent.addView(label);

        TextView content = new TextView(activity);
        content.setText(body);
        content.setTextSize(12f);
        content.setTextColor(activity.getColor(R.color.muted));
        content.setLineSpacing(dp(activity, 3), 1f);
        parent.addView(content);
    }

    private static LinearLayout linkRow(Activity activity, String text, Runnable onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.row_bottom_line);
        row.setMinimumHeight(dp(activity, 42));
        row.setPadding(0, dp(activity, 8), 0, dp(activity, 8));

        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(13.5f);
        label.setTextColor(activity.getColor(R.color.accent));
        row.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chevron = new TextView(activity);
        chevron.setText("›");
        chevron.setTextSize(16f);
        chevron.setTextColor(activity.getColor(R.color.muted));
        chevron.setAlpha(0.42f);
        row.addView(chevron);

        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private static String readRaw(Activity activity, int resId) throws Exception {
        try (InputStream in = activity.getResources().openRawResource(resId)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}

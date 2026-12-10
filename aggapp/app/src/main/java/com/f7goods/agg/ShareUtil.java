package com.f7goods.agg;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/**
 * 统一分享入口：ACTION_SEND 纯文本链接。
 *
 * <p>分享面板由系统选择器拉起；取消分享不会回调，也不需要处理。
 * 设备上没有能处理 ACTION_SEND 的应用时只提示，不让进程崩掉。</p>
 */
final class ShareUtil {

    private ShareUtil() {
    }

    static void shareVideo(Context context, MainActivity.Video video) {
        if (video == null) return;
        String url = videoUrl(video);
        if (url == null || url.isEmpty()) {
            Toast.makeText(context, "视频链接还没加载好", Toast.LENGTH_SHORT).show();
            return;
        }
        String title = video.title == null ? "" : video.title.trim();
        shareText(context, title.isEmpty() ? "B 站视频" : title, text(title, url));
    }

    static void shareBiliVideo(Context context, String bvid, String title) {
        if (bvid == null || bvid.isEmpty()) {
            Toast.makeText(context, "视频链接还没加载好", Toast.LENGTH_SHORT).show();
            return;
        }
        String name = title == null ? "" : title.trim();
        shareText(context, name.isEmpty() ? "B 站视频" : name,
                text(name, "https://www.bilibili.com/video/" + bvid));
    }

    /** 作者空间链接：mid 有效时用空间地址，否则退回按名字搜索。 */
    static void shareAuthor(Context context, String mid, String name) {
        String cleanMid = mid == null ? "" : mid.trim();
        String cleanName = name == null ? "" : name.trim();
        String url;
        if (isValidMid(cleanMid)) {
            url = "https://space.bilibili.com/" + cleanMid;
        } else if (!cleanName.isEmpty()) {
            url = "https://search.bilibili.com/all?keyword="
                    + Uri.encode(cleanName);
        } else {
            Toast.makeText(context, "作者信息还没加载好", Toast.LENGTH_SHORT).show();
            return;
        }
        String subject = cleanName.isEmpty() ? "B 站作者" : cleanName;
        shareText(context, subject, text(subject, url));
    }

    static void shareUrl(Context context, String subject, String url) {
        if (url == null || url.trim().isEmpty()) return;
        shareText(context, subject, url.trim());
    }

    static void shareText(Context context, String subject, String text) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, subject == null ? "" : subject);
            send.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
            context.startActivity(Intent.createChooser(send, "分享到"));
        } catch (Exception e) {
            // 没有可处理 ACTION_SEND 的应用（或系统选择器异常）时只提示，不崩
            Toast.makeText(context, "没有可用的分享应用", Toast.LENGTH_SHORT).show();
        }
    }

    static String videoUrl(MainActivity.Video video) {
        String url = video.url == null ? "" : video.url.trim();
        if (!url.isEmpty() && url.contains("bilibili.com")) return url;
        String id = video.id == null ? "" : video.id.trim();
        if (id.startsWith("BV")) return "https://www.bilibili.com/video/" + id;
        return url;
    }

    static boolean isValidMid(String mid) {
        if (mid == null) return false;
        String value = mid.trim();
        return !value.isEmpty() && !"0".equals(value) && !"null".equalsIgnoreCase(value);
    }

    private static String text(String title, String url) {
        if (title == null || title.isEmpty()) return url;
        return title + "\n" + url;
    }
}

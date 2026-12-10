package com.f7goods.agg;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

/**
 * 播放偏好：默认清晰度 / 弹幕默认开关 / 记住播放进度，以及每个视频的进度、清晰度、倍速记忆。
 *
 * <p>播放设置（2.13.0 B 批）只新增 {@code default_qn / danmaku_default_on /
 * remember_position} 三个全局键；{@code pos_ / qn_ / speed_} 键名和语义保持不变。</p>
 */
final class PlaybackPrefs {

    /** 默认清晰度「跟随」：沿用视频自己的上次清晰度，没有就交给播放器默认。 */
    static final int QN_FOLLOW = 0;
    static final int QN_1080 = 80;
    static final int QN_720 = 64;
    static final int QN_480 = 32;

    private static final String NAME = "bili_playback";
    private static final String KEY_DEFAULT_QN = "default_qn";
    private static final String KEY_DANMAKU = "danmaku_default_on";
    private static final String KEY_REMEMBER = "remember_position";

    private PlaybackPrefs() {
    }

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    // ================= 全局播放设置 =================

    static int defaultQuality(Context ctx) {
        return sp(ctx).getInt(KEY_DEFAULT_QN, QN_FOLLOW);
    }

    static void setDefaultQuality(Context ctx, int qn) {
        sp(ctx).edit().putInt(KEY_DEFAULT_QN, qn).apply();
    }

    /** 默认清晰度在设置页的显示名。 */
    static String defaultQualityLabel(Context ctx) {
        switch (defaultQuality(ctx)) {
            case QN_1080:
                return "1080P";
            case QN_720:
                return "720P";
            case QN_480:
                return "480P";
            default:
                return "跟随视频";
        }
    }

    static boolean danmakuOn(Context ctx) {
        return sp(ctx).getBoolean(KEY_DANMAKU, true);
    }

    static void setDanmakuOn(Context ctx, boolean on) {
        sp(ctx).edit().putBoolean(KEY_DANMAKU, on).apply();
    }

    static boolean rememberPosition(Context ctx) {
        return sp(ctx).getBoolean(KEY_REMEMBER, true);
    }

    /** 关闭「记住播放进度」时清掉本机已存的进度，避免下次又续播。 */
    static void setRememberPosition(Context ctx, boolean remember) {
        SharedPreferences prefs = sp(ctx);
        if (!remember) {
            SharedPreferences.Editor editor = prefs.edit();
            for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                if (entry.getKey().startsWith("pos_")) editor.remove(entry.getKey());
            }
            editor.putBoolean(KEY_REMEMBER, false).apply();
        } else {
            prefs.edit().putBoolean(KEY_REMEMBER, true).apply();
        }
    }

    /**
     * 播放某个视频时实际要请求的清晰度：
     * 设了全局默认就用默认值（播放器再按视频实际可用档位降级）；
     * 选「跟随」时才读这个视频上次的清晰度。
     */
    static int qualityForPlayback(Context ctx, String bvid, int fallback) {
        int configured = defaultQuality(ctx);
        if (configured > 0) return configured;
        return quality(ctx, bvid, fallback);
    }

    // ================= 单视频记忆 =================

    static long position(Context ctx, String bvid) {
        return sp(ctx).getLong("pos_" + bvid, 0L);
    }

    static void savePosition(Context ctx, String bvid, long ms) {
        if (bvid == null || bvid.isEmpty()) return;
        // 关闭「记住播放进度」后不写，保证下次从 0:00 开始
        if (!rememberPosition(ctx)) return;
        sp(ctx).edit().putLong("pos_" + bvid, ms).apply();
    }

    static int quality(Context ctx, String bvid, int def) {
        return sp(ctx).getInt("qn_" + bvid, def);
    }

    static void saveQuality(Context ctx, String bvid, int qn) {
        sp(ctx).edit().putInt("qn_" + bvid, qn).apply();
    }

    static float speed(Context ctx, String bvid, float def) {
        return sp(ctx).getFloat("speed_" + bvid, def);
    }

    static void saveSpeed(Context ctx, String bvid, float speed) {
        sp(ctx).edit().putFloat("speed_" + bvid, speed).apply();
    }
}

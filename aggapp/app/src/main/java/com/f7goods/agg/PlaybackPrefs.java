package com.f7goods.agg;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 播放进度 / 清晰度 / 倍速记忆
 */
final class PlaybackPrefs {

    private static final String NAME = "bili_playback";

    private PlaybackPrefs() {
    }

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static long position(Context ctx, String bvid) {
        return sp(ctx).getLong("pos_" + bvid, 0L);
    }

    static void savePosition(Context ctx, String bvid, long ms) {
        if (bvid == null || bvid.isEmpty()) return;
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

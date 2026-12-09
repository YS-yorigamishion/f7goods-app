package com.f7goods.agg;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

/**
 * B 站登录态：cookie 与 csrf 的读写。
 * 存放在应用私有目录的 SharedPreferences 中（不导出、不落日志）。
 */
final class BiliAuth {

    private static final String SP = "bili_auth";
    private static final String KEY_SESSDATA = "SESSDATA";
    private static final String KEY_CSRF = "bili_jct";
    private static final String KEY_UID = "DedeUserID";
    private static final String KEY_NAME = "uname";
    private static final String KEY_COOKIE = "cookie";

    private BiliAuth() {
    }

    private static SharedPreferences sp(Context context) {
        return context.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    static boolean isLoggedIn(Context context) {
        return !TextUtils.isEmpty(sessData(context));
    }

    static String sessData(Context context) {
        return sp(context).getString(KEY_SESSDATA, "");
    }

    static String csrf(Context context) {
        return sp(context).getString(KEY_CSRF, "");
    }

    static String uid(Context context) {
        return sp(context).getString(KEY_UID, "");
    }

    static String userName(Context context) {
        return sp(context).getString(KEY_NAME, "");
    }

    static String cookie(Context context) {
        return sp(context).getString(KEY_COOKIE, "");
    }

    static void save(Context context, String cookie, String sessData, String csrf,
                     String uid, String userName) {
        sp(context).edit()
                .putString(KEY_COOKIE, cookie)
                .putString(KEY_SESSDATA, sessData)
                .putString(KEY_CSRF, csrf)
                .putString(KEY_UID, uid)
                .putString(KEY_NAME, userName)
                .apply();
    }

    static void logout(Context context) {
        sp(context).edit().clear().apply();
    }
}

package com.f7goods.agg;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 视频互动：点赞 / 投币 / 收藏 / 关注 / 稍后再看
 */
final class BiliAction {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    static class Relation {
        boolean liked;
        boolean favorited;
        boolean followed;
        int coin;
    }

    private BiliAction() {
    }

    static Relation relation(Context ctx, String bvid) {
        Relation r = new Relation();
        try {
            JSONObject o = get(ctx,
                    "https://api.bilibili.com/x/web-interface/archive/relation?bvid=" + bvid);
            JSONObject d = o.optJSONObject("data");
            if (d == null) return r;
            r.liked = d.optBoolean("liked");
            r.favorited = d.optBoolean("favorite");
            r.followed = d.optBoolean("attention");
            r.coin = d.optInt("coin");
        } catch (Exception ignored) {
        }
        return r;
    }

    static String like(Context ctx, String bvid, boolean on) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("bvid", bvid);
        form.put("like", on ? "1" : "2");
        form.put("csrf", BiliAuth.csrf(ctx));
        return post(ctx, "https://api.bilibili.com/x/v2/view/like", bvid, form);
    }

    static String coin(Context ctx, String bvid, int multiply, boolean alsoLike) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("bvid", bvid);
        form.put("multiply", String.valueOf(Math.max(1, Math.min(2, multiply))));
        form.put("select_like", alsoLike ? "1" : "0");
        form.put("csrf", BiliAuth.csrf(ctx));
        return post(ctx, "https://api.bilibili.com/x/web-interface/coin/add", bvid, form);
    }

    static String favorite(Context ctx, long aid, long folderId, boolean add) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("rid", String.valueOf(aid));
        form.put("type", "2");
        form.put("add_media_ids", add ? String.valueOf(folderId) : "");
        form.put("del_media_ids", add ? "" : String.valueOf(folderId));
        form.put("csrf", BiliAuth.csrf(ctx));
        return post(ctx, "https://api.bilibili.com/x/v3/fav/resource/deal", "", form);
    }

    static String follow(Context ctx, long mid, boolean on) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("fid", String.valueOf(mid));
        form.put("act", on ? "1" : "2");
        form.put("re_src", "14");
        form.put("csrf", BiliAuth.csrf(ctx));
        return post(ctx, "https://api.bilibili.com/x/relation/modify", "", form);
    }

    static String addToView(Context ctx, long aid) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("aid", String.valueOf(aid));
        form.put("csrf", BiliAuth.csrf(ctx));
        return post(ctx, "https://api.bilibili.com/x/v2/history/toview/add", "", form);
    }

    static LinkedHashMap<Long, String> folders(Context ctx) {
        LinkedHashMap<Long, String> out = new LinkedHashMap<>();
        try {
            String uid = BiliAuth.uid(ctx);
            JSONObject o = get(ctx,
                    "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=" + uid);
            JSONObject d = o.optJSONObject("data");
            JSONArray list = d == null ? null : d.optJSONArray("list");
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject f = list.optJSONObject(i);
                    if (f == null) continue;
                    out.put(f.optLong("id"), f.optString("title"));
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static long firstFolderId(Context ctx) {
        LinkedHashMap<Long, String> map = folders(ctx);
        return map.isEmpty() ? 0 : map.keySet().iterator().next();
    }

    static long createFolder(Context ctx, String title) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("title", title);
        form.put("privacy", "0");
        form.put("csrf", BiliAuth.csrf(ctx));
        try {
            JSONObject o = postJson(ctx,
                    "https://api.bilibili.com/x/v3/fav/folder/add", form);
            if (o != null && o.optInt("code") == 0 && o.optJSONObject("data") != null) {
                return o.getJSONObject("data").optLong("id");
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    // ================= 网络 =================

    private static HttpURLConnection open(Context ctx, String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Referer", "https://www.bilibili.com/");
        conn.setRequestProperty("Origin", "https://www.bilibili.com");
        conn.setRequestProperty("Cookie", BiliAuth.cookie(ctx));
        return conn;
    }

    private static JSONObject get(Context ctx, String url) throws Exception {
        HttpURLConnection conn = open(ctx, url);
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        return new JSONObject(readAll(in));
    }

    private static String encodeForm(Map<String, String> form) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(e.getKey(), "UTF-8"))
                    .append('=')
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        return sb.toString();
    }

    private static JSONObject postJson(Context ctx, String url, Map<String, String> form)
            throws Exception {
        HttpURLConnection conn = open(ctx, url);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try (OutputStream out = conn.getOutputStream()) {
            out.write(encodeForm(form).getBytes("UTF-8"));
        }
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        return new JSONObject(readAll(in));
    }

    /** 返回 null 表示成功，否则为错误文案 */
    private static String post(Context ctx, String url, String refererBvid,
                               Map<String, String> form) {
        try {
            JSONObject o = postJson(ctx, url, form);
            if (o.optInt("code") == 0) return null;
            return o.optString("message") + " (" + o.optInt("code") + ")";
        } catch (Exception e) {
            return e.getMessage() == null ? "请求失败" : e.getMessage();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }
}

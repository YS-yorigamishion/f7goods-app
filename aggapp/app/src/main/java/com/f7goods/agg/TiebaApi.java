package com.f7goods.agg;

import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Tieba app API client.
 *
 * Signing scheme and request shape are derived from TiebaLite
 * (https://github.com/HuanCheng65/TiebaLite), licensed GPL-3.0.
 * This file is therefore distributed under GPL-3.0 as well.
 */
public final class TiebaApi {
    private static final String SECRET = "tiebaclient!!!";
    private static final String HOST = "http://c.tieba.baidu.com/c/f/frs/page";
    private static final String UA = "bdtb for Android 8.2.2";

    public static class Thread {
        public String id;
        public String title;
        public String author;
        public int replies;
        public String lastTime;
    }

    private TiebaApi() {
    }

    public static String bduss() {
        String cookie = CookieManager.getInstance().getCookie("https://tieba.baidu.com");
        if (cookie == null) return "";
        for (String part : cookie.split(";")) {
            String p = part.trim();
            if (p.startsWith("BDUSS=")) return p.substring("BDUSS=".length());
        }
        return "";
    }

    public static List<Thread> page(String kw, int pn) throws Exception {
        String bduss = bduss();
        if (bduss.isEmpty()) throw new Exception("需要登录贴吧");

        String ts = String.valueOf(System.currentTimeMillis());
        List<String[]> params = new ArrayList<>();
        params.add(new String[]{"BDUSS", bduss});
        params.add(new String[]{"kw", kw});
        params.add(new String[]{"pn", String.valueOf(pn)});
        params.add(new String[]{"rn", "20"});
        params.add(new String[]{"sort_type", "0"});
        params.add(new String[]{"q_type", "2"});
        params.add(new String[]{"st_type", "tb_forumlist"});
        params.add(new String[]{"with_group", "0"});
        params.add(new String[]{"client_type", "2"});
        params.add(new String[]{"client_version", "8.2.2"});
        params.add(new String[]{"from", "baidu_appstore"});
        params.add(new String[]{"timestamp", ts});
        params.add(new String[]{"client_id", "wappc_" + ts + "_123"});

        Collections.sort(params, (a, b) -> a[0].compareTo(b[0]));
        StringBuilder raw = new StringBuilder();
        StringBuilder form = new StringBuilder();
        for (String[] kv : params) {
            String enc = URLEncoder.encode(kv[0], "UTF-8") + "=" + URLEncoder.encode(kv[1], "UTF-8");
            if (form.length() > 0) form.append('&');
            form.append(enc);
            raw.append(kv[0]).append('=').append(kv[1]).append('&');
        }
        String sign = md5(raw + SECRET);
        form.append("&sign=").append(sign);

        HttpURLConnection conn = (HttpURLConnection) new URL(HOST).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        conn.setRequestProperty("Cookie", "ka=open");
        try (OutputStream out = conn.getOutputStream()) {
            out.write(form.toString().getBytes("UTF-8"));
        }

        String body = readAll(conn.getInputStream());
        JSONObject o = new JSONObject(body);
        if (o.optInt("error_code") != 0) {
            throw new Exception("贴吧接口 " + o.optInt("error_code") + " " + o.optString("error_msg"));
        }
        JSONObject data = o.optJSONObject("data");
        JSONArray list = data == null ? null : data.optJSONArray("thread_list");
        List<Thread> result = new ArrayList<>();
        if (list == null) return result;
        for (int i = 0; i < list.length(); i++) {
            JSONObject t = list.getJSONObject(i);
            Thread item = new Thread();
            item.id = t.optString("id");
            item.title = t.optString("title");
            JSONObject author = t.optJSONObject("author");
            item.author = author == null ? "" : author.optString("name");
            item.replies = t.optInt("reply_num");
            item.lastTime = t.optString("last_time");
            result.add(item);
        }
        return result;
    }

    public static String md5(String text) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(text.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }
}

package com.f7goods.agg;

import android.content.Context;
import android.text.TextUtils;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * 弹幕：拉取（list.so XML）与发送（dm/post）。
 */
final class BiliDanmaku {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private BiliDanmaku() {
    }

    static List<DanmakuView.Item> fetch(String cid, String[] blocks) {
        List<DanmakuView.Item> out = new ArrayList<>();
        try {
            HttpURLConnection conn = (HttpURLConnection)
                    new URL("https://api.bilibili.com/x/v1/dm/list.so?oid=" + cid).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            byte[] raw = readAll(conn.getInputStream());
            String xml = decode(raw);
            if (xml.length() < 200) {
                xml = fetchLegacy(cid);
            }
            int idx = 0;
            while (true) {
                int start = xml.indexOf("<d p=\"", idx);
                if (start < 0) break;
                int pStart = start + 6;
                int pEnd = xml.indexOf('"', pStart);
                if (pEnd < 0) break;
                String p = xml.substring(pStart, pEnd);
                int gt = xml.indexOf('>', pEnd);
                int close = xml.indexOf("</d>", gt);
                if (gt < 0 || close < 0) break;
                String text = xml.substring(gt + 1, close);
                idx = close + 4;
                if (TextUtils.isEmpty(text)) continue;
                String[] parts = p.split(",");
                if (parts.length < 4) continue;
                long timeMs = (long) (Double.parseDouble(parts[0]) * 1000);
                int color = 0xFFFFFF;
                try {
                    color = Integer.parseInt(parts[3].trim());
                } catch (Exception ignored) {
                }
                String clean = unescape(text);
                if (blocked(clean, blocks)) continue;
                int mode = 1;
                try {
                    mode = Integer.parseInt(parts[1].trim());
                } catch (Exception ignored) {
                }
                out.add(new DanmakuView.Item(timeMs, clean, 0xFF000000 | color, mode));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static String fetchLegacy(String cid) {
        try {
            HttpURLConnection conn = (HttpURLConnection)
                    new URL("https://comment.bilibili.com/" + cid + ".xml").openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            return decode(readAll(conn.getInputStream()));
        } catch (Exception e) {
            return "";
        }
    }
    static String send(Context context, String bvid, String cid, String text, long progressMs, int color, int mode, int fontSize) {
        try {
            if (!BiliAuth.isLoggedIn(context)) return "请先登录 B 站账号";
            String body = "type=1&oid=" + URLEncoder.encode(cid, "UTF-8")
                    + "&msg=" + URLEncoder.encode(text, "UTF-8")
                    + "&bvid=" + URLEncoder.encode(bvid, "UTF-8")
                    + "&progress=" + progressMs
                    + "&color=" + color + "&fontsize=" + fontSize + "&pool=0&mode=" + mode + "&plat=1"
                    + "&csrf=" + URLEncoder.encode(BiliAuth.csrf(context), "UTF-8");
            HttpURLConnection conn = (HttpURLConnection)
                    new URL("https://api.bilibili.com/x/v2/dm/post").openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", "https://www.bilibili.com/video/" + bvid);
            conn.setRequestProperty("Origin", "https://www.bilibili.com");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("Cookie", BiliAuth.cookie(context));
            conn.getOutputStream().write(body.getBytes("UTF-8"));
            String resp = new String(readAll(conn.getInputStream()), "UTF-8");
            org.json.JSONObject o = new org.json.JSONObject(resp);
            if (o.optInt("code") == 0) return null;
            return o.optString("message") + " (" + o.optInt("code") + ")";
        } catch (Exception e) {
            return e.getMessage() == null ? "发送失败" : e.getMessage();
        }
    }

    private static boolean blocked(String text, String[] blocks) {
        if (blocks == null || blocks.length == 0) return false;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        for (String b : blocks) {
            if (b != null && !b.trim().isEmpty() && lower.contains(b.trim().toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }
    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }

    private static String decode(byte[] raw) {
        // 可能是 zlib 压缩（0x78 开头），也可能是明文 XML
        if (raw.length > 2 && (raw[0] & 0xFF) == 0x78) {
            try {
                java.util.zip.Inflater inflater = new java.util.zip.Inflater();
                inflater.setInput(raw);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                while (!inflater.finished()) {
                    int n = inflater.inflate(buf);
                    if (n == 0) break;
                    out.write(buf, 0, n);
                }
                inflater.end();
                return new String(out.toByteArray(), "UTF-8");
            } catch (Exception ignored) {
            }
        }
        try {
            return new String(raw, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'");
    }
}

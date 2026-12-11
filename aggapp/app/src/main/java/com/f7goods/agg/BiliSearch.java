package com.f7goods.agg;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * B 站视频搜索：走 PiliPlus 同款路线
 * - wbi 签名（img_key/sub_key + mixinKeyEncTab + md5）
 * - PC 端请求头（search.bilibili.com 作为 referer/origin）
 * - 官方搜索接口分页，前端只做追加
 */
final class BiliSearch {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final String[] TERMS = {
            "永远的7日之都"
    };

    /**
     * 全局搜索的视频 tag 白名单：与主视频流 {@link MainActivity#isRelevantVideo}、
     * aggapp/README 的固定白名单保持一致，接受两个官方写法。
     */
    private static final String[] SEVEN_TAGS = {
            "永远的7日之都", "永远的七日之都"
    };

    private static final int[] MIXIN_TAB = {
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    };

    private static final String[] FAN_WORDS = {
            "同人", "手书", "mmd", "mad", "amv", "cos", "cosplay", "手绘", "描改",
            "翻唱", "配音", "混剪", "二创", "插画", "黏土", "live2d"
    };

    private static final String[] GAME_WORDS = {
            "实况", "攻略", "抽卡", "卡池", "强度", "版本", "更新", "活动", "玩法",
            "战斗", "剧情", "评测", "新手", "入坑", "福利", "机制", "数值", "副本",
            "养成", "阵容", "通关", "打法", "配队", "任务", "轮回", "结局"
    };

    private static String imgKey;
    private static String subKey;
    private static long keyExpire = 0L;

    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static String COOKIE = null;
    private static String LOGIN_COOKIE = null;

    static void setLoginCookie(String cookie) {
        LOGIN_COOKIE = (cookie == null || cookie.trim().isEmpty()) ? null : cookie;
    }

    /** wbi 兜底限流：5 分钟内最多 1 次（item 36 修复，避免 direct 抖动被放大成 wbi 请求） */
    private static final long WBI_FALLBACK_MIN_INTERVAL_MS = 5L * 60L * 1000L;
    private static long lastWbiFallbackAt = 0L;

    static synchronized boolean tryAcquireWbiFallback() {
        long now = System.currentTimeMillis();
        if (now - lastWbiFallbackAt < WBI_FALLBACK_MIN_INTERVAL_MS) return false;
        lastWbiFallbackAt = now;
        return true;
    }
    private static final Set<String> EMITTED = Collections.synchronizedSet(new HashSet<>());

    private BiliSearch() {
    }

    /** 每批：首批 20 条，之后 30 条 */
    static MainActivity.Result fetch(String category, boolean blockAi, int page,
                                     MainActivity.LoadToken token) throws Exception {
        final int limit = page <= 1 ? 20 : 30;
        final int safePage = Math.max(1, page);
        if (safePage <= 1) {
            // 首屏重新开始：清掉上一轮的已发集合，否则翻到第二屏时会把老结果当成“无新增”
            synchronized (EMITTED) {
                EMITTED.clear();
            }
        }
        List<MainActivity.Video> pool = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        List<Future<List<MainActivity.Video>>> futures = new ArrayList<>();
        for (final String term : TERMS) {
            futures.add(POOL.submit(() -> {
                List<MainActivity.Video> out = new ArrayList<>();
                JSONArray arr = searchPage(term, safePage, token);
                if (arr == null) return out;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    MainActivity.Video v = parseVideo(item);
                    if (v == null || v.id.isEmpty()) continue;
                    out.add(v);
                }
                return out;
            }));
        }

        int aiDropped = 0;
        Exception failure = null;
        for (Future<List<MainActivity.Video>> f : futures) {
            List<MainActivity.Video> list;
            try {
                list = f.get();
            } catch (java.util.concurrent.ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof Bili412Exception) throw (Bili412Exception) cause;
                if (cause instanceof LoadCancelledException) throw (LoadCancelledException) cause;
                failure = cause instanceof Exception ? (Exception) cause : e;
                continue;
            } catch (Exception e) {
                failure = e;
                continue;
            }
            token.check();
            for (MainActivity.Video v : list) {
                boolean fresh;
                synchronized (EMITTED) {
                    fresh = EMITTED.add(v.id);
                }
                if (!fresh) continue;
                if (!MainActivity.isRelevantVideo(v)) continue;
                // AI 过滤交给客户端 BlockRules 统一处理：这里保留完整列表，
                // 「查看已屏蔽」才能列出 AI 命中的条目和原因。
                if (!"all".equals(category) && !category.equals(v.category)) continue;
                pool.add(v);
            }
        }

        List<MainActivity.Video> items = pool.size() > limit
                ? new ArrayList<>(pool.subList(0, limit))
                : pool;
        if (items.isEmpty() && failure != null) {
            throw failure;
        }

        MainActivity.Result r = new MainActivity.Result();
        r.items = items;
        r.total = pool.size();
        r.aiDropped = aiDropped;
        // 搜索接口分页上限约 50 页；本页有结果就认为还有下一页
        r.hasMore = !pool.isEmpty() && safePage < 50;
        return r;
    }

    /**
     * 全局搜索页用：按用户输入的关键词直接搜 B 站视频，支持分页。
     *
     * <p>只复用 wbi 签名 / 请求头和单页解析，不走 {@link #fetch} 的固定关键词、
     * EMITTED 去重与 412 状态机；分页上限与接口一致（50 页）。</p>
     */
    static MainActivity.Result searchKeyword(String keyword, int page,
                                             MainActivity.LoadToken token) throws Exception {
        String kw = keyword == null ? "" : keyword.trim();
        MainActivity.Result r = new MainActivity.Result();
        if (kw.isEmpty()) return r;
        int safePage = Math.max(1, page);
        JSONArray arr = searchPage(kw, safePage, token);
        if (arr == null) return r;
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            MainActivity.Video v = parseVideo(item);
            if (v == null || v.id.isEmpty() || !seen.add(v.id)) continue;
            // 搜索接口没有 tag 参数，只能在客户端按 tag 精确过滤
            if (!hasSevenTag(v.tags)) continue;
            r.items.add(v);
        }
        r.total = r.items.size();
        // 原始条数 = 接口这一页返回的条数（过滤前），hasMore 必须按它判断：
        // 否则一页 20 条里只有 3 条命中时，会被误判成到底而少翻页。
        r.rawCount = arr.length();
        // 单页固定 20 条；不足一页或到 50 页上限就当作到底
        r.hasMore = r.rawCount >= 20 && safePage < 50;
        return r;
    }

    /**
     * tag 精确匹配：把 tag 串按逗号拆分、逐项 trim 后与白名单做 equals。
     * 不在整串上 contains，避免「永远的7日之都XX」这类误命中。
     */
    static boolean hasSevenTag(String tags) {
        if (tags == null || tags.isEmpty()) return false;
        String[] parts = tags.split(",");
        for (String part : parts) {
            String tag = part.trim();
            if (tag.isEmpty()) continue;
            for (String want : SEVEN_TAGS) {
                if (want.equals(tag)) return true;
            }
        }
        return false;
    }

    private static MainActivity.Video parseVideo(JSONObject item) {
        try {
            MainActivity.Video v = new MainActivity.Video();
            v.id = item.optString("bvid");
            v.title = clean(item.optString("title"));
            v.author = item.optString("author");
            v.mid = item.optString("mid");
            v.cover = fixUrl(item.optString("pic"));
            Object tagObj = item.opt("tag");
            if (tagObj instanceof JSONArray) {
                JSONArray tagArr = (JSONArray) tagObj;
                StringBuilder tagSb = new StringBuilder();
                for (int t = 0; t < tagArr.length(); t++) {
                    if (tagSb.length() > 0) tagSb.append(',');
                    tagSb.append(tagArr.optString(t));
                }
                v.tags = tagSb.toString();
            } else {
                v.tags = item.optString("tag");
            }
            v.typename = item.optString("typename");
            v.duration = item.optString("duration");
            v.url = "https://www.bilibili.com/video/" + v.id;
            String playStr = item.optString("play", "0");
            try {
                v.play = Integer.parseInt(playStr);
            } catch (Exception ignored) {
                v.play = 0;
            }
            long pub = item.optLong("pubdate");
            if (pub > 0) {
                v.publishedAt = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                        .format(new Date(pub * 1000L));
            } else {
                v.publishedAt = "";
            }
            v.category = classify(v.title, v.tags);
            return v;
        } catch (Exception e) {
            return null;
        }
    }

    private static String clean(String raw) {
        if (raw == null) return "";
        return raw.replace("<em class=\"keyword\">", "")
                .replace("</em>", "")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .trim();
    }

    private static String fixUrl(String url) {
        if (url == null || url.isEmpty()) return "";
        if (url.startsWith("//")) return "https:" + url;
        return url;
    }

    private static String classify(String title, String tags) {
        String blob = (title + " " + tags).toLowerCase(Locale.ROOT);
        for (String w : FAN_WORDS) {
            if (blob.contains(w)) return "fanwork";
        }
        for (String w : GAME_WORDS) {
            if (blob.contains(w)) return "game";
        }
        return "other";
    }

    // ================= 搜索 =================

    private static JSONArray searchPage(String term, int page,
                                        MainActivity.LoadToken token) throws Exception {
        ensureKeys(token);
        long wts = System.currentTimeMillis() / 1000L;
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("search_type", "video");
        params.put("keyword", term);
        params.put("page", page);
        params.put("page_size", 20);
        params.put("order", "pubdate");
        params.put("platform", "pc");
        params.put("web_location", 1430654);

        String query = sign(params, wts);
        String url = "https://api.bilibili.com/x/web-interface/wbi/search/type?" + query;
        JSONObject o = getJson(url, term, token);
        int code = o.optInt("code");
        if (code == -412) {
            throw new Bili412Exception("B 站 wbi 搜索返回 -412（风控限流）");
        }
        if (code != 0) {
            throw new Exception("search " + code + " " + o.optString("message"));
        }
        JSONObject data = o.optJSONObject("data");
        if (data != null && data.opt("v_voucher") != null) {
            throw new Bili412Exception("触发风控，请稍后再试");
        }
        return data == null ? null : data.optJSONArray("result");
    }

    private static synchronized void ensureKeys(MainActivity.LoadToken token) throws Exception {
        if (imgKey != null && System.currentTimeMillis() < keyExpire) return;
        JSONObject o = getJsonRaw("https://api.bilibili.com/x/web-interface/nav", token);
        JSONObject data = o.optJSONObject("data");
        JSONObject wbi = data == null ? null : data.optJSONObject("wbi_img");
        if (wbi == null) throw new Exception("获取 wbi key 失败");
        imgKey = keyFromUrl(wbi.optString("img_url"));
        subKey = keyFromUrl(wbi.optString("sub_url"));
        keyExpire = System.currentTimeMillis() + 20 * 60 * 1000L;
    }

    private static String keyFromUrl(String url) {
        if (url == null) return "";
        int slash = url.lastIndexOf('/');
        String name = slash >= 0 ? url.substring(slash + 1) : url;
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String mixinKey() {
        String raw = imgKey + subKey;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < MIXIN_TAB.length && i < raw.length(); i++) {
            sb.append(raw.charAt(MIXIN_TAB[i]));
        }
        String mix = sb.toString();
        return mix.length() > 32 ? mix.substring(0, 32) : mix;
    }

    static String signParams(Map<String, Object> params) throws Exception {
        return signParams(params, new MainActivity.LoadToken(0));
    }

    static String signParams(Map<String, Object> params, MainActivity.LoadToken token) throws Exception {
        ensureKeys(token);
        long wts = System.currentTimeMillis() / 1000L;
        return sign(params, wts);
    }

    private static String sign(Map<String, Object> params, long wts) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            String v = String.valueOf(params.get(k)).replaceAll("[!'()*]", "");
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(k, "UTF-8")).append('=')
                    .append(URLEncoder.encode(v, "UTF-8"));
        }
        sb.append("&wts=").append(wts);
        String wRid = md5(sb.toString() + mixinKey());
        return sb.toString() + "&w_rid=" + wRid;
    }

    private static String md5(String text) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] bytes = md.digest(text.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    // ================= 网络 =================


    private static synchronized String cookieHeader(MainActivity.LoadToken token) throws Exception {
        if (LOGIN_COOKIE != null) return LOGIN_COOKIE;
        if (COOKIE != null) return COOKIE;
        HttpURLConnection conn = (HttpURLConnection) new URL("https://www.bilibili.com/").openConnection();
        token.attach(conn);
        try {
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent", UA);
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
                if (e.getKey() == null || !"set-cookie".equalsIgnoreCase(e.getKey())) continue;
                for (String raw : e.getValue()) {
                    String pair = raw.split(";")[0];
                    if (pair.startsWith("buvid3=") || pair.startsWith("buvid4=") || pair.startsWith("b_nut=")) {
                        if (sb.length() > 0) sb.append("; ");
                        sb.append(pair);
                    }
                }
            }
            COOKIE = sb.length() > 0 ? sb.toString()
                    : "buvid3=" + UUID.randomUUID().toString().replace("-", "").toUpperCase() + "infoc";
        } catch (Exception e) {
            COOKIE = "buvid3=" + UUID.randomUUID().toString().replace("-", "").toUpperCase() + "infoc";
        } finally {
            token.detach(conn);
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
        return COOKIE;
    }

    private static JSONObject getJson(String url, String keyword,
                                      MainActivity.LoadToken token) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        token.attach(conn);
        try {
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer",
                    "https://search.bilibili.com/video?keyword=" + URLEncoder.encode(keyword, "UTF-8"));
            conn.setRequestProperty("Origin", "https://search.bilibili.com");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Cookie", cookieHeader(token));
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String body = readAll(in);
            if (code == 412) throw new Bili412Exception("B 站 wbi 搜索 HTTP 412");
            if (code >= 400) throw new HttpStatusException(code, "B 站 wbi 搜索");
            return new JSONObject(body);
        } finally {
            token.detach(conn);
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private static JSONObject getJsonRaw(String url, MainActivity.LoadToken token) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        token.attach(conn);
        try {
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
            conn.setRequestProperty("Cookie", cookieHeader(token));
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String body = readAll(in);
            if (code == 412) throw new Bili412Exception("B 站 wbi 接口 HTTP 412");
            if (code >= 400) throw new HttpStatusException(code, "B 站 wbi 接口");
            return new JSONObject(body);
        } finally {
            token.detach(conn);
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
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

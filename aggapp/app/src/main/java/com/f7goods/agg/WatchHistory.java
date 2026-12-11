package com.f7goods.agg;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 本机观看历史：打开视频详情时记录 bvid / 标题 / 封面 / 作者 / 播放位置 / 时间。
 *
 * <p>同一个 bvid 只保留一条，再次观看时更新播放位置与时间并移到最前；
 * 最多 50 条。只写本机 SharedPreferences，不上传。</p>
 */
final class WatchHistory {

    static final class Entry {
        String bvid = "";
        String title = "";
        String cover = "";
        String author = "";
        long position = 0L;
        long updatedAt = 0L;
    }

    private static final String PREF = "agg";
    private static final String KEY = "watch_history";
    private static final int MAX = 50;

    private WatchHistory() {
    }

    private static SharedPreferences sp(Context context) {
        return context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static synchronized List<Entry> load(Context context) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp(context).getString(KEY, "[]"));
            for (int i = 0; i < arr.length() && out.size() < MAX; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Entry e = new Entry();
                e.bvid = o.optString("bvid");
                if (e.bvid.isEmpty()) continue;
                e.title = o.optString("title");
                e.cover = o.optString("cover");
                e.author = o.optString("author");
                e.position = o.optLong("position");
                e.updatedAt = o.optLong("updatedAt");
                if (find(out, e.bvid) == null) out.add(e);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** 打开详情（拿到标题/封面/作者）时写入；已有同 bvid 则更新时间与位置。 */
    static synchronized void record(Context context, String bvid, String title,
                                    String cover, String author, long position) {
        if (bvid == null || bvid.trim().isEmpty()) return;
        List<Entry> list = load(context);
        Entry e = find(list, bvid);
        if (e == null) e = new Entry();
        else list.remove(e);
        e.bvid = bvid;
        e.title = clean(title);
        e.cover = clean(cover);
        e.author = clean(author);
        e.position = Math.max(0L, position);
        e.updatedAt = System.currentTimeMillis();
        list.add(0, e);
        trimAndSave(context, list);
    }

    /** 播放进度回报：只在条目已存在时更新，避免未打开详情就凭空造记录。 */
    static synchronized void updatePosition(Context context, String bvid, long position) {
        if (bvid == null || bvid.trim().isEmpty()) return;
        List<Entry> list = load(context);
        Entry e = find(list, bvid);
        if (e == null) return;
        list.remove(e);
        e.position = Math.max(0L, position);
        e.updatedAt = System.currentTimeMillis();
        list.add(0, e);
        trimAndSave(context, list);
    }

    static synchronized void remove(Context context, String bvid) {
        List<Entry> list = load(context);
        Entry e = find(list, bvid);
        if (e == null) return;
        list.remove(e);
        save(context, list);
    }

    static synchronized void clear(Context context) {
        sp(context).edit().remove(KEY).apply();
    }

    private static Entry find(List<Entry> list, String bvid) {
        for (Entry e : list) {
            if (bvid.equals(e.bvid)) return e;
        }
        return null;
    }

    private static void trimAndSave(Context context, List<Entry> list) {
        while (list.size() > MAX) list.remove(list.size() - 1);
        save(context, list);
    }

    private static void save(Context context, List<Entry> list) {
        JSONArray arr = new JSONArray();
        for (Entry e : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("bvid", e.bvid);
                o.put("title", e.title);
                o.put("cover", e.cover);
                o.put("author", e.author);
                o.put("position", e.position);
                o.put("updatedAt", e.updatedAt);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        sp(context).edit().putString(KEY, arr.toString()).apply();
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }
}

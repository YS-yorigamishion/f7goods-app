package com.f7goods.agg;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * 全局搜索的本地历史：最多 10 条，最近的排在最前，同一个词只保留一条。
 * 只写本机 SharedPreferences，不上传。
 */
final class SearchHistory {

    private static final String PREF = "agg";
    private static final String KEY = "search_history";
    private static final int MAX = 10;

    private SearchHistory() {
    }

    private static SharedPreferences sp(Context context) {
        return context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static List<String> load(Context context) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp(context).getString(KEY, "[]"));
            for (int i = 0; i < arr.length() && out.size() < MAX; i++) {
                String q = arr.optString(i, "").trim();
                if (!q.isEmpty() && !out.contains(q)) out.add(q);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** 成功发起一次搜索后写入：去重、置顶、裁剪到 10 条。 */
    static void add(Context context, String keyword) {
        String q = keyword == null ? "" : keyword.trim();
        if (q.isEmpty()) return;
        List<String> list = load(context);
        list.remove(q);
        list.add(0, q);
        while (list.size() > MAX) list.remove(list.size() - 1);
        save(context, list);
    }

    static void remove(Context context, String keyword) {
        List<String> list = load(context);
        if (list.remove(keyword)) save(context, list);
    }

    static void clear(Context context) {
        sp(context).edit().remove(KEY).apply();
    }

    private static void save(Context context, List<String> list) {
        JSONArray arr = new JSONArray();
        for (String q : list) arr.put(q);
        sp(context).edit().putString(KEY, arr.toString()).apply();
    }
}

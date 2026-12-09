package com.f7goods.agg;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * 视频列表本地缓存：断网/接口失败时兜底，避免白屏。
 */
final class VideoCache {

    private static final String FILE = "bili_cache.json";
    private static final int MAX_ITEMS = 800;

    private VideoCache() {
    }

    static void save(Context ctx, List<MainActivity.Video> videos) {
        if (videos == null || videos.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray();
            int limit = Math.min(videos.size(), MAX_ITEMS);
            for (int i = 0; i < limit; i++) {
                arr.put(videos.get(i).toJson());
            }
            JSONObject root = new JSONObject();
            root.put("savedAt", System.currentTimeMillis());
            root.put("items", arr);
            File f = new File(ctx.getFilesDir(), FILE);
            try (OutputStreamWriter w = new OutputStreamWriter(
                    new FileOutputStream(f), "UTF-8")) {
                w.write(root.toString());
            }
        } catch (Exception ignored) {
        }
    }

    static long savedAt(Context ctx) {
        try {
            JSONObject root = read(ctx);
            return root == null ? 0 : root.optLong("savedAt");
        } catch (Exception e) {
            return 0;
        }
    }

    static List<MainActivity.Video> load(Context ctx) {
        List<MainActivity.Video> out = new ArrayList<>();
        try {
            JSONObject root = read(ctx);
            if (root == null) return out;
            JSONArray arr = root.optJSONArray("items");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                MainActivity.Video v = MainActivity.Video.fromJson(o);
                if (v != null && v.id != null) out.add(v);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static JSONObject read(Context ctx) {
        try {
            File f = new File(ctx.getFilesDir(), FILE);
            if (!f.exists()) return null;
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                return new JSONObject(sb.toString());
            }
        } catch (Exception e) {
            return null;
        }
    }
}

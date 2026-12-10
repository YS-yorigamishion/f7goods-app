package com.f7goods.agg;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * 收藏导出 / 导入：只处理本机收藏（SharedPreferences），不碰 B 站账号收藏夹。
 * 文件格式：
 * {"version":1,"exportedAt":"...","appVersion":"2.12.0","items":[{...Video...}]}
 */
final class FavoritesIO {

    static final int VERSION = 1;

    interface ImportCallback {
        /** imported：新增条数；skipped：重复或无效而跳过的条数；error 为 null 表示成功 */
        void onImported(int imported, int skipped, String error);
    }

    static final class ExportResult {
        final int count;
        final String error;

        ExportResult(int count, String error) {
            this.count = count;
            this.error = error;
        }
    }

    private FavoritesIO() {
    }

    static String suggestedFileName() {
        return "f7goods-favorites-"
                + new SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(new Date()) + ".json";
    }

    static ExportResult exportTo(Context context, Uri uri) {
        try {
            List<MainActivity.Video> favorites = MainActivity.Prefs.loadFavorites(context);
            JSONObject root = new JSONObject();
            root.put("version", VERSION);
            root.put("exportedAt", isoNow());
            root.put("appVersion", appVersion(context));
            JSONArray items = new JSONArray();
            for (MainActivity.Video v : favorites) items.put(v.toJson());
            root.put("items", items);

            try (OutputStream out = context.getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new Exception("无法写入所选文件");
                out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            return new ExportResult(favorites.size(), null);
        } catch (Exception e) {
            return new ExportResult(0, describe(e));
        }
    }

    static void importFrom(Context context, Uri uri, ImportCallback callback) {
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            int imported = 0;
            int skipped = 0;
            String error = null;
            try {
                String text = readAll(app, uri);
                if (text.startsWith("\uFEFF")) text = text.substring(1);
                JSONObject root = new JSONObject(text);

                int version = root.optInt("version", -1);
                JSONArray items = root.optJSONArray("items");
                if (version != VERSION) {
                    error = "不支持的文件版本（version=" + version + "），请使用本应用导出的文件。";
                } else if (items == null) {
                    error = "文件缺少 items 收藏列表，不是有效的收藏文件。";
                } else {
                    List<MainActivity.Video> merged =
                            new ArrayList<>(MainActivity.Prefs.loadFavorites(app));
                    Set<String> ids = new HashSet<>();
                    for (MainActivity.Video v : merged) {
                        if (v.id != null && !v.id.isEmpty()) ids.add(v.id);
                    }
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject o = items.optJSONObject(i);
                        if (o == null) {
                            skipped++;
                            continue;
                        }
                        String id = o.optString("id", "").trim();
                        String title = o.optString("title", "").trim();
                        if (id.isEmpty() || title.isEmpty()) {
                            skipped++;
                            continue;
                        }
                        if (!ids.add(id)) {
                            skipped++;
                            continue;
                        }
                        MainActivity.Video v = MainActivity.Video.fromJson(o);
                        v.id = id;
                        merged.add(v);
                        imported++;
                    }
                    MainActivity.Prefs.saveFavorites(app, merged);
                }
            } catch (Exception e) {
                error = "文件不是有效的收藏 JSON。";
            }

            final int doneImported = imported;
            final int doneSkipped = skipped;
            final String doneError = error;
            new Handler(Looper.getMainLooper()).post(
                    () -> callback.onImported(doneImported, doneSkipped, doneError));
        }, "favorites-import").start();
    }

    private static String readAll(Context context, Uri uri) throws Exception {
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("无法读取所选文件");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static String appVersion(Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String isoNow() {
        SimpleDateFormat format = new SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date());
    }

    private static String describe(Exception e) {
        String message = e.getMessage();
        return message == null || message.trim().isEmpty()
                ? e.getClass().getSimpleName() : message;
    }
}

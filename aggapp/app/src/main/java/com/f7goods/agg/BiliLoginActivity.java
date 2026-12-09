package com.f7goods.agg;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * B 站扫码登录。二维码在客户端生成，轮询通行证接口拿 cookie。
 */
public class BiliLoginActivity extends ComponentActivity {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private ImageView qrView;
    private TextView statusView;
    private TextView tipView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String qrcodeKey;
    private boolean polling = true;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!polling || qrcodeKey == null) return;
            new Thread(BiliLoginActivity.this::pollOnce, "bili-qr-poll").start();
            handler.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        requestQrCode();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(getColor(R.color.ink));
        back.setPadding(dp(14), 0, dp(10), 0);
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = new TextView(this);
        title.setText("B 站登录");
        title.setTextSize(15f);
        title.setTextColor(getColor(R.color.ink));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackgroundResource(R.drawable.card_bg);
        card.setPadding(dp(20), dp(20), dp(20), dp(20));

        qrView = new ImageView(this);
        card.addView(qrView, new LinearLayout.LayoutParams(dp(220), dp(220)));

        statusView = new TextView(this);
        statusView.setText("正在获取二维码…");
        statusView.setTextSize(13f);
        statusView.setTextColor(getColor(R.color.muted));
        statusView.setPadding(0, dp(14), 0, 0);
        card.addView(statusView);

        tipView = new TextView(this);
        tipView.setText("用 B 站 App 扫码登录，登录后可发评论、发弹幕");
        tipView.setTextSize(12f);
        tipView.setTextColor(getColor(R.color.muted));
        tipView.setGravity(Gravity.CENTER);
        tipView.setPadding(0, dp(8), 0, 0);
        card.addView(tipView);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(dp(24), dp(28), dp(24), 0);
        root.addView(card, cardLp);

        TextView refresh = new TextView(this);
        refresh.setText("刷新二维码");
        refresh.setTextSize(13f);
        refresh.setTextColor(getColor(R.color.accent));
        refresh.setGravity(Gravity.CENTER);
        refresh.setPadding(0, dp(18), 0, dp(18));
        refresh.setOnClickListener(v -> requestQrCode());
        root.addView(refresh, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private void requestQrCode() {
        statusView.setText("正在获取二维码…");
        new Thread(() -> {
            try {
                JSONObject o = getJson(
                        "https://passport.bilibili.com/x/passport-login/web/qrcode/generate");
                final JSONObject data = o.optJSONObject("data");
                if (o.optInt("code") != 0 || data == null) {
                    throw new Exception("generate " + o.optInt("code"));
                }
                final String url = data.optString("url");
                qrcodeKey = data.optString("qrcode_key");
                final Bitmap bitmap = encodeQr(url);
                runOnUiThread(() -> {
                    qrView.setImageBitmap(bitmap);
                    statusView.setText("等待扫码");
                    polling = true;
                    handler.removeCallbacks(pollTask);
                    handler.postDelayed(pollTask, 1500);
                });
            } catch (final Exception e) {
                runOnUiThread(() -> statusView.setText("二维码获取失败：" + e.getMessage()));
            }
        }, "bili-qr").start();
    }

    private void pollOnce() {
        final String key = qrcodeKey;
        if (key == null) return;
        try {
            HttpURLConnection conn = open(
                    "https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=" + key);
            int httpCode = conn.getResponseCode();
            InputStream in = httpCode >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String body = readAll(in);
            Map<String, List<String>> headers = conn.getHeaderFields();
            JSONObject o = new JSONObject(body);
            JSONObject data = o.optJSONObject("data");
            int code = data == null ? -1 : data.optInt("code");
            if (code == 0) {
                polling = false;
                handler.removeCallbacks(pollTask);
                saveCookies(headers, data.optString("refresh_token"));
            } else if (code == 86090) {
                runOnUiThread(() -> statusView.setText("已扫码，请在手机上确认"));
            } else if (code == 86038) {
                polling = false;
                handler.removeCallbacks(pollTask);
                runOnUiThread(() -> statusView.setText("二维码已失效，请刷新"));
            }
        } catch (Exception ignored) {
        }
    }

    private void saveCookies(Map<String, List<String>> headers, String refreshToken) {
        String sessData = "";
        String csrf = "";
        String uid = "";
        StringBuilder cookie = new StringBuilder();
        if (headers != null) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() == null) continue;
                if (!"set-cookie".equalsIgnoreCase(entry.getKey())) continue;
                for (String raw : entry.getValue()) {
                    String pair = raw.split(";")[0];
                    int eq = pair.indexOf('=');
                    if (eq <= 0) continue;
                    String name = pair.substring(0, eq).trim();
                    String value = pair.substring(eq + 1).trim();
                    if (cookie.length() > 0) cookie.append("; ");
                    cookie.append(name).append('=').append(value);
                    if ("SESSDATA".equals(name)) sessData = value;
                    if ("bili_jct".equals(name)) csrf = value;
                    if ("DedeUserID".equals(name)) uid = value;
                }
            }
        }
        if (sessData.isEmpty()) {
            runOnUiThread(() -> statusView.setText("登录失败：未拿到登录凭据"));
            return;
        }
        BiliAuth.save(this, cookie.toString(), sessData, csrf, uid, "");
        fetchUserName();
        runOnUiThread(() -> {
            Toast.makeText(this, "登录成功", Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
            finish();
        });
    }

    private void fetchUserName() {
        try {
            JSONObject nav = getJson("https://api.bilibili.com/x/web-interface/nav");
            JSONObject data = nav.optJSONObject("data");
            if (data != null && data.optBoolean("isLogin")) {
                String uname = data.optString("uname");
                BiliAuth.save(this, BiliAuth.cookie(this), BiliAuth.sessData(this),
                        BiliAuth.csrf(this), BiliAuth.uid(this), uname);
            }
        } catch (Exception ignored) {
        }
    }

    private Bitmap encodeQr(String content) throws Exception {
        Map<EncodeHintType, Object> hints = new HashMap<>();
        hints.put(EncodeHintType.MARGIN, 1);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 480, 480, hints);
        int w = matrix.getWidth();
        int h = matrix.getHeight();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
            }
        }
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h);
        return bitmap;
    }

    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(12000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Referer", "https://www.bilibili.com/");
        conn.setRequestProperty("Origin", "https://www.bilibili.com");
        return conn;
    }

    private JSONObject getJson(String url) throws Exception {
        HttpURLConnection conn = open(url);
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        return new JSONObject(readAll(in));
    }

    private String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        polling = false;
        handler.removeCallbacksAndMessages(null);
    }
}

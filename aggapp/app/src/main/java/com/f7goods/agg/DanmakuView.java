package com.f7goods.agg;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 简易弹幕层：右→左滚动，固定轨道，随时间轴绘制。
 */
class DanmakuView extends View {

    static class Item {
        final long timeMs;
        final String text;
        final int color;
        final int mode;

        Item(long timeMs, String text, int color) {
            this(timeMs, text, color, 1);
        }

        Item(long timeMs, String text, int color, int mode) {
            this.timeMs = timeMs;
            this.text = text;
            this.color = color;
            this.mode = mode;
        }
    }

    private static final int TRACK_COUNT = 8;
    private static final long DURATION_MS = 8000L;

    private final List<Item> items = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

    private long positionMs = 0L;
    private float speed = 1f;
    private boolean enabled = true;
    private float alphaScale = 1f;
    private float sizeScale = 1f;
    private float speedScale = 1f;

    public DanmakuView(Context context) {
        this(context, null);
    }

    public DanmakuView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        paint.setFakeBoldText(true);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(4f);
        stroke.setColor(Color.argb(160, 0, 0, 0));
        stroke.setFakeBoldText(true);
    }

    void setData(List<Item> data) {
        items.clear();
        items.addAll(data);
        Collections.sort(items, Comparator.comparingLong(i -> i.timeMs));
        invalidate();
    }

    void setPosition(long ms) {
        positionMs = ms;
    }

    void setSpeed(float s) {
        speed = s <= 0 ? 1f : s;
    }

    void setAlphaScale(float a) {
        alphaScale = Math.max(0.2f, Math.min(1f, a));
    }

    void setSizeScale(float s) {
        sizeScale = Math.max(0.6f, Math.min(1.6f, s));
    }

    void setSpeedScale(float s) {
        speedScale = Math.max(0.5f, Math.min(2f, s));
    }

    void setDanmakuEnabled(boolean on) {
        enabled = on;
        invalidate();
    }

    int itemCount() {
        return items.size();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!enabled || items.isEmpty()) return;

        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        float textSize = Math.max(18f, height * 0.045f) * sizeScale;
        paint.setTextSize(textSize);
        stroke.setTextSize(textSize);
        float trackHeight = textSize * 1.45f;
        int maxTracks = Math.min(TRACK_COUNT, (int) (height * 0.6f / trackHeight));

        long windowStart = positionMs - (long) (DURATION_MS * speedScale);
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.timeMs < windowStart) continue;
            if (it.timeMs > positionMs) break;
            long elapsed = positionMs - it.timeMs;
            if (elapsed < 0 || elapsed > DURATION_MS * speedScale) continue;

            float textWidth = paint.measureText(it.text);
            float x;
            float y;
            int alpha;
            if (it.mode >= 4) {
                if (elapsed > 4000L) continue;
                x = (width - textWidth) / 2f;
                y = it.mode == 4 ? height - textSize * 1.8f : textSize + trackHeight;
                alpha = (int) (255 * alphaScale);
            } else {
                float progress = elapsed / (float) (DURATION_MS * speedScale);
                x = width - progress * (width + textWidth);
                int track = Math.abs(it.text.hashCode()) % Math.max(1, maxTracks);
                y = textSize + track * trackHeight;
                alpha = (int) (255 * alphaScale
                        * (1f - Math.max(0f, progress - 0.85f) / 0.15f));
            }
            stroke.setAlpha(Math.max(0, Math.min(160, alpha * 160 / 255)));
            paint.setColor(it.color);
            paint.setAlpha(Math.max(0, Math.min(255, alpha)));
            canvas.drawText(it.text, x, y, stroke);
            canvas.drawText(it.text, x, y, paint);
        }
        if (speed > 0) postInvalidateOnAnimation();
    }
}

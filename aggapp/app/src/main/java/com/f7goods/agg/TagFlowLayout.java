package com.f7goods.agg;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * 极简流式布局：标签 chip 按行自动换行。
 * 不引入额外依赖，避免为一个标签行改变构建配置。
 */
public class TagFlowLayout extends ViewGroup {

    private final int hGap;
    private final int vGap;

    public TagFlowLayout(Context context) {
        this(context, null);
    }

    public TagFlowLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        float density = context.getResources().getDisplayMetrics().density;
        hGap = Math.round(6 * density);
        vGap = Math.round(5 * density);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        int lineWidth = 0;
        int lineHeight = 0;
        int totalHeight = 0;
        int maxLineWidth = 0;

        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            measureChild(child, MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (lineWidth > 0 && lineWidth + hGap + cw > available) {
                totalHeight += lineHeight + vGap;
                lineWidth = 0;
                lineHeight = 0;
            }
            lineWidth += (lineWidth > 0 ? hGap : 0) + cw;
            lineHeight = Math.max(lineHeight, ch);
            maxLineWidth = Math.max(maxLineWidth, lineWidth);
        }
        totalHeight += lineHeight;
        int height = totalHeight + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(
                resolveSize(maxLineWidth + getPaddingLeft() + getPaddingRight(), widthMeasureSpec),
                resolveSize(height, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int available = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        int x = getPaddingLeft();
        int y = getPaddingTop();
        int lineHeight = 0;

        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (x > getPaddingLeft() && x + cw > getPaddingLeft() + available) {
                x = getPaddingLeft();
                y += lineHeight + vGap;
                lineHeight = 0;
            }
            child.layout(x, y, x + cw, y + ch);
            x += cw + hGap;
            lineHeight = Math.max(lineHeight, ch);
        }
    }
}

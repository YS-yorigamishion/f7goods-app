package com.f7goods.agg;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Switch;
import android.widget.TextView;

/**
 * 「和纸册页」视觉工具：字号 / 间距 / 衬线 / 系统栏 / 开关配色。
 * 只做视觉，不涉及业务状态。
 */
final class Washi {

    private Washi() {
    }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** 页名、组名、弹层名用系统衬线；其余一律无衬线。 */
    static void serif(TextView view, boolean bold) {
        view.setTypeface(Typeface.create(Typeface.SERIF,
                bold ? Typeface.BOLD : Typeface.NORMAL));
    }

    /** 「UP · 作者」：前缀次墨，作者名墨色 500。 */
    static CharSequence authorLine(Context context, String author) {
        String name = author == null ? "" : author.trim();
        SpannableString text = new SpannableString("UP · " + name);
        text.setSpan(new ForegroundColorSpan(context.getColor(R.color.muted)),
                0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(context.getColor(R.color.ink)),
                4, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new TypefaceSpan("sans-serif-medium"),
                4, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    /** 开关：轨道选中朱色，未选中线色；滑块纸色。 */
    static void styleSwitch(Switch sw) {
        int off = sw.getContext().getColor(R.color.line);
        int on = sw.getContext().getColor(R.color.accent);
        sw.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{on, off}));
        sw.setThumbTintList(new ColorStateList(
                new int[][]{{}},
                new int[]{sw.getContext().getColor(R.color.card)}));
        sw.setShowText(false);
        sw.setMinWidth(Washi.dp(sw.getContext(), 40));
        sw.setMinHeight(Washi.dp(sw.getContext(), 22));
    }

    /** 原生页跟随系统深色：状态栏 / 导航栏与纸同色，图标按夜间转浅。 */
    static void applySystemBars(Activity activity) {
        Window window = activity.getWindow();
        if (window == null) return;
        boolean night = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        window.setStatusBarColor(activity.getColor(R.color.paper));
        window.setNavigationBarColor(activity.getColor(R.color.paper));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(night ? 0 : mask, mask);
            }
        } else {
            View decor = window.getDecorView();
            int flags = decor.getSystemUiVisibility();
            int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility(night ? (flags & ~light) : (flags | light));
        }
    }

    /** 底栏底：纸色 + 顶部 1dp 装订线；用代码取色，切换深浅色后立即生效。 */
    static Drawable tabbarBackground(Context context) {
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(context.getColor(R.color.paper));
        GradientDrawable line = new GradientDrawable();
        line.setColor(context.getColor(R.color.line));
        LayerDrawable background = new LayerDrawable(new Drawable[]{fill, line});
        background.setLayerHeight(1, dp(context, 1));
        background.setLayerGravity(1, Gravity.TOP);
        return background;
    }

    /** 底栏选中指示：12×2 朱色短印，距底 9dp。 */
    static Drawable tabUnderline(Context context) {
        GradientDrawable dot = new GradientDrawable();
        dot.setColor(context.getColor(R.color.accent));
        dot.setCornerRadius(dp(context, 1));
        LayerDrawable background = new LayerDrawable(new Drawable[]{dot});
        background.setLayerSize(0, dp(context, 12), dp(context, 2));
        background.setLayerGravity(0, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        background.setLayerInsetBottom(0, dp(context, 9));
        return background;
    }

    static TextView text(Context context, String content, float sp, int color) {
        TextView view = new TextView(context);
        view.setText(content);
        view.setTextSize(sp);
        view.setTextColor(color);
        return view;
    }
}

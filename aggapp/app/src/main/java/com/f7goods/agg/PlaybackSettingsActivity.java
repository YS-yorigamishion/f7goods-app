package com.f7goods.agg;

import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;

/**
 * 播放设置（2.13.0 B 批）：默认清晰度 / 弹幕默认开关 / 记住播放进度。
 *
 * <p>只读写 {@link PlaybackPrefs}，不改 412 状态机与加载逻辑；退出页面即生效，
 * 下一次进入视频详情页时读取。后台播放 / 画中画当前播放器不支持（onStop 会暂停），
 * 因此这里只说明现状，不放空开关。</p>
 */
public class PlaybackSettingsActivity extends ComponentActivity {

    private TextView qualityValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Washi.applySystemBars(this);
        getWindow().getDecorView().post(() -> {
            Washi.applySystemBars(this);
            buildUi();
        });
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.paper));
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(getColor(R.color.paper));
        bar.setPadding(dp(6), 0, dp(16), 0);

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(getColor(R.color.ink));
        back.setPadding(dp(12), 0, dp(10), 0);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        bar.addView(back);

        TextView title = new TextView(this);
        title.setText("播放设置");
        title.setTextSize(17f);
        Washi.serif(title, true);
        title.setTextColor(getColor(R.color.ink));
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(6), dp(16), dp(24));
        scroll.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        sectionLabel(box, "画质");
        LinearLayout qualityCard = card();
        qualityCard.addView(valueRow("默认清晰度",
                PlaybackPrefs.defaultQualityLabel(this), this::showQualityDialog));
        box.addView(qualityCard);
        box.addView(hintText("只列播放器实际支持的档位；视频没有所选清晰度时会自动降到最接近的可用档位。"
                + "选「跟随视频」则沿用该视频上次播放时选的清晰度。"));

        sectionLabel(box, "播放");
        LinearLayout playCard = card();
        playCard.addView(switchRow("默认开启弹幕", PlaybackPrefs.danmakuOn(this), (button, checked) -> {
            PlaybackPrefs.setDanmakuOn(this, checked);
            Toast.makeText(this, checked ? "下次播放默认显示弹幕" : "下次播放默认关闭弹幕",
                    Toast.LENGTH_SHORT).show();
        }));
        playCard.addView(divider());
        playCard.addView(switchRow("记住播放进度", PlaybackPrefs.rememberPosition(this),
                (button, checked) -> {
                    PlaybackPrefs.setRememberPosition(this, checked);
                    Toast.makeText(this, checked
                                    ? "已开启，下次从上次位置继续"
                                    : "已关闭，已清除本机播放进度，下次从头播放",
                            Toast.LENGTH_SHORT).show();
                }));
        box.addView(playCard);
        box.addView(hintText("关闭「记住播放进度」后不再读取、也不再保存播放位置；"
                + "之前记录的进度会一并清除。"));

        sectionLabel(box, "后台播放 / 画中画");
        LinearLayout bgCard = card();
        bgCard.addView(valueRow("后台播放 / 画中画", "暂不支持", null));
        box.addView(bgCard);
        box.addView(hintText("当前播放器只在视频详情页内播放，离开页面会暂停；"
                + "没有可用的后台播放或画中画能力，所以不提供空开关。"));

        setContentView(root);
    }

    private void showQualityDialog() {
        final int[] qns = {PlaybackPrefs.QN_FOLLOW, PlaybackPrefs.QN_1080,
                PlaybackPrefs.QN_720, PlaybackPrefs.QN_480};
        final String[] labels = {"跟随视频", "1080P", "720P", "480P"};
        int current = 0;
        int saved = PlaybackPrefs.defaultQuality(this);
        for (int i = 0; i < qns.length; i++) {
            if (qns[i] == saved) {
                current = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("默认清晰度")
                .setSingleChoiceItems(labels, current, (dialog, which) -> {
                    PlaybackPrefs.setDefaultQuality(this, qns[which]);
                    updateQualityValue();
                    dialog.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateQualityValue() {
        if (qualityValue != null) {
            qualityValue.setText(PlaybackPrefs.defaultQualityLabel(this));
        }
    }

    private void sectionLabel(LinearLayout parent, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, 0);
        View tick = new View(this);
        tick.setBackgroundColor(getColor(R.color.accent));
        LinearLayout.LayoutParams tickLp = new LinearLayout.LayoutParams(dp(2), dp(9));
        tickLp.rightMargin = dp(7);
        row.addView(tick, tickLp);
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(12.5f);
        Washi.serif(label, true);
        label.setLetterSpacing(0.05f);
        label.setTextColor(getColor(R.color.ink));
        row.addView(label);
        parent.addView(row);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.row_bottom_line);
        card.setPadding(0, 0, 0, 0);
        return card;
    }

    private View valueRow(String label, String value, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        TextView name = new TextView(this);
        name.setText(label);
        name.setTextSize(13.5f);
        name.setTextColor(getColor(R.color.ink));
        row.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView status = new TextView(this);
        status.setText(value);
        status.setTextSize(11.5f);
        status.setTextColor(onClick == null ? getColor(R.color.muted) : getColor(R.color.accent));
        row.addView(status);
        if ("默认清晰度".equals(label)) qualityValue = status;

        if (onClick != null) {
            row.setOnClickListener(v -> onClick.run());
        }
        return row;
    }

    private View switchRow(String text, boolean checked,
                           android.widget.CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(13.5f);
        label.setTextColor(getColor(R.color.ink));
        row.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        Washi.styleSwitch(sw);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        return row;
    }

    private View divider() {
        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.line));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        line.setLayoutParams(lp);
        return line;
    }

    private TextView hintText(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(11f);
        view.setTextColor(getColor(R.color.muted));
        view.setLineSpacing(dp(2), 1f);
        view.setPadding(0, dp(6), 0, 0);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

package com.f7goods.agg;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * B 站视频详情页：播放（倍速/画质/全屏）+ 简介 + 弹幕 + 评论。
 */
public class BiliVideoDetailActivity extends ComponentActivity {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private String bvid;
    private long aid;
    private String cid = "";

    private FrameLayout root;
    private ScrollView scroll;
    private LinearLayout body;
    private LinearLayout topBar;
    private LinearLayout inputBar;
    private FrameLayout playerBox;
    private FrameLayout fullscreenHost;
    private PlayerView playerView;
    private DanmakuView danmakuView;
    private ExoPlayer player;

    private TextView titleView;
    private TextView metaView;
    private android.widget.ImageView ownerAvatar;
    private LinearLayout actionRow;
    private TextView likeBtn;
    private TextView coinBtn;
    private TextView favBtn;
    private TextView followBtn;
    private long ownerMid = 0;
    private String ownerName = "";
    private long favFolderId = 0;
    private long likeCount = 0;
    private long coinCount = 0;
    private long favCount = 0;
    private BiliAction.Relation relation;
    private TextView descView;
    private TextView expandView;
    private TextView playPause;
    private TextView timeText;
    private TextView speedBtn;
    private TextView qualityBtn;
    private TextView danmakuBtn;
    private TextView fullscreenBtn;
    private TextView danmakuTip;
    private SeekBar seekBar;

    private LinearLayout commentsBox;
    private TextView commentsStatus;
    private TextView loadMoreView;
    private LinearLayout detailErrorBox;
    private EditText input;
    private TextView sendBtn;

    private boolean descExpanded = false;
    private long nextCursor = 0;
    private boolean commentsEnded = false;
    private boolean loadingComments = false;
    private long replyRoot = 0;
    private long replyParent = 0;
    private String replyName = "";

    private boolean fullscreen = false;
    private float speed = 1f;
    private int qn = 80;
    private boolean danmakuOn = true;
    private long pendingSeek = -1;
    private PlayInfo playInfo;
    private String coverUrl = "";
    private String videoTitle = "";
    private LinearLayout relatedBox;
    private final java.util.List<String[]> relatedList = new ArrayList<>();
    private int detailSeq = 0;
    private boolean autoPlayNext = true;
    private LinearLayout controls;
    private TextView hintView;
    private boolean controlsVisible = true;
    private boolean fastForwarding = false;
    private float downX = 0f;
    private long downTime = 0L;
    private long lastTapTime = 0L;
    private boolean seeking = false;
    private float downY = 0f;
    private long seekStartPos = 0L;
    private long seekTargetPos = 0L;
    private int gestureMode = 0;
    private float startVolumeRatio = 0f;
    private float startBrightness = 0.5f;
    private android.media.AudioManager audioManager;

    static class PlayInfo {
        String videoUrl;
        String audioUrl;
        int qn;
        final LinkedHashMap<Integer, String> qualityMap = new LinkedHashMap<>();
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int tickCount = 0;
    private final Runnable progressTask = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            tickCount++;
            if (tickCount % 16 == 0 && player != null) {
                long position = player.getCurrentPosition();
                PlaybackPrefs.savePosition(BiliVideoDetailActivity.this, bvid, position);
                if (player.isPlaying()) {
                    WatchHistory.updatePosition(BiliVideoDetailActivity.this, bvid, position);
                }
            }
            handler.postDelayed(this, 300);
        }
    };

    private ActivityResultLauncher<Intent> loginLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        bvid = getIntent().getStringExtra("bvid");
        String preTitle = getIntent().getStringExtra("title");
        if (TextUtils.isEmpty(bvid)) {
            finish();
            return;
        }
        audioManager = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        qn = PlaybackPrefs.qualityForPlayback(this, bvid, qn);
        speed = PlaybackPrefs.speed(this, bvid, speed);
        danmakuOn = PlaybackPrefs.danmakuOn(this);
        loginLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> refreshInputHint());
        buildUi(preTitle);
        loadDetail();
        handler.postDelayed(progressTask, 400);
    }

    // ================= UI =================

    private void buildUi(String preTitle) {
        root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.paper));

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, statusBarHeight() + dp(52), 0, 0);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, dp(64));
        scroll.addView(body);

        playerBox = new FrameLayout(this);
        playerBox.setBackgroundColor(Color.BLACK);
        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerBox.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        danmakuView = new DanmakuView(this);
        danmakuView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        playerBox.addView(danmakuView);

        danmakuTip = new TextView(this);
        danmakuTip.setText("弹幕加载中…");
        danmakuTip.setTextSize(11f);
        danmakuTip.setTextColor(Color.WHITE);
        danmakuTip.setPadding(dp(10), dp(6), dp(10), dp(6));
        FrameLayout.LayoutParams tipLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.gravity = Gravity.TOP | Gravity.START;
        playerBox.addView(danmakuTip, tipLp);

        // 自定义控制条
        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setBackgroundColor(0xCC000000);
        controls.setPadding(dp(8), dp(6), dp(8), dp(6));

        playPause = new TextView(this);
        playPause.setTextSize(15f);
        playPause.setTextColor(Color.WHITE);
        playPause.setPadding(dp(8), dp(6), dp(8), dp(6));
        playPause.setText("⏸");
        playPause.setOnClickListener(v -> togglePlay());
        controls.addView(playPause);

        timeText = new TextView(this);
        timeText.setTextSize(11f);
        timeText.setTextColor(Color.WHITE);
        timeText.setText("0:00 / 0:00");
        controls.addView(timeText);

        seekBar = new SeekBar(this);
        controls.addView(seekBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        speedBtn = miniButton("倍速");
        speedBtn.setOnClickListener(v -> showSpeedMenu());
        controls.addView(speedBtn);

        qualityBtn = miniButton("画质");
        qualityBtn.setOnClickListener(v -> showQualityMenu());
        controls.addView(qualityBtn);

        danmakuBtn = miniButton("弹幕");
        danmakuBtn.setOnClickListener(v -> toggleDanmaku());
        danmakuBtn.setOnLongClickListener(v -> {
            showDanmakuInput();
            return true;
        });
        controls.addView(danmakuBtn);

        fullscreenBtn = miniButton("全屏");
        fullscreenBtn.setOnClickListener(v -> toggleFullscreen());
        controls.addView(fullscreenBtn);

        hintView = new TextView(this);
        hintView.setTextSize(14f);
        hintView.setTextColor(Color.WHITE);
        hintView.setGravity(Gravity.CENTER);
        hintView.setBackgroundColor(0x88000000);
        hintView.setPadding(dp(18), dp(8), dp(18), dp(8));
        hintView.setVisibility(View.GONE);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.gravity = Gravity.CENTER;
        playerBox.addView(hintView, hintLp);

        View gestureLayer = new View(this);
        gestureLayer.setOnTouchListener((v, event) -> onPlayerTouch(event));
        playerBox.addView(gestureLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams ctrlLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctrlLp.gravity = Gravity.BOTTOM;
        playerBox.addView(controls, ctrlLp);

        body.addView(playerBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, playerHeight()));

        // 统一错误视图：详情 / 起播失败时显示一句话 + 原因 + 重试 + 可折叠诊断信息
        detailErrorBox = new LinearLayout(this);
        detailErrorBox.setOrientation(LinearLayout.VERTICAL);
        detailErrorBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams detailErrorLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        detailErrorLp.setMargins(dp(16), dp(10), dp(16), 0);
        body.addView(detailErrorBox, detailErrorLp);

        titleView = new TextView(this);
        titleView.setText(preTitle == null ? "" : preTitle);
        titleView.setTextSize(17f);
        titleView.setTextColor(getColor(R.color.ink));
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.setMargins(dp(16), dp(14), dp(16), dp(6));
        body.addView(titleView, titleLp);

        LinearLayout ownerRow = new LinearLayout(this);
        ownerRow.setOrientation(LinearLayout.HORIZONTAL);
        ownerRow.setGravity(Gravity.CENTER_VERTICAL);
        ownerAvatar = buildAvatar(36);
        ownerRow.addView(ownerAvatar, new LinearLayout.LayoutParams(dp(36), dp(36)));

        metaView = new TextView(this);
        metaView.setTextSize(12f);
        metaView.setTextColor(getColor(R.color.muted));
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        metaLp.leftMargin = dp(10);
        ownerRow.addView(metaView, metaLp);

        LinearLayout.LayoutParams ownerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ownerLp.setMargins(dp(16), 0, dp(16), dp(10));
        body.addView(ownerRow, ownerLp);

        actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        likeBtn = actionChip("点赞");
        coinBtn = actionChip("投币");
        favBtn = actionChip("收藏");
        followBtn = actionChip("关注");
        likeBtn.setOnClickListener(v -> doLike());
        coinBtn.setOnClickListener(v -> doCoin());
        favBtn.setOnClickListener(v -> doFavorite());
        followBtn.setOnClickListener(v -> doFollow());
        actionRow.addView(likeBtn);
        actionRow.addView(coinBtn);
        actionRow.addView(favBtn);
        actionRow.addView(followBtn);
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionLp.setMargins(dp(16), 0, dp(16), dp(12));
        body.addView(actionRow, actionLp);

        LinearLayout descCard = new LinearLayout(this);
        descCard.setOrientation(LinearLayout.VERTICAL);
        descCard.setBackgroundResource(R.drawable.card_bg);
        descCard.setPadding(dp(14), dp(12), dp(14), dp(6));

        descView = new TextView(this);
        descView.setTextSize(13f);
        descView.setTextColor(getColor(R.color.ink));
        descView.setLineSpacing(dp(4), 1f);
        descView.setMaxLines(4);
        descView.setEllipsize(TextUtils.TruncateAt.END);
        descCard.addView(descView);

        expandView = new TextView(this);
        expandView.setText("展开");
        expandView.setTextSize(12f);
        expandView.setTextColor(getColor(R.color.accent));
        expandView.setPadding(0, dp(6), 0, dp(6));
        expandView.setOnClickListener(v -> {
            descExpanded = !descExpanded;
            descView.setMaxLines(descExpanded ? Integer.MAX_VALUE : 4);
            descView.setEllipsize(descExpanded ? null : TextUtils.TruncateAt.END);
            expandView.setText(descExpanded ? "收起" : "展开");
        });
        expandView.setVisibility(View.GONE);
        descCard.addView(expandView);

        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.setMargins(dp(16), 0, dp(16), dp(14));
        body.addView(descCard, descLp);

        TextView commentTitle = new TextView(this);
        commentTitle.setText("评论");
        commentTitle.setTextSize(14f);
        commentTitle.setTextColor(getColor(R.color.ink));
        commentTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams ctLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctLp.setMargins(dp(16), 0, dp(16), dp(6));
        body.addView(commentTitle, ctLp);

        commentsStatus = new TextView(this);
        commentsStatus.setText("评论加载中…");
        commentsStatus.setTextSize(12f);
        commentsStatus.setTextColor(getColor(R.color.muted));
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        csLp.setMargins(dp(16), dp(4), dp(16), dp(6));
        body.addView(commentsStatus, csLp);

        commentsBox = new LinearLayout(this);
        commentsBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(commentsBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        loadMoreView = new TextView(this);
        loadMoreView.setText("加载更多评论");
        loadMoreView.setTextSize(13f);
        loadMoreView.setTextColor(getColor(R.color.accent));
        loadMoreView.setGravity(Gravity.CENTER);
        loadMoreView.setPadding(0, dp(14), 0, dp(18));
        loadMoreView.setOnClickListener(v -> loadComments(false));
        loadMoreView.setVisibility(View.GONE);
        body.addView(loadMoreView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView relatedTitle = new TextView(this);
        relatedTitle.setText("相关推荐");
        relatedTitle.setTextSize(14f);
        relatedTitle.setTextColor(getColor(R.color.ink));
        relatedTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rtLp.setMargins(dp(16), dp(6), dp(16), dp(6));
        body.addView(relatedTitle, rtLp);

        relatedBox = new LinearLayout(this);
        relatedBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(relatedBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(getColor(R.color.paper));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setTextColor(getColor(R.color.ink));
        back.setPadding(dp(14), 0, dp(10), 0);
        back.setOnClickListener(v -> {
            if (fullscreen) {
                toggleFullscreen();
            } else {
                finish();
            }
        });
        topBar.addView(back);
        TextView barTitle = new TextView(this);
        barTitle.setText("视频详情");
        barTitle.setTextSize(15f);
        barTitle.setTextColor(getColor(R.color.ink));
        barTitle.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(barTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView shareBtn = new TextView(this);
        shareBtn.setText("分享");
        shareBtn.setTextSize(13f);
        shareBtn.setTextColor(getColor(R.color.accent));
        shareBtn.setPadding(dp(10), dp(8), dp(8), dp(8));
        shareBtn.setOnClickListener(v -> shareLink());
        topBar.addView(shareBtn);

        TextView moreBtn = new TextView(this);
        moreBtn.setText("⋯");
        moreBtn.setTextSize(20f);
        moreBtn.setTextColor(getColor(R.color.ink));
        moreBtn.setPadding(dp(14), 0, dp(14), dp(6));
        moreBtn.setOnClickListener(v -> showMoreMenu());
        topBar.addView(moreBtn);
        topBar.setPadding(0, statusBarHeight(), 0, 0);
        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, statusBarHeight() + dp(52));
        root.addView(topBar, barLp);

        inputBar = new LinearLayout(this);
        inputBar.setOrientation(LinearLayout.HORIZONTAL);
        inputBar.setGravity(Gravity.CENTER_VERTICAL);
        inputBar.setBackgroundColor(getColor(R.color.card));
        inputBar.setPadding(dp(12), dp(6), dp(12), dp(6));

        input = new EditText(this);
        input.setHint("说点什么…");
        input.setTextSize(13f);
        input.setTextColor(getColor(R.color.ink));
        input.setHintTextColor(getColor(R.color.muted));
        input.setBackgroundResource(R.drawable.chip_bg);
        input.setPadding(dp(12), dp(8), dp(12), dp(8));
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        inputBar.addView(input, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sendBtn = new TextView(this);
        sendBtn.setText("发送");
        sendBtn.setTextSize(13f);
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setTypeface(Typeface.DEFAULT_BOLD);
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setBackgroundResource(R.drawable.chip_bg);
        sendBtn.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                getColor(R.color.accent)));
        sendBtn.setPadding(dp(16), dp(8), dp(16), dp(8));
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendLp.leftMargin = dp(8);
        inputBar.addView(sendBtn, sendLp);
        sendBtn.setOnClickListener(v -> onSendClick());
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                onSendClick();
                return true;
            }
            return false;
        });

        FrameLayout.LayoutParams inputLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.gravity = Gravity.BOTTOM;
        root.addView(inputBar, inputLp);

        fullscreenHost = new FrameLayout(this);
        fullscreenHost.setBackgroundColor(Color.BLACK);
        fullscreenHost.setVisibility(View.GONE);
        root.addView(fullscreenHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                timeText.setText(formatDuration(progress) + " / " + formatDuration(sb.getMax()));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                if (player != null) {
                    player.seekTo(sb.getProgress());
                }
            }
        });

        setContentView(root);
        refreshInputHint();
        updateDanmakuBtn();
    }

    private TextView miniButton(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11f);
        t.setTextColor(Color.WHITE);
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        return t;
    }

    private void updateDanmakuBtn() {
        if (danmakuBtn == null) return;
        danmakuBtn.setText(danmakuOn ? "弹幕开" : "弹幕关");
        danmakuBtn.setTextColor(danmakuOn ? Color.WHITE : 0xFF9E9E9E);
    }

    // ================= 更多 =================

    private void showMoreMenu() {
        final boolean hasAuthor = ShareUtil.isValidMid(String.valueOf(ownerMid));
        String[] items = hasAuthor
                ? new String[]{"稍后再看", "保存封面", "分享视频",
                autoPlayNext ? "关闭自动连播" : "开启自动连播", "分享作者空间"}
                : new String[]{"稍后再看", "保存封面", "分享视频",
                autoPlayNext ? "关闭自动连播" : "开启自动连播"};
        new android.app.AlertDialog.Builder(this)
                .setTitle("更多")
                .setItems(items, (d, which) -> {
                    if (which == 0) addToWatchLater();
                    else if (which == 1) saveCover();
                    else if (which == 2) shareLink();
                    else if (which == 3) toggleAutoPlayNext();
                    else if (which == 4) ShareUtil.shareAuthor(this,
                            String.valueOf(ownerMid), metaView == null ? "" : ownerName);
                })
                .show();
    }

    private void toggleAutoPlayNext() {
        autoPlayNext = !autoPlayNext;
        Toast.makeText(this, autoPlayNext ? "已开启自动连播" : "已关闭自动连播",
                Toast.LENGTH_SHORT).show();
    }

    private void addToWatchLater() {
        if (!requireLogin()) return;
        new Thread(() -> {
            String err = BiliAction.addToView(this, aid);
            runOnUiThread(() -> Toast.makeText(this,
                    err == null ? "已加入稍后再看" : "加入失败：" + err,
                    Toast.LENGTH_SHORT).show());
        }, "bili-later").start();
    }

    private void saveCover() {
        if (TextUtils.isEmpty(coverUrl)) {
            Toast.makeText(this, "封面还没加载好", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "正在保存封面…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                android.app.DownloadManager dm =
                        (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                android.app.DownloadManager.Request req =
                        new android.app.DownloadManager.Request(
                                android.net.Uri.parse(coverUrl));
                req.setNotificationVisibility(
                        android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(
                        android.os.Environment.DIRECTORY_DOWNLOADS,
                        "f7goods_" + bvid + ".jpg");
                req.addRequestHeader("Referer", "https://www.bilibili.com/");
                req.addRequestHeader("User-Agent", UA);
                dm.enqueue(req);
                runOnUiThread(() -> Toast.makeText(this, "已开始下载封面",
                        Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                HumanError error = HumanError.from(e, null);
                runOnUiThread(() -> Toast.makeText(this,
                        "保存失败：" + error.title + "，" + error.reason,
                        Toast.LENGTH_LONG).show());
            }
        }, "bili-cover").start();
    }

    private void shareLink() {
        ShareUtil.shareBiliVideo(this, bvid, videoTitle);
    }
    // ================= 互动 =================

    private TextView actionChip(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12f);
        t.setTextColor(getColor(R.color.ink));
        t.setGravity(Gravity.CENTER);
        t.setBackgroundResource(R.drawable.chip_bg);
        t.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private void refreshActionButtons() {
        if (likeBtn == null) return;
        boolean liked = relation != null && relation.liked;
        boolean faved = relation != null && relation.favorited;
        boolean followed = relation != null && relation.followed;
        boolean coined = relation != null && relation.coin > 0;

        likeBtn.setText((liked ? "已点赞 " : "点赞 ") + formatCount(likeCount));
        coinBtn.setText((coined ? "已投币 " : "投币 ") + formatCount(coinCount));
        favBtn.setText((faved ? "已收藏 " : "收藏 ") + formatCount(favCount));
        followBtn.setText(followed ? "已关注" : "关注");

        int accent = getColor(R.color.accent);
        int ink = getColor(R.color.ink);
        likeBtn.setTextColor(liked ? accent : ink);
        coinBtn.setTextColor(coined ? accent : ink);
        favBtn.setTextColor(faved ? accent : ink);
        followBtn.setTextColor(followed ? getColor(R.color.muted) : accent);
    }

    private boolean requireLogin() {
        if (BiliAuth.isLoggedIn(this)) return true;
        loginLauncher.launch(new Intent(this, BiliLoginActivity.class));
        return false;
    }

    private void loadRelation() {
        refreshActionButtons();
        if (!BiliAuth.isLoggedIn(this)) return;
        new Thread(() -> {
            BiliAction.Relation r = BiliAction.relation(this, bvid);
            long folder = BiliAction.firstFolderId(this);
            runOnUiThread(() -> {
                relation = r;
                favFolderId = folder;
                refreshActionButtons();
            });
        }, "bili-relation").start();
    }

    private void doLike() {
        if (!requireLogin()) return;
        final boolean target = relation == null || !relation.liked;
        new Thread(() -> {
            String err = BiliAction.like(this, bvid, target);
            runOnUiThread(() -> {
                if (err == null) {
                    if (relation == null) relation = new BiliAction.Relation();
                    relation.liked = target;
                    likeCount = Math.max(0, likeCount + (target ? 1 : -1));
                    refreshActionButtons();
                    Toast.makeText(this, target ? "已点赞" : "已取消点赞", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "操作失败：" + err, Toast.LENGTH_LONG).show();
                }
            });
        }, "bili-like").start();
    }

    private void doCoin() {
        if (!requireLogin()) return;
        if (relation != null && relation.coin > 0) {
            Toast.makeText(this, "已经投过币了", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = {"投 1 枚", "投 2 枚（同时点赞）"};
        new android.app.AlertDialog.Builder(this)
                .setTitle("投币")
                .setItems(items, (d, which) -> {
                    final int mult = which == 0 ? 1 : 2;
                    final boolean alsoLike = which == 1;
                    new Thread(() -> {
                        String err = BiliAction.coin(this, bvid, mult, alsoLike);
                        runOnUiThread(() -> {
                            if (err == null) {
                                if (relation == null) relation = new BiliAction.Relation();
                                relation.coin = mult;
                                if (alsoLike) relation.liked = true;
                                coinCount = Math.max(0, coinCount + mult);
                                if (alsoLike) likeCount = Math.max(0, likeCount + 1);
                                refreshActionButtons();
                                Toast.makeText(this, "投币成功", Toast.LENGTH_SHORT).show();
                            } else {
                                Toast.makeText(this, "投币失败：" + err, Toast.LENGTH_LONG).show();
                            }
                        });
                    }, "bili-coin").start();
                })
                .show();
    }

    private void doFavorite() {
        if (!requireLogin()) return;
        final boolean target = relation == null || !relation.favorited;
        new Thread(() -> {
            final java.util.LinkedHashMap<Long, String> folders = BiliAction.folders(this);
            runOnUiThread(() -> showFavDialog(target, folders));
        }, "bili-fav").start();
    }

    private void showFavDialog(boolean add, java.util.LinkedHashMap<Long, String> folders) {
        java.util.List<Long> ids = new ArrayList<>(folders.keySet());
        java.util.List<String> names = new ArrayList<>();
        for (Long id : ids) names.add(folders.get(id) == null ? "收藏夹" : folders.get(id));
        names.add("＋ 新建收藏夹");
        new android.app.AlertDialog.Builder(this)
                .setTitle(add ? "收藏到" : "取消收藏")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    if (which == ids.size()) {
                        promptNewFolder(add);
                        return;
                    }
                    applyFavorite(add, ids.get(which));
                })
                .show();
    }

    private void promptNewFolder(boolean add) {
        final EditText et = new EditText(this);
        et.setHint("收藏夹名称");
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(et);
        new android.app.AlertDialog.Builder(this)
                .setTitle("新建收藏夹")
                .setView(box)
                .setPositiveButton("创建", (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) name = "默认收藏夹";
                    final String finalName = name;
                    new Thread(() -> {
                        long id = BiliAction.createFolder(this, finalName);
                        runOnUiThread(() -> {
                            if (id == 0) {
                                Toast.makeText(this, "创建失败，请先在 B 站网页创建",
                                        Toast.LENGTH_LONG).show();
                            } else {
                                favFolderId = id;
                                applyFavorite(add, id);
                            }
                        });
                    }, "bili-fav-create").start();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void applyFavorite(final boolean add, final long folderId) {
        new Thread(() -> {
            String err = BiliAction.favorite(this, aid, folderId, add);
            runOnUiThread(() -> {
                if (err == null) {
                    if (relation == null) relation = new BiliAction.Relation();
                    relation.favorited = add;
                    favFolderId = folderId;
                    favCount = Math.max(0, favCount + (add ? 1 : -1));
                    refreshActionButtons();
                    Toast.makeText(this, add ? "已收藏" : "已取消收藏",
                            Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "收藏失败：" + err, Toast.LENGTH_LONG).show();
                }
            });
        }, "bili-fav").start();
    }


    private void doFollow() {
        if (!requireLogin()) return;
        if (ownerMid == 0) {
            Toast.makeText(this, "作者信息还没加载好", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean target = relation == null || !relation.followed;
        new Thread(() -> {
            String err = BiliAction.follow(this, ownerMid, target);
            runOnUiThread(() -> {
                if (err == null) {
                    if (relation == null) relation = new BiliAction.Relation();
                    relation.followed = target;
                    refreshActionButtons();
                    Toast.makeText(this, target ? "已关注" : "已取消关注", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "关注失败：" + err, Toast.LENGTH_LONG).show();
                }
            });
        }, "bili-follow").start();
    }
    // ================= 手势 =================

    private final Runnable longPressTask = new Runnable() {
        @Override
        public void run() {
            if (player == null) return;
            fastForwarding = true;
            player.setPlaybackSpeed(3f);
            showHint("3x 快进中，松手恢复");
        }
    };

    private final Runnable hideControlsTask = new Runnable() {
        @Override
        public void run() {
            if (controls == null || player == null) return;
            if (player.isPlaying()) {
                controls.setVisibility(View.GONE);
                controlsVisible = false;
            }
        }
    };

    private boolean onPlayerTouch(android.view.MotionEvent event) {
        switch (event.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                downTime = System.currentTimeMillis();
                seeking = false;
                gestureMode = 0;
                handler.postDelayed(longPressTask, 420);
                break;
            case android.view.MotionEvent.ACTION_MOVE:
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (gestureMode == 0 && Math.abs(dx) > dp(16) && Math.abs(dy) > dp(16)) {
                    if (Math.abs(dx) > Math.abs(dy) * 1.4f) {
                        gestureMode = 1;
                        seekStartPos = player == null ? 0 : player.getCurrentPosition();
                    } else if (Math.abs(dy) > Math.abs(dx) * 1.4f) {
                        gestureMode = 2;
                        startVolumeRatio = currentVolumeRatio();
                        startBrightness = currentBrightness();
                    }
                    handler.removeCallbacks(longPressTask);
                }
                if (gestureMode == 0 && Math.abs(dx) > dp(26)) {
                    handler.removeCallbacks(longPressTask);
                }
                if (gestureMode == 1) {
                    long dur = durationMs();
                    if (dur > 0) {
                        seekTargetPos = seekStartPos
                                + (long) (dx / Math.max(1, getPlayerWidth()) * dur);
                        if (seekTargetPos < 0) seekTargetPos = 0;
                        if (seekTargetPos > dur) seekTargetPos = dur;
                        showHint(formatDuration(seekTargetPos) + " / " + formatDuration(dur));
                    }
                } else if (gestureMode == 2) {
                    float ratio = Math.max(0f, Math.min(1f, -dy / Math.max(1, playerBox.getHeight())));
                    if (downX > getPlayerWidth() / 2f) {
                        setVolumeRatio(Math.min(1f, startVolumeRatio + ratio));
                        showHint("音量 " + Math.round(Math.min(1f, startVolumeRatio + ratio) * 100) + "%");
                    } else {
                        float b = Math.max(0.02f, Math.min(1f, startBrightness + ratio));
                        setBrightness(b);
                        showHint("亮度 " + Math.round(b * 100) + "%");
                    }
                }
                break;
            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPressTask);
                if (gestureMode == 1) {
                    if (player != null) player.seekTo(seekTargetPos);
                    gestureMode = 0;
                    hintView.postDelayed(() -> hintView.setVisibility(View.GONE), 700);
                } else if (gestureMode == 2) {
                    gestureMode = 0;
                    hintView.postDelayed(() -> hintView.setVisibility(View.GONE), 700);
                } else if (fastForwarding) {
                    endFastForward();
                } else if (System.currentTimeMillis() - downTime < 260) {
                    onPlayerTap(downX, getPlayerWidth());
                }
                break;
            default:
                break;
        }
        return true;
    }

    private float currentVolumeRatio() {
        if (audioManager == null) return 0.5f;
        int max = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
        int cur = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        return max <= 0 ? 0.5f : cur / (float) max;
    }

    private void setVolumeRatio(float ratio) {
        if (audioManager == null) return;
        int max = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
        int target = Math.round(max * Math.max(0f, Math.min(1f, ratio)));
        try {
            audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0);
        } catch (Exception ignored) {
        }
    }

    private float currentBrightness() {
        android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
        float b = lp.screenBrightness;
        if (b < 0f) {
            try {
                b = android.provider.Settings.System.getInt(getContentResolver(),
                        android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f;
            } catch (Exception e) {
                b = 0.5f;
            }
        }
        return Math.max(0.02f, Math.min(1f, b));
    }

    private void setBrightness(float value) {
        android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = Math.max(0.02f, Math.min(1f, value));
        getWindow().setAttributes(lp);
    }
    private void onPlayerTap(float x, int width) {
        long now = System.currentTimeMillis();
        boolean isDouble = now - lastTapTime < 300L;
        lastTapTime = now;
        if (isDouble) {
            if (x > width / 2f) {
                seekBy(10000);
                showHint("+10 秒");
            } else {
                seekBy(-10000);
                showHint("-10 秒");
            }
            return;
        }
        if (controlsVisible) {
            controls.setVisibility(View.GONE);
            controlsVisible = false;
            handler.removeCallbacks(hideControlsTask);
        } else {
            showControls();
        }
    }

    private int getPlayerWidth() {
        return playerBox == null ? 1 : Math.max(1, playerBox.getWidth());
    }

    private void seekBy(long deltaMs) {
        if (player == null) return;
        long target = player.getCurrentPosition() + deltaMs;
        long dur = durationMs();
        if (target < 0) target = 0;
        if (dur > 0 && target > dur) target = dur;
        player.seekTo(target);
        showControls();
    }

    private void endFastForward() {
        fastForwarding = false;
        if (player != null) player.setPlaybackSpeed(speed);
        if (hintView != null) {
            hintView.postDelayed(() -> hintView.setVisibility(View.GONE), 600);
        }
    }

    private void showHint(String text) {
        if (hintView == null) return;
        hintView.setText(text);
        hintView.setVisibility(View.VISIBLE);
    }

    private void showControls() {
        if (controls == null) return;
        controls.setVisibility(View.VISIBLE);
        controlsVisible = true;
        handler.removeCallbacks(hideControlsTask);
        handler.postDelayed(hideControlsTask, 3200);
    }
    // ================= 播放器控制 =================

    private void togglePlay() {
        if (player == null) return;
        if (player.isPlaying()) {
            player.pause();
        } else {
            player.play();
        }
        updatePlayPauseText();
    }

    private void updatePlayPauseText() {
        if (playPause == null || player == null) return;
        playPause.setText(player.isPlaying() ? "⏸" : "▶");
    }

    private long durationMs() {
        if (player == null) return 0;
        long d = player.getDuration();
        return d == androidx.media3.common.C.TIME_UNSET || d < 0 ? 0 : d;
    }

    private void updateProgress() {
        if (player == null) return;
        long pos = player.getCurrentPosition();
        long dur = durationMs();
        if (seekBar != null) {
            seekBar.setMax((int) Math.max(1, dur));
            seekBar.setProgress((int) Math.min(pos, Math.max(1, dur)));
        }
        if (timeText != null) {
            timeText.setText(formatDuration(pos) + " / " + formatDuration(dur));
        }
        if (danmakuView != null) {
            danmakuView.setPosition(pos);
            if (danmakuOn) danmakuView.invalidate();
        }
        updatePlayPauseText();
    }

    private String formatDuration(long ms) {
        long total = ms / 1000;
        long m = total / 60;
        long s = total % 60;
        return String.format(Locale.CHINA, "%d:%02d", m, s);
    }

    private String qualityLabel(int qn) {
        if (qn >= 80) return "1080P";
        if (qn >= 64) return "720P";
        if (qn >= 32) return "480P";
        return "所选清晰度";
    }

    private void showSpeedMenu() {
        final float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
        String[] labels = new String[speeds.length];
        for (int i = 0; i < speeds.length; i++) {
            labels[i] = speeds[i] + "x" + (speeds[i] == speed ? "  ✓" : "");
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("播放速度")
                .setItems(labels, (d, which) -> {
                    speed = speeds[which];
                    PlaybackPrefs.saveSpeed(this, bvid, speed);
                    if (player != null) player.setPlaybackSpeed(speed);
                    if (speedBtn != null) speedBtn.setText(speed + "x");
                    if (danmakuView != null) danmakuView.setSpeed(speed);
                })
                .show();
    }

    private void showQualityMenu() {
        if (playInfo == null || playInfo.qualityMap.isEmpty()) {
            Toast.makeText(this, "清晰度信息还没加载好", Toast.LENGTH_SHORT).show();
            return;
        }
        java.util.List<Integer> qns = new ArrayList<>(playInfo.qualityMap.keySet());
        java.util.Collections.sort(qns, java.util.Collections.reverseOrder());
        final Integer[] qnArr = qns.toArray(new Integer[0]);
        String[] items = new String[qnArr.length];
        for (int i = 0; i < qnArr.length; i++) {
            String desc = playInfo.qualityMap.get(qnArr[i]);
            items[i] = desc + (qnArr[i] == playInfo.qn ? "  ✓" : "");
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("选择画质")
                .setItems(items, (d, which) ->
                        switchQuality(qnArr[which], playInfo.qualityMap.get(qnArr[which])))
                .show();
    }
    private void switchQuality(final int targetQn, final String label) {
        if (player == null) return;
        pendingSeek = Math.max(0, player.getCurrentPosition());
        qualityBtn.setText("切换中…");
        new Thread(() -> {
            try {
                final PlayInfo info = fetchPlayInfo(targetQn);
                runOnUiThread(() -> {
                    qn = targetQn;
                    PlaybackPrefs.saveQuality(this, bvid, targetQn);
                    playInfo = info;
                    qualityBtn.setText(label);
                    playStream(info, pendingSeek);
                    pendingSeek = -1;
                    Toast.makeText(this, "已切到 " + label, Toast.LENGTH_SHORT).show();
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    qualityBtn.setText("画质");
                    Toast.makeText(this, "切画质失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "bili-quality").start();
    }

    private void showDanmakuMenu() {
        String[] items = {"发送弹幕", "弹幕设置"};
        new android.app.AlertDialog.Builder(this)
                .setTitle("弹幕")
                .setItems(items, (d, which) -> {
                    if (which == 0) showDanmakuInput();
                    else showDanmakuSettings();
                })
                .show();
    }

    private void showDanmakuSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(8));

        android.content.SharedPreferences sp =
                getSharedPreferences("bili_danmaku", MODE_PRIVATE);

        TextView alphaLabel = new TextView(this);
        alphaLabel.setTextSize(12f);
        alphaLabel.setTextColor(getColor(R.color.muted));
        box.addView(alphaLabel);
        SeekBar alphaBar = new SeekBar(this);
        alphaBar.setMax(100);
        int alphaPct = sp.getInt("alpha", 100);
        alphaBar.setProgress(alphaPct);
        alphaLabel.setText("透明度 " + alphaPct + "%");
        alphaBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                alphaLabel.setText("透明度 " + progress + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                int v = Math.max(20, sb.getProgress());
                sp.edit().putInt("alpha", v).apply();
                danmakuView.setAlphaScale(v / 100f);
            }
        });
        box.addView(alphaBar);

        TextView sizeLabel = new TextView(this);
        sizeLabel.setTextSize(12f);
        sizeLabel.setTextColor(getColor(R.color.muted));
        box.addView(sizeLabel);
        SeekBar sizeBar = new SeekBar(this);
        sizeBar.setMax(60);
        int sizePct = sp.getInt("size", 100);
        sizeBar.setProgress(Math.max(0, sizePct - 60));
        sizeLabel.setText("字号 " + sizePct + "%");
        sizeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                sizeLabel.setText("字号 " + (progress + 60) + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                int v = sb.getProgress() + 60;
                sp.edit().putInt("size", v).apply();
                danmakuView.setSizeScale(v / 100f);
            }
        });
        box.addView(sizeBar);

        TextView speedLabel = new TextView(this);
        speedLabel.setTextSize(12f);
        speedLabel.setTextColor(getColor(R.color.muted));
        box.addView(speedLabel);
        SeekBar speedBar = new SeekBar(this);
        speedBar.setMax(100);
        int speedPct = sp.getInt("dmspeed", 100);
        speedBar.setProgress(Math.max(0, speedPct - 50));
        speedLabel.setText("滚动速度 " + speedPct + "%");
        speedBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                speedLabel.setText("滚动速度 " + (progress + 50) + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                int v = sb.getProgress() + 50;
                sp.edit().putInt("dmspeed", v).apply();
                danmakuView.setSpeedScale(v / 100f);
            }
        });
        box.addView(speedBar);

        new android.app.AlertDialog.Builder(this)
                .setTitle("弹幕设置")
                .setView(box)
                .setPositiveButton("完成", null)
                .show();
    }

    private void editDanmakuBlocks() {
        final EditText et = new EditText(this);
        et.setText(getSharedPreferences("bili_danmaku", MODE_PRIVATE)
                .getString("block", ""));
        et.setHint("多个词用逗号或空格分隔");
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(et);
        new android.app.AlertDialog.Builder(this)
                .setTitle("弹幕屏蔽词")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    getSharedPreferences("bili_danmaku", MODE_PRIVATE)
                            .edit().putString("block", et.getText().toString().trim()).apply();
                    loadDanmaku();
                    Toast.makeText(this, "已应用屏蔽词", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }
    private void applyDanmakuStyle() {
        android.content.SharedPreferences sp =
                getSharedPreferences("bili_danmaku", MODE_PRIVATE);
        if (danmakuView == null) return;
        danmakuView.setAlphaScale(sp.getInt("alpha", 100) / 100f);
        danmakuView.setSizeScale(sp.getInt("size", 100) / 100f);
        danmakuView.setSpeedScale(sp.getInt("dmspeed", 100) / 100f);
    }
    private void toggleDanmaku() {
        danmakuOn = !danmakuOn;
        if (danmakuView != null) danmakuView.setDanmakuEnabled(danmakuOn);
        updateDanmakuBtn();
    }

    private void showDanmakuInput() {
        if (!BiliAuth.isLoggedIn(this)) {
            loginLauncher.launch(new Intent(this, BiliLoginActivity.class));
            return;
        }
        final int[] colors = {0xFFFFFF, 0xFF3B3B, 0xFF8A00, 0xFFD200,
                0x39C05A, 0x3B8DFF, 0x9B5CFF, 0xFF5FAE};
        final String[] colorNames = {"白色", "红色", "橙色", "黄色",
                "绿色", "蓝色", "紫色", "粉色"};
        final int[] modes = {1, 5, 4};
        final String[] modeNames = {"滚动", "顶部", "底部"};
        final int[] sizes = {18, 25, 36};
        final String[] sizeNames = {"小", "中", "大"};

        final EditText et = new EditText(this);
        et.setHint("发一条弹幕");
        et.setTextSize(14f);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(et);

        final android.widget.Spinner colorSpinner = new android.widget.Spinner(this);
        colorSpinner.setAdapter(simpleAdapter(colorNames));
        box.addView(colorSpinner);

        final android.widget.Spinner modeSpinner = new android.widget.Spinner(this);
        modeSpinner.setAdapter(simpleAdapter(modeNames));
        box.addView(modeSpinner);

        final android.widget.Spinner sizeSpinner = new android.widget.Spinner(this);
        sizeSpinner.setAdapter(simpleAdapter(sizeNames));
        sizeSpinner.setSelection(1);
        box.addView(sizeSpinner);

        new android.app.AlertDialog.Builder(this)
                .setTitle("发送弹幕")
                .setView(box)
                .setPositiveButton("发送", (d, w) -> {
                    String text = et.getText().toString().trim();
                    if (text.isEmpty()) return;
                    long progress = player == null ? 0 : player.getCurrentPosition();
                    final int color = colors[colorSpinner.getSelectedItemPosition()] & 0xFFFFFF;
                    final int mode = modes[modeSpinner.getSelectedItemPosition()];
                    final int size = sizes[sizeSpinner.getSelectedItemPosition()];
                    new Thread(() -> {
                        String err = BiliDanmaku.send(this, bvid, cid, text, progress,
                                color, mode, size);
                        runOnUiThread(() -> {
                            if (err == null) {
                                Toast.makeText(this, "弹幕已发送", Toast.LENGTH_SHORT).show();
                                loadDanmaku();
                            } else {
                                Toast.makeText(this, "发送失败：" + err, Toast.LENGTH_LONG).show();
                            }
                        });
                    }, "bili-dm-send").start();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private android.widget.ArrayAdapter<String> simpleAdapter(String[] items) {
        return new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, items);
    }

    private String[] danmakuBlocks() {
        String raw = getSharedPreferences("bili_danmaku", MODE_PRIVATE)
                .getString("block", "");
        if (TextUtils.isEmpty(raw.trim())) return new String[0];
        return raw.split("[,，\\s]+");
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        if (fullscreen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            hideSystemBars(true);
            ((ViewGroup) playerBox.getParent()).removeView(playerBox);
            fullscreenHost.addView(playerBox, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            fullscreenHost.setVisibility(View.VISIBLE);
            scroll.setVisibility(View.GONE);
            topBar.setVisibility(View.GONE);
            inputBar.setVisibility(View.GONE);
            fullscreenBtn.setText("退出全屏");
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            hideSystemBars(false);
            fullscreenHost.removeView(playerBox);
            fullscreenHost.setVisibility(View.GONE);
            body.addView(playerBox, 0, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, playerHeight()));
            scroll.setVisibility(View.VISIBLE);
            topBar.setVisibility(View.VISIBLE);
            inputBar.setVisibility(View.VISIBLE);
            fullscreenBtn.setText("全屏");
        }
    }

    private void hideSystemBars(boolean hide) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            if (hide) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            } else {
                c.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
        } else {
            View decor = getWindow().getDecorView();
            if (hide) {
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            } else {
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            }
        }
    }

    // ================= 数据 =================

    private void refreshInputHint() {
        if (input == null) return;
        if (!BiliAuth.isLoggedIn(this)) {
            input.setHint("登录后可评论");
        } else if (replyRoot != 0) {
            input.setHint("回复 " + replyName);
        } else {
            input.setHint("说点什么…");
        }
    }

    private void showDetailError(HumanError error, Runnable retry) {
        if (detailErrorBox == null) return;
        detailErrorBox.removeAllViews();
        detailErrorBox.addView(error.buildView(this, retry));
        detailErrorBox.setVisibility(View.VISIBLE);
    }

    private void hideDetailError() {
        if (detailErrorBox == null) return;
        detailErrorBox.removeAllViews();
        detailErrorBox.setVisibility(View.GONE);
    }

    /** 打开详情且拿到标题/封面/作者后写入观看历史；播放过程中继续更新位置。 */
    private void recordWatchHistory(long position) {
        if (TextUtils.isEmpty(bvid) || TextUtils.isEmpty(videoTitle)) return;
        String cover = coverUrl;
        if (cover != null && cover.startsWith("//")) cover = "https:" + cover;
        WatchHistory.record(this, bvid, videoTitle, cover, ownerName, position);
    }

    private void loadDetail() {
        new Thread(() -> {
            try {                JSONObject view = getJson(
                        "https://api.bilibili.com/x/web-interface/view?bvid=" + bvid);
                if (view.optInt("code") != 0) {
                    throw new Exception("view " + view.optInt("code"));
                }
                final JSONObject data = view.getJSONObject("data");
                aid = data.optLong("aid");
                coverUrl = data.optString("pic", "");
                cid = String.valueOf(data.optLong("cid"));
                final String title = data.optString("title");
                final String desc = data.optString("desc");
                final JSONObject owner = data.optJSONObject("owner");
                ownerName = owner == null ? "" : owner.optString("name");
                final String ownerFace = owner == null ? "" : owner.optString("face");
                ownerMid = owner == null ? 0 : owner.optLong("mid");
                final JSONObject stat = data.optJSONObject("stat");
                final long play = stat == null ? 0 : stat.optLong("view");
                likeCount = stat == null ? 0 : stat.optLong("like");
                coinCount = stat == null ? 0 : stat.optLong("coin");
                favCount = stat == null ? 0 : stat.optLong("favorite");
                final long pubdate = data.optLong("pubdate");
                final long duration = data.optLong("duration");

                runOnUiThread(() -> {
                    hideDetailError();
                    videoTitle = title;
                    titleView.setText(title);
                    metaView.setText(buildMeta(ownerName, play, pubdate, duration));
                    MainActivity.ImageLoader.load(ownerFace, ownerAvatar);
                    refreshActionButtons();
                    // 详情拿到标题/封面/作者即记录观看历史；播放过程中再更新进度
                    recordWatchHistory(PlaybackPrefs.rememberPosition(this)
                            ? PlaybackPrefs.position(this, bvid) : 0L);
                    if (TextUtils.isEmpty(desc.trim())) {
                        descView.setText("暂无简介");
                        descView.setTextColor(getColor(R.color.muted));
                        expandView.setVisibility(View.GONE);
                    } else {
                        descView.setText(desc.trim());
                        descView.post(() -> {
                            android.text.Layout layout = descView.getLayout();
                            boolean truncated = false;
                            if (layout != null) {
                                int last = layout.getLineCount() - 1;
                                truncated = layout.getLineEnd(last) < descView.getText().length();
                            }
                            expandView.setVisibility(
                                    (truncated || descView.getText().length() > 120)
                                            ? View.VISIBLE : View.GONE);
                        });
                    }
                });

                final PlayInfo info = fetchPlayInfo(qn);
                runOnUiThread(() -> {
                    playInfo = info;
                    if (qualityBtn != null) {
                        String label = info.qualityMap.get(info.qn);
                        qualityBtn.setText(label == null ? "画质" : label);
                    }
                    playStream(info, 0);
                    if (PlaybackPrefs.defaultQuality(this) > 0 && info.qn != qn) {
                        String got = info.qualityMap.get(info.qn);
                        Toast.makeText(this, "当前视频没有 " + qualityLabel(qn) + "，已用 "
                                + (TextUtils.isEmpty(got) ? "可用最高画质" : got),
                                Toast.LENGTH_SHORT).show();
                    }
                    boolean remember = PlaybackPrefs.rememberPosition(this);
                    long resume = remember ? PlaybackPrefs.position(this, bvid) : 0;
                    if (remember && resume > 5000 && player != null) {
                        player.seekTo(resume);
                        Toast.makeText(this,
                                "已从 " + formatDuration(resume) + " 继续播放",
                                Toast.LENGTH_SHORT).show();
                    }
                    loadComments(true);
                    loadDanmaku();
                    loadRelation();
                    loadRelated();
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    HumanError error = HumanError.from(e, "https://api.bilibili.com");
                    commentsStatus.setText(error.title + " · " + error.reason);
                    descView.setText("简介加载失败");
                    showDetailError(error, this::loadDetail);
                });
            }
        }, "bili-detail").start();
    }

    private void loadDanmaku() {
        if (TextUtils.isEmpty(cid)) return;
        new Thread(() -> {
            List<DanmakuView.Item> items = BiliDanmaku.fetch(cid, danmakuBlocks());
            runOnUiThread(() -> {
                danmakuView.setData(items);
                danmakuView.setDanmakuEnabled(danmakuOn);
                danmakuView.setSpeed(speed);
                applyDanmakuStyle();
                danmakuTip.setText(items.isEmpty() ? "暂无弹幕" : "弹幕 " + items.size() + " 条");
                danmakuTip.postDelayed(() -> danmakuTip.setVisibility(View.GONE), 2500);
            });
        }, "bili-dm").start();
    }

    private String buildMeta(String owner, long play, long pubdate, long duration) {
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(owner)) sb.append(owner).append("  ·  ");
        sb.append(formatCount(play)).append(" 播放");
        if (duration > 0) sb.append("  ·  ").append(formatDuration(duration * 1000));
        if (pubdate > 0) {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
            sb.append("  ·  ").append(f.format(new Date(pubdate * 1000L)));
        }
        return sb.toString();
    }

    private String formatCount(long n) {
        if (n >= 10000) return String.format(Locale.CHINA, "%.1f万", n / 10000f);
        return String.valueOf(n);
    }

    private PlayInfo fetchPlayInfo(int targetQn) throws Exception {
        java.util.Map<String, Object> params = new LinkedHashMap<>();
        params.put("bvid", bvid);
        params.put("cid", cid);
        params.put("qn", targetQn);
        params.put("fnval", 4048);
        params.put("fourk", 1);
        params.put("fnver", 0);
        params.put("platform", "android");
        String query = BiliSearch.signParams(params);
        JSONObject o = getJson("https://api.bilibili.com/x/player/wbi/playurl?" + query);
        if (o.optInt("code") != 0) throw new Exception("playurl " + o.optInt("code"));
        JSONObject data = o.getJSONObject("data");
        PlayInfo info = new PlayInfo();
        JSONArray qs = data.optJSONArray("accept_quality");
        JSONArray qd = data.optJSONArray("accept_description");
        if (qs != null) {
            for (int i = 0; i < qs.length(); i++) {
                String desc = (qd != null && i < qd.length())
                        ? qd.optString(i) : ("qn " + qs.optInt(i));
                info.qualityMap.put(qs.optInt(i), desc);
            }
        }
        JSONObject dash = data.optJSONObject("dash");
        if (dash != null) {
            JSONArray videos = dash.optJSONArray("video");
            JSONArray audios = dash.optJSONArray("audio");
            JSONObject bestVideo = null;
            int bestQn = -1;
            if (videos != null) {
                for (int i = 0; i < videos.length(); i++) {
                    JSONObject v = videos.optJSONObject(i);
                    if (v == null) continue;
                    int id = v.optInt("id");
                    if (id > targetQn) continue;
                    boolean avc = v.optInt("codecid") == 7;
                    if (bestVideo == null || id > bestQn || (id == bestQn && avc)) {
                        bestVideo = v;
                        bestQn = id;
                    }
                }
                if (bestVideo == null) {
                    for (int i = 0; i < videos.length(); i++) {
                        JSONObject v = videos.optJSONObject(i);
                        if (v != null && v.optInt("id") > bestQn) {
                            bestVideo = v;
                            bestQn = v.optInt("id");
                        }
                    }
                }
            }
            JSONObject bestAudio = null;
            int bestBw = -1;
            if (audios != null) {
                for (int i = 0; i < audios.length(); i++) {
                    JSONObject a = audios.optJSONObject(i);
                    if (a == null) continue;
                    int bw = a.optInt("bandwidth");
                    if (bw > bestBw) {
                        bestAudio = a;
                        bestBw = bw;
                    }
                }
            }
            if (bestVideo != null) {
                info.videoUrl = pickBaseUrl(bestVideo);
                info.audioUrl = bestAudio == null ? null : pickBaseUrl(bestAudio);
                info.qn = bestQn;
                return info;
            }
        }
        JSONArray durl = data.optJSONArray("durl");
        if (durl == null || durl.length() == 0) throw new Exception("no stream");
        info.videoUrl = durl.getJSONObject(0).optString("url");
        info.audioUrl = null;
        info.qn = targetQn;
        return info;
    }

    private String pickBaseUrl(JSONObject stream) {
        String url = stream.optString("baseUrl");
        if (TextUtils.isEmpty(url)) url = stream.optString("base_url");
        if (!TextUtils.isEmpty(url)) return url;
        JSONArray backup = stream.optJSONArray("backupUrl");
        if (backup == null) backup = stream.optJSONArray("backup_url");
        if (backup != null && backup.length() > 0) return backup.optString(0);
        return "";
    }
    private void playStream(PlayInfo info, long seekMs) {
        if (info == null || TextUtils.isEmpty(info.videoUrl)) return;
        if (player != null) {
            player.release();
            player = null;
        }
        player = new ExoPlayer.Builder(this).build();
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                HumanError human = HumanError.playback(
                        error == null ? null : error.getErrorCodeName());
                showDetailError(human, BiliVideoDetailActivity.this::loadDetail);
                Toast.makeText(BiliVideoDetailActivity.this,
                        "播放失败，可重试或改用网页播放", Toast.LENGTH_LONG).show();
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state != Player.STATE_ENDED) return;
                if (!autoPlayNext || relatedList.isEmpty()) return;
                Toast.makeText(BiliVideoDetailActivity.this,
                        "自动播放下一个", Toast.LENGTH_SHORT).show();
                switchVideo(relatedList.get(0)[0]);
            }
        });
        playerView.setPlayer(player);

        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", "https://www.bilibili.com/");
        headers.put("User-Agent", UA);
        if (BiliAuth.isLoggedIn(this)) {
            headers.put("Cookie", BiliAuth.cookie(this));
        }

        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(UA)
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true);
        ProgressiveMediaSource.Factory factory = new ProgressiveMediaSource.Factory(http);

        androidx.media3.exoplayer.source.MediaSource source;
        if (!TextUtils.isEmpty(info.audioUrl)) {
            source = new MergingMediaSource(
                    factory.createMediaSource(MediaItem.fromUri(info.videoUrl)),
                    factory.createMediaSource(MediaItem.fromUri(info.audioUrl)));
        } else {
            source = factory.createMediaSource(MediaItem.fromUri(info.videoUrl));
        }
        player.setMediaSource(source);
        if (seekMs > 0) player.seekTo(seekMs);
        player.setPlaybackSpeed(speed);
        player.prepare();
        player.play();
        updatePlayPauseText();
    }
    // ================= 相关推荐 =================

    private void loadRelated() {
        if (TextUtils.isEmpty(bvid)) return;
        new Thread(() -> {
            try {
                JSONObject o = getJson(
                        "https://api.bilibili.com/x/web-interface/archive/related?bvid=" + bvid);
                JSONArray arr = o.optJSONArray("data");
                final java.util.List<String[]> list = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length() && list.size() < 15; i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        String id = item.optString("bvid");
                        if (TextUtils.isEmpty(id)) continue;
                        String t = item.optString("title");
                        String pic = item.optString("pic");
                        JSONObject ow = item.optJSONObject("owner");
                        String author = ow == null ? "" : ow.optString("name");
                        long view = item.optJSONObject("stat") == null
                                ? 0 : item.getJSONObject("stat").optLong("view");
                        list.add(new String[]{id, t, pic, author, String.valueOf(view)});
                    }
                }
                runOnUiThread(() -> renderRelated(list));
            } catch (Exception ignored) {
            }
        }, "bili-related").start();
    }

    private void renderRelated(java.util.List<String[]> list) {
        if (relatedBox == null) return;
        relatedBox.removeAllViews();
        relatedList.clear();
        relatedList.addAll(list);
        for (String[] item : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackgroundResource(R.drawable.card_bg);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));

            android.widget.ImageView cover = buildAvatar(88);
            cover.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            row.addView(cover, new LinearLayout.LayoutParams(dp(112), dp(66)));
            MainActivity.ImageLoader.load(item[2], cover);

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView t = new TextView(this);
            t.setText(item[1]);
            t.setTextSize(13f);
            t.setTextColor(getColor(R.color.ink));
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(t);
            TextView meta = new TextView(this);
            meta.setText(item[3] + " · " + formatCount(parseLong(item[4])) + " 播放");
            meta.setTextSize(11f);
            meta.setTextColor(getColor(R.color.muted));
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mLp.topMargin = dp(4);
            texts.addView(meta, mLp);

            LinearLayout.LayoutParams txtLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            txtLp.leftMargin = dp(10);
            row.addView(texts, txtLp);

            row.setOnClickListener(v -> switchVideo(item[0]));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(dp(16), dp(4), dp(16), dp(4));
            relatedBox.addView(row, rowLp);
        }
    }

    private long parseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (Exception e) {
            return 0;
        }
    }

    private void switchVideo(String newBvid) {
        if (TextUtils.isEmpty(newBvid) || newBvid.equals(bvid)) return;
        if (player != null) {
            PlaybackPrefs.savePosition(this, bvid, player.getCurrentPosition());
            player.release();
            player = null;
        }
        bvid = newBvid;
        qn = PlaybackPrefs.qualityForPlayback(this, bvid, qn);
        aid = 0;
        cid = "";
        nextCursor = 0;
        commentsEnded = false;
        if (relatedBox != null) relatedBox.removeAllViews();
        if (commentsBox != null) commentsBox.removeAllViews();
        if (danmakuView != null) danmakuView.setData(new ArrayList<>());
        if (scroll != null) scroll.scrollTo(0, 0);
        if (titleView != null) titleView.setText("");
        if (metaView != null) metaView.setText("");
        loadDetail();
    }
    // ================= 评论 =================

    private void loadComments(boolean reset) {
        if (aid == 0 || loadingComments) return;
        if (!reset && commentsEnded) return;
        loadingComments = true;
        if (reset) {
            nextCursor = 0;
            commentsEnded = false;
            commentsBox.removeAllViews();
            commentsStatus.setText("评论加载中…");
            loadMoreView.setVisibility(View.GONE);
        }
        final long cursor = reset ? 0 : nextCursor;
        new Thread(() -> {
            try {
                JSONObject o = getJson("https://api.bilibili.com/x/v2/reply/main?type=1&oid="
                        + aid + "&mode=3&next=" + cursor + "&ps=20");
                if (o.optInt("code") != 0) throw new Exception("reply " + o.optInt("code"));
                JSONObject data = o.optJSONObject("data");
                JSONArray replies = data == null ? null : data.optJSONArray("replies");
                JSONObject cursorObj = data == null ? null : data.optJSONObject("cursor");
                final long next = cursorObj == null ? 0 : cursorObj.optLong("next");
                final boolean isEnd = cursorObj != null && cursorObj.optBoolean("is_end");
                final JSONArray list = replies == null ? new JSONArray() : replies;
                final long count = cursorObj == null ? 0 : cursorObj.optLong("all_count");
                runOnUiThread(() -> {
                    loadingComments = false;
                    nextCursor = next;
                    commentsEnded = isEnd || list.length() == 0;
                    commentsStatus.setText(count > 0 ? "共 " + count + " 条" : "评论");
                    if (reset && list.length() == 0) commentsStatus.setText("还没有评论");
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject item = list.optJSONObject(i);
                        if (item != null) commentsBox.addView(buildCommentRow(item, false));
                    }
                    loadMoreView.setVisibility(commentsEnded ? View.GONE : View.VISIBLE);
                    loadMoreView.setText("加载更多评论");
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    loadingComments = false;
                    HumanError error = HumanError.from(e, "https://api.bilibili.com");
                    commentsStatus.setText(error.title + " · " + error.reason);
                    loadMoreView.setText("重试");
                    loadMoreView.setVisibility(View.VISIBLE);
                });
            }
        }, "bili-comments").start();
    }

    private View buildCommentRow(JSONObject item, boolean isSub) {
        long rpid = item.optLong("rpid");
        long rootId = item.optLong("root");
        JSONObject member = item.optJSONObject("member");
        String name = member == null ? "" : member.optString("uname");
        String avatarUrl = member == null ? "" : member.optString("avatar");
        JSONObject content = item.optJSONObject("content");
        String message = content == null ? "" : content.optString("message");
        long like = item.optLong("like");
        int rcount = item.optInt("rcount");

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.card_bg);
        int pad = isSub ? dp(10) : dp(14);
        row.setPadding(pad, dp(10), pad, dp(10));

        TextView head = new TextView(this);
        head.setText(name + (like > 0 ? "   赞 " + like : ""));
        head.setTextSize(isSub ? 11f : 12f);
        head.setTextColor(getColor(R.color.muted));
        row.addView(head);

        TextView body = new TextView(this);
        body.setText(message);
        body.setTextSize(isSub ? 13f : 14f);
        body.setTextColor(getColor(R.color.ink));
        body.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(4);
        row.addView(body, bodyLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        final long targetRoot = isSub ? (rootId == 0 ? rpid : rootId) : rpid;
        TextView replyBtn = new TextView(this);
        replyBtn.setText("回复");
        replyBtn.setTextSize(11f);
        replyBtn.setTextColor(getColor(R.color.accent));
        replyBtn.setPadding(0, dp(6), dp(14), 0);
        replyBtn.setOnClickListener(v -> {
            replyRoot = targetRoot;
            replyParent = rpid;
            replyName = name;
            refreshInputHint();
            input.requestFocus();
        });
        actions.addView(replyBtn);

        final LinearLayout subBox = new LinearLayout(this);
        subBox.setOrientation(LinearLayout.VERTICAL);
        subBox.setVisibility(View.GONE);

        if (!isSub && rcount > 0) {
            final TextView expand = new TextView(this);
            expand.setText("共 " + rcount + " 条回复");
            expand.setTextSize(11f);
            expand.setTextColor(getColor(R.color.accent));
            expand.setPadding(0, dp(6), dp(14), 0);
            expand.setOnClickListener(v -> {
                if (subBox.getVisibility() == View.VISIBLE) {
                    subBox.setVisibility(View.GONE);
                    expand.setText("共 " + rcount + " 条回复");
                } else {
                    subBox.setVisibility(View.VISIBLE);
                    expand.setText("收起回复");
                    if (subBox.getChildCount() == 0) loadSubReplies(rpid, subBox);
                }
            });
            actions.addView(expand);
        }

        row.addView(actions);

        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        int avatarSize = isSub ? 26 : 34;
        android.widget.ImageView avatar = buildAvatar(avatarSize);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(
                dp(avatarSize), dp(avatarSize));
        avatarLp.topMargin = dp(2);
        line.addView(avatar, avatarLp);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rowLp.leftMargin = dp(10);
        line.addView(row, rowLp);
        MainActivity.ImageLoader.load(avatarUrl, avatar);
        wrap.addView(line);

        if (!isSub) {
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.setMargins(dp(28), dp(6), 0, 0);
            wrap.addView(subBox, subLp);
        }

        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(dp(16), dp(6), dp(16), dp(6));
        holder.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return holder;
    }

    private void loadSubReplies(long rootRpid, LinearLayout container) {
        container.addView(buildTip("加载回复…"));
        new Thread(() -> {
            try {
                JSONObject o = getJson("https://api.bilibili.com/x/v2/reply/reply?type=1&oid="
                        + aid + "&root=" + rootRpid + "&pn=1&ps=10");
                JSONObject data = o.optJSONObject("data");
                JSONArray replies = data == null ? null : data.optJSONArray("replies");
                final JSONArray list = replies == null ? new JSONArray() : replies;
                runOnUiThread(() -> {
                    container.removeAllViews();
                    if (list.length() == 0) {
                        container.addView(buildTip("暂无回复"));
                        return;
                    }
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject item = list.optJSONObject(i);
                        if (item != null) container.addView(buildCommentRow(item, true));
                    }
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    container.removeAllViews();
                    container.addView(buildTip("回复加载失败"));
                });
            }
        }, "bili-subreplies").start();
    }

    private View buildTip(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTextColor(getColor(R.color.muted));
        tv.setPadding(0, dp(4), 0, dp(4));
        return tv;
    }

    // ================= 发送评论 =================

    private void onSendClick() {
        if (!BiliAuth.isLoggedIn(this)) {
            loginLauncher.launch(new Intent(this, BiliLoginActivity.class));
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "说点什么吧", Toast.LENGTH_SHORT).show();
            return;
        }
        sendComment(text);
    }

    private void sendComment(String text) {
        sendBtn.setEnabled(false);
        sendBtn.setAlpha(0.5f);
        final long rootId = replyRoot;
        final long parentId = replyParent;
        new Thread(() -> {
            try {
                Map<String, String> form = new HashMap<>();
                form.put("oid", String.valueOf(aid));
                form.put("type", "1");
                form.put("message", text);
                form.put("csrf", BiliAuth.csrf(this));
                if (rootId != 0) {
                    form.put("root", String.valueOf(rootId));
                    form.put("parent", String.valueOf(parentId));
                }
                JSONObject o = postForm("https://api.bilibili.com/x/v2/reply/add", form);
                int code = o.optInt("code");
                if (code != 0) {
                    throw new Exception(o.optString("message") + " (" + code + ")");
                }
                runOnUiThread(() -> {
                    sendBtn.setEnabled(true);
                    sendBtn.setAlpha(1f);
                    input.setText("");
                    replyRoot = 0;
                    replyParent = 0;
                    replyName = "";
                    refreshInputHint();
                    Toast.makeText(this, "已发送", Toast.LENGTH_SHORT).show();
                    loadComments(true);
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    sendBtn.setEnabled(true);
                    sendBtn.setAlpha(1f);
                    Toast.makeText(this, "发送失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "bili-send").start();
    }

    // ================= 工具 =================

    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Referer", "https://www.bilibili.com/video/" + bvid);
        conn.setRequestProperty("Origin", "https://www.bilibili.com");
        if (BiliAuth.isLoggedIn(this)) {
            conn.setRequestProperty("Cookie", BiliAuth.cookie(this));
        }
        return conn;
    }

    private JSONObject getJson(String url) throws Exception {
        HttpURLConnection conn = open(url);
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        return new JSONObject(readAll(in));
    }

    private JSONObject postForm(String url, Map<String, String> form) throws Exception {
        HttpURLConnection conn = open(url);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        try (OutputStream out = conn.getOutputStream()) {
            out.write(sb.toString().getBytes("UTF-8"));
        }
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

    private android.widget.ImageView buildAvatar(int sizeDp) {
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        android.graphics.drawable.GradientDrawable oval =
                new android.graphics.drawable.GradientDrawable();
        oval.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        oval.setColor(getColor(R.color.line));
        iv.setBackground(oval);
        iv.setClipToOutline(true);
        return iv;
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    private int playerHeight() {
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        int target = (int) (w * 0.46f);
        int cap = (int) (h * 0.34f);
        return Math.min(target, cap);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (player != null) {
            player.pause();
            WatchHistory.updatePosition(this, bvid, player.getCurrentPosition());
        }
    }

    @Override
    public void onBackPressed() {
        if (fullscreen) {
            toggleFullscreen();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) {
            WatchHistory.updatePosition(this, bvid, player.getCurrentPosition());
        }
        handler.removeCallbacksAndMessages(null);
        if (player != null) {
            player.release();
            player = null;
        }
    }
}

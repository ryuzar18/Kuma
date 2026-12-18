package com.ishar.kuma;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.jdtech.mpv.MPVLib;

/**
 * Player on libmpv (MPVLib). Playback state lives in mpv properties; this
 * activity is UI + the subtitle-import pipeline + queue bookkeeping.
 * mpv renders subtitles into the video surface itself, so they follow the
 * picture to the TV Presentation surface automatically.
 */
public final class PlayerActivity extends Activity implements MPVLib.EventObserver {
    private static final int SUBTITLE_PICK = 201;
    private static final int NAVY = KumaPalette.NAVY, TEAL = KumaPalette.ACCENT, WHITE = KumaPalette.WHITE;
    static final String SHADER_PREFS = "shader_settings";
    static final String SHADER_KEY = "shader_mode";
    static final String SHADER_OFF = "off", SHADER_AUTO = "auto", SHADER_ANIME4K = "anime4k", SHADER_ANIME4K_VL = "anime4k_vl", SHADER_FSRCNNX = "fsrcnnx";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService imports = Executors.newSingleThreadExecutor();
    private final PickerState picker = new PickerState();
    private final ExactSeekCoordinator seekCoordinator = new ExactSeekCoordinator();
    private boolean draggingTimeline, seeking, started, destroyed, compact, sidecarsStarted;
    private boolean controlsHidden, locked, fileLoaded, restoringPicker, subtitleImportInFlight;
    private boolean rememberedManual;
    private int importGeneration;
    private long activeSeekGeneration = -1;
    private long pendingSeekMs = -1;
    private int savedAid = -1;
    private String pendingSelectSubPath;

    private MPVLib mpv;
    private SurfaceView surface;
    private ExternalDisplayController externalDisplay;
    private SubtitleMemory subtitleMemory;
    private VideoQueue queue;
    private String videoUri;
    private long savedPosition;
    private boolean savedPlay = true;
    private double positionSec, durationSec, currentSpeed = 1.0;
    private boolean paused = true, eofReached;
    private double speedBeforeLongPress = -1;

    private final ArrayList<File> subFiles = new ArrayList<>();
    private final ArrayList<String> subLabels = new ArrayList<>();

    private TextView elapsed, duration, status, tvHint, seekFeedback, bufferingFeedback, titleLabel;
    private TextView tvChip, shaderChip, gestureFeedback;
    private SeekBar seek;
    private ImageButton playButton, previousButton, nextButton, visibilityButton;
    private GridLayout controls;
    private FrameLayout chrome, playbackViewport;
    private LinearLayout header, bottom;
    private int[] controlSafeInsets = new int[4];
    private int controlColumns, controlCell;
    private GestureDetector gestures;
    private final Runnable hideSeekFeedback = () -> { if (seekFeedback != null) seekFeedback.setVisibility(View.GONE); };
    private final Runnable hideGestureFeedback = () -> { if (gestureFeedback != null) gestureFeedback.setVisibility(View.GONE); };
    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()) && mpv != null) mpv.setPropertyBoolean("pause", true);
        }
    };
    private boolean noisyRegistered;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        configureFullscreen();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        videoUri = state != null ? state.getString("current_video_uri", getIntent().getStringExtra("video_uri")) : getIntent().getStringExtra("video_uri");
        controlsHidden = state != null && state.getBoolean("controls_hidden", false);
        if (videoUri == null || !SubtitleRules.localScheme(Uri.parse(videoUri).getScheme())) {
            Toast.makeText(this, "Choose a local video from your Kuma folders.", Toast.LENGTH_LONG).show(); finish(); return;
        }
        queue = VideoQueueStore.load(this, getIntent().getStringExtra("playback_queue"));
        VideoQueue.Entry initial = queue != null ? queue.entry(videoUri) : null;
        if (initial != null) bindQueueEntry(initial);
        else {
            if (state != null) {
                getIntent().putStringArrayListExtra("sidecar_uris", state.getStringArrayList("current_sidecar_uris"));
                getIntent().putStringArrayListExtra("sidecar_names", state.getStringArrayList("current_sidecar_names"));
            }
            queue = new VideoQueue(Collections.singletonList(new VideoQueue.Entry(videoUri, getIntent().getStringArrayListExtra("sidecar_uris"), getIntent().getStringArrayListExtra("sidecar_names"))));
        }
        if (state != null) {
            savedPosition = state.getLong("position"); savedPlay = state.getBoolean("play", true);
            savedAid = state.getInt("aid", -1);
            picker.pending = state.getBoolean("picker"); picker.position = state.getLong("picker_pos");
            picker.playWhenReady = state.getBoolean("picker_play"); compact = state.getBoolean("compact");
            ArrayList<String> paths = state.getStringArrayList("sub_paths"), names = state.getStringArrayList("sub_names");
            if (paths != null && names != null) for (int i = 0; i < Math.min(paths.size(), names.size()); i++) {
                File file = new File(paths.get(i));
                if (file.isFile()) { subFiles.add(file); subLabels.add(names.get(i)); }
            }
            sidecarsStarted = !subFiles.isEmpty();
        }
        subtitleMemory = new SubtitleMemory(this);
        restoreRememberedSubtitle();
        buildUi();
        externalDisplay = new ExternalDisplayController(this, surface, tv -> updateOutputStatus());
        registerReceiver(noisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        noisyRegistered = true;
    }

    private void configureFullscreen() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams attrs = getWindow().getAttributes();
            attrs.layoutInDisplayCutoutMode = android.os.Build.VERSION.SDK_INT >= 30 ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(attrs);
        }
        if (android.os.Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
            getWindow().getInsetsController().setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            getWindow().getInsetsController().hide(android.view.WindowInsets.Type.systemBars());
        }
    }
    @Override public void onWindowFocusChanged(boolean focused) { super.onWindowFocusChanged(focused); if (focused) configureFullscreen(); }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK); root.setFitsSystemWindows(false);
        FrameLayout usable = new FrameLayout(this); usable.setFitsSystemWindows(false);
        root.addView(usable, new FrameLayout.LayoutParams(-1, -1));
        playbackViewport = usable;
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int[] bars, cutout;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                android.graphics.Insets c = insets.getInsets(android.view.WindowInsets.Type.displayCutout());
                bars = new int[]{b.left, b.top, b.right, b.bottom}; cutout = new int[]{c.left, c.top, c.right, c.bottom};
            } else {
                bars = new int[]{insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom()};
                if (android.os.Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) { android.view.DisplayCutout c = insets.getDisplayCutout(); cutout = new int[]{c.getSafeInsetLeft(), c.getSafeInsetTop(), c.getSafeInsetRight(), c.getSafeInsetBottom()}; }
                else cutout = new int[4];
            }
            controlSafeInsets = PlayerLayoutPolicy.safeInsets(bars, cutout);
            applyControlInsets();
            if (android.os.Build.VERSION.SDK_INT >= 30) return android.view.WindowInsets.CONSUMED;
            android.view.WindowInsets consumed = insets.consumeSystemWindowInsets();
            return android.os.Build.VERSION.SDK_INT >= 28 ? consumed.consumeDisplayCutout() : consumed;
        });

        surface = new SurfaceView(this);
        usable.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) { if (externalDisplay != null) externalDisplay.phoneSurfaceReady(holder.getSurface()); }
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { if (externalDisplay != null) externalDisplay.phoneSurfaceChanged(width, height); }
            @Override public void surfaceDestroyed(SurfaceHolder holder) { if (externalDisplay != null) externalDisplay.phoneSurfaceGone(); }
        });

        // Gesture layer: above the video, below the chrome. High-frequency
        // actions (tap, double-tap seek, long-press speed) get no animation.
        View gestureLayer = new View(this);
        usable.addView(gestureLayer, new FrameLayout.LayoutParams(-1, -1));
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!locked) { controlsHidden = !controlsHidden; updateControlsVisibility(); }
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (locked || mpv == null) return true;
                boolean forward = e.getX() >= gestureLayer.getWidth() / 2f;
                skip(forward ? 10000 : -10000);
                showGestureFeedback(forward ? "+10s" : "−10s");
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (locked || mpv == null || speedBeforeLongPress >= 0) return;
                speedBeforeLongPress = currentSpeed;
                mpv.setPropertyDouble("speed", 2.0);
                showGestureFeedback("2× speed");
            }
        });
        gestureLayer.setOnTouchListener((v, event) -> {
            gestures.onTouchEvent(event);
            if ((event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) && speedBeforeLongPress >= 0) {
                if (mpv != null) mpv.setPropertyDouble("speed", speedBeforeLongPress);
                speedBeforeLongPress = -1;
                ui.removeCallbacks(hideGestureFeedback); ui.postDelayed(hideGestureFeedback, 400);
            }
            return true;
        });

        tvHint = label("Playing on your TV\nUse the phone controls", 18, TEAL); tvHint.setGravity(Gravity.CENTER); tvHint.setVisibility(View.GONE);
        usable.addView(tvHint, new FrameLayout.LayoutParams(-1, -1));
        chrome = new FrameLayout(this); usable.addView(chrome, new FrameLayout.LayoutParams(-1, -1));
        seekFeedback = overlayLabel();
        FrameLayout.LayoutParams seekOverlayBounds = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL); seekOverlayBounds.topMargin = dp(72);
        usable.addView(seekFeedback, seekOverlayBounds);
        gestureFeedback = overlayLabel();
        usable.addView(gestureFeedback, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        bufferingFeedback = overlayLabel();
        usable.addView(bufferingFeedback, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL); header.setPadding(dp(56), dp(8), dp(14), dp(8));
        header.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xdd071321, 0x00071321}));
        ImageButton back = iconButton("back", "Back to videos", false); back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(36), dp(36)));
        titleLabel = label("", 14, WHITE); titleLabel.setSingleLine(true); titleLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1); titleParams.setMargins(dp(12), 0, dp(8), 0);
        header.addView(titleLabel, titleParams);
        tvChip = chip("TV"); shaderChip = chip("");
        header.addView(tvChip); header.addView(shaderChip);
        ImageButton more = iconButton("more", "More options", false);
        more.setOnClickListener(v -> moreMenu());
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(dp(36), dp(36)); moreParams.setMargins(dp(8), 0, 0, 0);
        header.addView(more, moreParams);
        chrome.addView(header, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        bottom = new LinearLayout(this); bottom.setOrientation(LinearLayout.VERTICAL); bottom.setPadding(dp(10), dp(4), dp(10), dp(7));
        bottom.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x11071321, 0xdd071321}));
        status = label("", 11, 0xff9aaac2); status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); status.setVisibility(View.GONE); bottom.addView(status);
        LinearLayout timeline = new LinearLayout(this); timeline.setGravity(Gravity.CENTER_VERTICAL);
        elapsed = label("0:00", 12, WHITE); duration = label("—:—", 12, WHITE);
        elapsed.setTypeface(android.graphics.Typeface.MONOSPACE); duration.setTypeface(android.graphics.Typeface.MONOSPACE);
        seek = new SeekBar(this); seek.setMax(10000);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(TEAL)); seek.setThumbTintList(android.content.res.ColorStateList.valueOf(TEAL));
        timeline.addView(elapsed); timeline.addView(seek, new LinearLayout.LayoutParams(0, dp(36), 1)); timeline.addView(duration); bottom.addView(timeline);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean user) { if (user && durationSec > 0) elapsed.setText(time((long) (durationSec * 1000 * progress / 10000.0))); }
            public void onStartTrackingTouch(SeekBar bar) { draggingTimeline = true; }
            public void onStopTrackingTouch(SeekBar bar) { draggingTimeline = false; if (durationSec > 0) requestSeekPosition((long) (durationSec * 1000 * bar.getProgress() / 10000.0)); }
        });

        // Bottom control row, restored to the original 1.0.7 arrangement:
        // one row — subtitles, previous, -300s, -10s, play, +10s, +300s,
        // next, aspect. The 2.0 buttons live in the "more" menu instead.
        controls = new GridLayout(this); controls.setUseDefaultMargins(false);
        control("subtitles", "Subtitles", this::subtitleMenu, false);
        previousButton = control("previous", "Previous video", () -> switchVideo(-1), false);
        control("rewind300", "Rewind 300 seconds", () -> skip(-300000), false);
        control("rewind10", "Rewind 10 seconds", () -> skip(-10000), false);
        playButton = control("play", "Play", this::togglePlay, true);
        control("forward10", "Forward 10 seconds", () -> skip(10000), false);
        control("forward300", "Forward 300 seconds", () -> skip(300000), false);
        nextButton = control("next", "Next video", () -> switchVideo(1), false);
        control("fit", "Aspect ratio", this::aspectMenu, false);
        FrameLayout controlHost = new FrameLayout(this); controlHost.addView(controls, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        bottom.addView(controlHost, new LinearLayout.LayoutParams(-1, -2));
        chrome.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        // The manual toggle is OUTSIDE chrome, so hiding chrome cannot hide it.
        // In lock mode it becomes the unlock button — the only visible control.
        visibilityButton = iconButton("controlsHide", "Hide player controls", false);
        visibilityButton.setOnClickListener(v -> {
            if (locked) locked = false;
            else controlsHidden = !controlsHidden;
            updateControlsVisibility();
        });
        FrameLayout.LayoutParams toggleBounds = new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.START); toggleBounds.setMargins(dp(10), dp(8), dp(10), 0);
        usable.addView(visibilityButton, toggleBounds);
        usable.addOnLayoutChangeListener((v, l, t, right, b, ol, ot, or, ob) -> layoutControlGrid(Math.max(1, usable.getWidth() - bottom.getPaddingLeft() - bottom.getPaddingRight())));
        layoutControlGrid(Math.max(1, getResources().getDisplayMetrics().widthPixels - dp(20)));
        setContentView(root); root.requestApplyInsets();
        titleLabel.setText(displayName(Uri.parse(videoUri)));
        updateNavigationButtons(); updateControlsVisibility(); updateShaderChip(); updateCompact();
    }

    private TextView chip(String text) {
        TextView t = label(text, 11, TEAL); t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(3), dp(8), dp(3));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(KumaPalette.PANEL); bg.setCornerRadius(dp(12)); t.setBackground(bg);
        t.setVisibility(View.GONE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.setMargins(dp(6), 0, 0, 0); t.setLayoutParams(p);
        return t;
    }
    private void applyControlInsets() {
        int[] safe = controlSafeInsets;
        if (header != null) header.setPadding(dp(56) + safe[0], dp(8) + safe[1], dp(14) + safe[2], dp(8));
        if (bottom != null) {
            int horizontal = PlayerLayoutPolicy.centeredControlInset(safe[0], safe[2], dp(10));
            bottom.setPadding(horizontal, dp(4), horizontal, dp(7) + safe[3]);
            if (playbackViewport.getWidth() > 0) layoutControlGrid(Math.max(1, playbackViewport.getWidth() - 2 * horizontal));
        }
        if (visibilityButton != null) {
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) visibilityButton.getLayoutParams();
            int left = dp(10) + safe[0], top = dp(8) + safe[1];
            if (p.leftMargin != left || p.topMargin != top) { p.setMargins(left, top, dp(10), 0); visibilityButton.setLayoutParams(p); }
        }
    }
    private ImageButton control(String icon, String description, Runnable action, boolean primary) {
        FrameLayout cell = new FrameLayout(this); cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        cell.setOnClickListener(v -> { if (icon.startsWith("rewind") || icon.startsWith("forward")) seekHaptic(v); action.run(); });
        ImageButton button = iconButton(icon, description, primary);
        button.setOnClickListener(v -> { if (icon.startsWith("rewind") || icon.startsWith("forward")) seekHaptic(button); action.run(); });
        cell.addView(button, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        controls.addView(cell); return button;
    }
    private void seekHaptic(View view) {
        AccessibilityManager manager = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (manager != null && manager.isTouchExplorationEnabled()) return;
        int enabled = 1;
        try { enabled = Settings.System.getInt(getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 1); } catch (RuntimeException ignored) {}
        if (enabled != 0) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }
    private void layoutControlGrid(int available) {
        if (controls == null || controls.getChildCount() == 0) return;
        PlayerLayoutPolicy.Grid plan = PlayerLayoutPolicy.grid(available, dp(44), dp(36), controls.getChildCount());
        if (controlColumns == plan.columns && controlCell == plan.cell) return;
        controlColumns = plan.columns; controlCell = plan.cell;
        controls.setColumnCount(GridLayout.UNDEFINED); controls.setRowCount(GridLayout.UNDEFINED);
        for (int i = 0; i < controls.getChildCount(); i++) {
            GridLayout.LayoutParams params = new GridLayout.LayoutParams(GridLayout.spec(i / plan.columns), GridLayout.spec(i % plan.columns));
            params.width = plan.cell; params.height = plan.cell; controls.getChildAt(i).setLayoutParams(params);
            FrameLayout cell = (FrameLayout) controls.getChildAt(i); View button = cell.getChildAt(0);
            FrameLayout.LayoutParams size = (FrameLayout.LayoutParams) button.getLayoutParams();
            size.width = size.height = Math.max(1, Math.min(dp(36), plan.cell - dp(4))); button.setLayoutParams(size);
        }
        controls.setColumnCount(plan.columns); controls.setRowCount(plan.rows);
    }
    private void updateControlsVisibility() {
        boolean show = !controlsHidden && !locked;
        chrome.setVisibility(show ? View.VISIBLE : View.GONE);
        if (locked) {
            visibilityButton.setImageDrawable(new ControlIcon("unlock", WHITE));
            visibilityButton.setContentDescription("Unlock controls");
        } else {
            visibilityButton.setImageDrawable(new ControlIcon(controlsHidden ? "controlsShow" : "controlsHide", WHITE));
            visibilityButton.setContentDescription(controlsHidden ? "Show player controls" : "Hide player controls");
        }
        // Lift subtitles above the bottom bar while chrome is up (mpv draws them in-surface).
        if (mpv != null) mpv.setPropertyDouble("sub-pos", show ? 92.0 : 100.0);
    }
    private ImageButton iconButton(String kind, String description, boolean primary) {
        ImageButton button = new ImageButton(this);
        button.setImageDrawable(new ControlIcon(kind, primary ? NAVY : WHITE));
        button.setContentDescription(description);
        button.setPadding(dp(6), dp(6), dp(6), dp(6));
        button.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(primary ? TEAL : KumaPalette.PANEL); bg.setCornerRadius(dp(primary ? 16 : 12));
        button.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(KumaPalette.RIPPLE), bg, null));
        return button;
    }
    private TextView label(String text, int size, int color) { TextView t = new TextView(this); t.setText(text); t.setTextSize(size); t.setTextColor(color); t.setGravity(Gravity.CENTER_VERTICAL); return t; }
    private TextView overlayLabel() {
        TextView t = label("", 16, WHITE); t.setGravity(Gravity.CENTER); t.setPadding(dp(14), dp(8), dp(14), dp(8));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xcc071321); bg.setCornerRadius(dp(16)); t.setBackground(bg); t.setVisibility(View.GONE); t.setClickable(false); t.setFocusable(false); return t;
    }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private static String time(long ms) {
        long seconds = Math.max(0, ms / 1000);
        return seconds >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60)
                               : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
    private void showGestureFeedback(String text) {
        if (gestureFeedback == null) return;
        ui.removeCallbacks(hideGestureFeedback);
        gestureFeedback.setText(text); gestureFeedback.setVisibility(View.VISIBLE);
        ui.postDelayed(hideGestureFeedback, 700);
    }

    // ------------------------------------------------------------- mpv core

    @Override protected void onStart() {
        super.onStart(); started = true;
        if (videoUri != null && !isFinishing()) { ensurePlayer(); if (externalDisplay != null) externalDisplay.start(mpv); }
    }
    private void ensurePlayer() {
        if (mpv != null) return;
        mpv = MPVLib.create(this);
        mpv.setOptionString("vo", "gpu-next");
        mpv.setOptionString("gpu-context", "android");
        mpv.setOptionString("opengl-es", "yes");
        // mediacodec-copy: frames pass through the GPU VO, so GLSL shaders apply.
        // Plain mediacodec renders to a bypass surface and shaders would not.
        mpv.setOptionString("hwdec", "mediacodec-copy");
        mpv.setOptionString("ao", "audiotrack,opensles");
        mpv.setOptionString("input-default-bindings", "no");
        mpv.setOptionString("input-vo-keyboard", "no");
        mpv.setOptionString("sub-auto", "no");
        mpv.setOptionString("save-position-on-quit", "no");
        // Upstream mpv-android init: keep the VO from grabbing a window
        // before a surface exists, and stay idle until the first loadfile.
        mpv.setOptionString("force-window", "no");
        mpv.setOptionString("idle", "once");
        mpv.addObserver(this);
        mpv.init();
        applyShader(false);
        mpv.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE);
        mpv.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE);
        mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG);
        mpv.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG);
        mpv.observeProperty("eof-reached", MPVLib.MpvFormat.MPV_FORMAT_FLAG);
        mpv.observeProperty("seeking", MPVLib.MpvFormat.MPV_FORMAT_FLAG);
        mpv.observeProperty("speed", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE);
        fileLoaded = false;
        pendingSeekMs = savedPosition > 0 ? savedPosition : -1;
        mpv.command(new String[]{"loadfile", videoUri});
        mpv.setPropertyBoolean("pause", picker.pending ? true : !savedPlay);
        if (!sidecarsStarted) { sidecarsStarted = true; importSidecars(); }
    }
    private void releasePlayer() {
        if (mpv == null) return;
        mpv.removeObserver(this);
        mpv.destroy();
        mpv = null; fileLoaded = false;
    }

    // EventObserver callbacks arrive on a native thread; marshal to UI.
    @Override public void eventProperty(String property, double value) {
        ui.post(() -> {
            if (mpv == null) return;
            switch (property) {
                case "time-pos":
                    positionSec = value;
                    if (!draggingTimeline && !seekCoordinator.hasPending()) {
                        elapsed.setText(time((long) (value * 1000)));
                        if (durationSec > 0 && !seeking) seek.setProgress((int) Math.min(10000, value * 10000.0 / durationSec));
                    }
                    break;
                case "duration":
                    durationSec = value;
                    duration.setText(value > 0 ? time((long) (value * 1000)) : "—:—");
                    seek.setEnabled(value > 0);
                    break;
                case "speed":
                    currentSpeed = value;
                    break;
            }
        });
    }
    @Override public void eventProperty(String property, boolean value) {
        ui.post(() -> {
            if (mpv == null) return;
            switch (property) {
                case "pause":
                    paused = value;
                    playButton.setImageDrawable(new ControlIcon(value ? "play" : "pause", NAVY));
                    playButton.setContentDescription(value ? "Play" : "Pause");
                    break;
                case "paused-for-cache":
                    setBufferingFeedback(value);
                    break;
                case "eof-reached":
                    eofReached = value;
                    if (value) { playButton.setImageDrawable(new ControlIcon("play", NAVY)); playButton.setContentDescription("Play"); }
                    break;
                case "seeking":
                    if (!value) completeSeekIfNeeded();
                    break;
            }
        });
    }
    @Override public void event(int eventId) {
        if (eventId == MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED) {
            ui.post(() -> {
                if (mpv == null) return;
                fileLoaded = true;
                if (pendingSeekMs > 0) { requestSeekPosition(pendingSeekMs); pendingSeekMs = -1; }
                applyLoadedSubtitles();
                if (savedAid >= 0) { mpv.setPropertyInt("aid", savedAid); savedAid = -1; }
                updateOutputStatus();
            });
        } else if (eventId == MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART) {
            ui.post(this::completeSeekIfNeeded);
        }
    }
    @Override public void eventEndFile(int reason, int error) {
        // mpv end-file reasons: 0 EOF, 2 stop, 3 quit, 4 error, 5 redirect.
        if (reason == 4) ui.post(() -> {
            seekCoordinator.cancel(); seeking = false;
            setPlayerStatus("Playback unavailable");
            message("This video could not be decoded on this phone. (mpv error " + error + ")");
        });
    }

    // ------------------------------------------------------------ transport

    private void togglePlay() {
        if (mpv == null) return;
        if (eofReached) { requestSeekPosition(0); mpv.setPropertyBoolean("pause", false); }
        else mpv.setPropertyBoolean("pause", !paused);
    }
    private boolean seekable() { return mpv != null && fileLoaded && durationSec > 0; }
    private void skip(long delta) {
        if (!seekable()) return;
        ExactSeekCoordinator.SeekRequest request = seekCoordinator.requestOffset((long) (positionSec * 1000), (long) (durationSec * 1000), delta);
        showSeekFeedback(delta); dispatchSeekRequest(request);
    }
    private void requestSeekPosition(long positionMs) {
        if (!seekable()) { pendingSeekMs = positionMs; return; }
        ExactSeekCoordinator.SeekRequest request = seekCoordinator.requestPosition(positionMs, (long) (durationSec * 1000));
        showSeekFeedback(null); dispatchSeekRequest(request);
    }
    private void showSeekFeedback(Long delta) {
        if (!seekCoordinator.hasPending()) return;
        seeking = true; long target = seekCoordinator.desiredPosition();
        if (seekFeedback != null) {
            ui.removeCallbacks(hideSeekFeedback);
            seekFeedback.setText(delta == null ? "Seeking… " + time(target) : signedTime(delta));
            seekFeedback.setVisibility(View.VISIBLE);
            ui.postDelayed(hideSeekFeedback, 1200);
        }
        elapsed.setText(time(target));
        if (durationSec > 0 && !draggingTimeline) seek.setProgress((int) Math.min(10000, target * 10000.0 / (durationSec * 1000)));
    }
    private String signedTime(long delta) { return (delta < 0 ? "−" : "+") + time(Math.abs(delta)); }
    private void dispatchSeekRequest(ExactSeekCoordinator.SeekRequest request) {
        if (request == null || mpv == null) return;
        activeSeekGeneration = request.generation;
        seeking = true;
        mpv.command(new String[]{"seek", String.format(Locale.ROOT, "%.3f", request.positionMs / 1000.0), "absolute+exact"});
    }
    private void completeSeekIfNeeded() {
        if (!seekCoordinator.hasPending() || mpv == null) return;
        ExactSeekCoordinator.SeekRequest next = seekCoordinator.complete(activeSeekGeneration);
        if (next != null) { dispatchSeekRequest(next); return; }
        if (!seekCoordinator.hasPending()) { seeking = false; updateOutputStatus(); }
    }

    private void bindQueueEntry(VideoQueue.Entry entry) {
        getIntent().putExtra("video_uri", entry.uri);
        getIntent().putStringArrayListExtra("sidecar_uris", new ArrayList<>(entry.sidecarUris));
        getIntent().putStringArrayListExtra("sidecar_names", new ArrayList<>(entry.sidecarNames));
    }
    private void updateNavigationButtons() {
        boolean previous = queue != null && queue.adjacent(videoUri, -1) != null, next = queue != null && queue.adjacent(videoUri, 1) != null;
        if (previousButton != null) { previousButton.setEnabled(previous); previousButton.setAlpha(previous ? 1f : .35f); }
        if (nextButton != null) { nextButton.setEnabled(next); nextButton.setAlpha(next ? 1f : .35f); }
    }
    private void switchVideo(int direction) {
        if (mpv == null || picker.pending || queue == null) return;
        VideoQueue.Entry target = queue.adjacent(videoUri, direction); if (target == null) return;
        boolean play = !paused;
        seekCoordinator.cancel(); seeking = false; activeSeekGeneration = -1;
        // Invalidate asynchronous subtitle imports BEFORE changing URI. Never carry
        // manual mode or imported files into another video.
        ++importGeneration; subtitleImportInFlight = false;
        subFiles.clear(); subLabels.clear(); pendingSelectSubPath = null; rememberedManual = false; sidecarsStarted = false; savedAid = -1; restoringPicker = false;
        videoUri = target.uri; bindQueueEntry(target); savedPosition = 0; savedPlay = play;
        fileLoaded = false; positionSec = 0; durationSec = 0; eofReached = false;
        restoreRememberedSubtitle();
        seek.setProgress(0); elapsed.setText("0:00"); duration.setText("—:—"); setPlayerStatus("");
        titleLabel.setText(displayName(Uri.parse(videoUri)));
        pendingSeekMs = -1;
        mpv.command(new String[]{"loadfile", videoUri, "replace"});
        mpv.setPropertyBoolean("pause", !play);
        if (!sidecarsStarted) { sidecarsStarted = true; importSidecars(); }
        updateNavigationButtons();
    }

    // --------------------------------------------------------------- menus

    private void toggleLock() {
        locked = true; controlsHidden = false;
        updateControlsVisibility();
    }
    /** The 2.0-only controls, kept reachable after the 1.0.7 grid restore. */
    private void moreMenu() {
        String[] labels = {"Playback speed", "Audio track", "Video enhancement shader", "Lock controls", "About TV playback"};
        new AlertDialog.Builder(this).setTitle("More")
            .setItems(labels, (d, w) -> {
                switch (w) {
                    case 0: speedMenu(); break;
                    case 1: audioMenu(); break;
                    case 2: shaderMenu(); break;
                    case 3: toggleLock(); break;
                    default: tvHelp(); break;
                }
            })
            .setNegativeButton("Close", null).show();
    }
    private void tvHelp() {
        new AlertDialog.Builder(this).setTitle("TV video, phone controls")
            .setMessage("Connect an external display using your phone's Android display settings or cable. When Android exposes a separate presentation display, Kuma sends only the video and active subtitles there; this phone remains the controller. If Android exposes only a cloned mirror, the TV mirrors the whole phone UI instead. Kuma uses no Google Cast or streaming protocol. Original aspect ratio is preserved without crop/stretch. Android and your devices determine transport, audio routing, resolution and compatibility. Hardware volume keys work; volume gestures are disabled.")
            .setPositiveButton("OK", null).show();
    }
    private void aspectMenu() {
        new AlertDialog.Builder(this).setTitle("Original ratio — no crop or stretch")
            .setSingleChoiceItems(new String[]{"Fit — full video, no crop", "Compact — smaller, same ratio"}, compact ? 1 : 0,
                (d, w) -> { compact = w == 1; updateCompact(); d.dismiss(); })
            .setNegativeButton("Close", null).show();
    }
    private void updateCompact() {
        if (surface != null) { surface.setScaleX(compact ? .8f : 1f); surface.setScaleY(compact ? .8f : 1f); }
    }
    private void speedMenu() {
        if (mpv == null) return;
        final float[] speeds = {.75f, 1f, 1.25f, 1.5f, 2f};
        String[] labels = new String[speeds.length]; int checked = 1;
        for (int i = 0; i < speeds.length; i++) {
            labels[i] = trimSpeed(speeds[i]) + "×";
            if (Math.abs(currentSpeed - speeds[i]) < .01) checked = i;
        }
        new AlertDialog.Builder(this).setTitle("Playback speed")
            .setSingleChoiceItems(labels, checked, (d, w) -> { mpv.setPropertyDouble("speed", speeds[w]); d.dismiss(); })
            .setNegativeButton("Close", null).show();
    }
    private static String trimSpeed(float v) { return v == Math.floor(v) ? String.valueOf((int) v) : String.valueOf(v); }

    private static final class Track {
        final int id; final String label; final boolean selected; final boolean external; final String externalPath;
        Track(int id, String label, boolean selected, boolean external, String externalPath) {
            this.id = id; this.label = label; this.selected = selected; this.external = external; this.externalPath = externalPath;
        }
    }
    private List<Track> tracks(String type) {
        ArrayList<Track> result = new ArrayList<>();
        if (mpv == null) return result;
        Integer count = mpv.getPropertyInt("track-list/count");
        if (count == null) return result;
        for (int i = 0; i < count; i++) {
            String base = "track-list/" + i + "/";
            if (!type.equals(mpv.getPropertyString(base + "type"))) continue;
            Integer id = mpv.getPropertyInt(base + "id"); if (id == null) continue;
            String title = mpv.getPropertyString(base + "title");
            String lang = mpv.getPropertyString(base + "lang");
            Boolean selected = mpv.getPropertyBoolean(base + "selected");
            Boolean external = mpv.getPropertyBoolean(base + "external");
            String externalPath = mpv.getPropertyString(base + "external-filename");
            String label = title != null && !title.isEmpty() ? title
                    : (externalPath != null ? new File(externalPath).getName()
                    : ((lang != null ? lang : "Undetermined") + " • track " + id));
            result.add(new Track(id, label, selected != null && selected, external != null && external, externalPath));
        }
        return result;
    }
    private void audioMenu() {
        if (mpv == null) return;
        List<Track> audio = tracks("audio");
        if (audio.isEmpty()) { message("No selectable audio tracks."); return; }
        ArrayList<String> labels = new ArrayList<>();
        for (Track t : audio) labels.add((t.selected ? "✓ " : "") + t.label);
        new AlertDialog.Builder(this).setTitle("Audio track")
            .setItems(labels.toArray(new String[0]), (d, w) -> mpv.setPropertyInt("aid", audio.get(w).id)).show();
    }
    private void subtitleMenu() {
        if (mpv == null) return;
        if (subtitleImportInFlight) { message("Finishing local subtitles. Please try again in a moment."); return; }
        ArrayList<String> labels = new ArrayList<>(); ArrayList<Runnable> actions = new ArrayList<>();
        labels.add("Choose local subtitle…"); actions.add(this::openSubtitlePicker);
        labels.add("Off"); actions.add(() -> {
            pendingSelectSubPath = null;
            subtitleMemory.mode(videoUri, SubtitleMemory.OFF);
            mpv.setPropertyString("sid", "no");
        });
        labels.add("Automatic / default"); actions.add(this::automaticSubtitles);
        for (Track t : tracks("sub")) {
            labels.add((t.selected ? "✓ " : "") + t.label);
            actions.add(() -> selectSubtitleTrack(t));
        }
        new AlertDialog.Builder(this).setTitle("Local subtitles")
            .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
            .setNegativeButton("Close", null).show();
    }
    private void selectSubtitleTrack(Track t) {
        if (mpv == null) return;
        pendingSelectSubPath = null;
        if (t.external && t.externalPath != null) {
            File file = new File(t.externalPath);
            subtitleMemory.remember(videoUri, file, t.label);
            rememberedManual = true;
        } else subtitleMemory.mode(videoUri, SubtitleMemory.AUTO);
        mpv.setPropertyInt("sid", t.id);
    }
    private void automaticSubtitles() {
        if (mpv == null) return;
        if (subtitleImportInFlight) { message("Finishing local subtitles. Please try again in a moment."); return; }
        pendingSelectSubPath = null; rememberedManual = false;
        subtitleMemory.mode(videoUri, SubtitleMemory.AUTO);
        // Remove previously imported local files, then re-add this video's sidecars.
        for (Track t : tracks("sub")) if (t.external) mpv.command(new String[]{"sub-remove", String.valueOf(t.id)});
        subFiles.clear(); subLabels.clear();
        mpv.setPropertyString("sid", "auto");
        importSidecars();
    }

    // -------------------------------------------------------------- shaders

    String shaderMode() {
        return getSharedPreferences(SHADER_PREFS, MODE_PRIVATE).getString(SHADER_KEY, SHADER_AUTO);
    }
    static String shaderLabel(String mode) {
        switch (mode) {
            case SHADER_AUTO: return "Auto";
            case SHADER_ANIME4K: return "Anime4K";
            case SHADER_ANIME4K_VL: return "Anime4K Quality";
            case SHADER_FSRCNNX: return "FSRCNNX";
            default: return "Off";
        }
    }
    /** Copies bundled .glsl assets to real files (mpv needs paths) and joins them for glsl-shaders. */
    private String shaderPathList(String mode) {
        String[] names;
        switch (mode) {
            case SHADER_AUTO:
            case SHADER_ANIME4K: names = new String[]{"Anime4K_Restore_CNN_M.glsl", "Anime4K_Upscale_CNN_x2_M.glsl"}; break;
            case SHADER_ANIME4K_VL: names = new String[]{"Anime4K_Restore_CNN_VL.glsl", "Anime4K_Upscale_CNN_x2_VL.glsl"}; break;
            case SHADER_FSRCNNX: names = new String[]{"FSRCNNX_x2_8-0-4-1.glsl"}; break;
            default: return "";
        }
        File dir = new File(getFilesDir(), "shaders");
        if (!dir.isDirectory()) dir.mkdirs();
        StringBuilder joined = new StringBuilder();
        for (String name : names) {
            File out = new File(dir, name);
            if (!out.isFile() || out.length() == 0) {
                try (InputStream in = getAssets().open("shaders/" + name)) {
                    Files.write(out.toPath(), in.readAllBytes());
                } catch (Exception e) { return ""; }
            }
            if (joined.length() > 0) joined.append(':');
            joined.append(out.getAbsolutePath());
        }
        return joined.toString();
    }
    private void applyShader(boolean announce) {
        if (mpv == null) return;
        String mode = shaderMode();
        String paths = SHADER_OFF.equals(mode) ? "" : shaderPathList(mode);
        if (!SHADER_OFF.equals(mode) && paths.isEmpty()) {
            message("Shader files could not be prepared.");
            mode = SHADER_OFF;
        }
        mpv.setPropertyString("glsl-shaders", paths);
        updateShaderChip();
        if (announce) message(SHADER_OFF.equals(mode) ? "Shader off." : "Shader: " + shaderLabel(mode));
    }
    private void updateShaderChip() {
        if (shaderChip == null) return;
        String mode = shaderMode();
        boolean active = !SHADER_OFF.equals(mode);
        shaderChip.setText(active ? shaderLabel(mode) : "");
        shaderChip.setVisibility(active ? View.VISIBLE : View.GONE);
    }
    private void shaderMenu() {
        final String[] modes = {SHADER_AUTO, SHADER_OFF, SHADER_FSRCNNX, SHADER_ANIME4K, SHADER_ANIME4K_VL};
        String[] labels = {"Auto — Anime4K balanced", "Off", "FSRCNNX — sharpness x2", "Anime4K — balanced", "Anime4K — quality (heavier)"};
        int checked = 0;
        for (int i = 0; i < modes.length; i++) if (modes[i].equals(shaderMode())) checked = i;
        new AlertDialog.Builder(this).setTitle("Video enhancement shader")
            .setSingleChoiceItems(labels, checked, (d, w) -> {
                getSharedPreferences(SHADER_PREFS, MODE_PRIVATE).edit().putString(SHADER_KEY, modes[w]).apply();
                applyShader(true);
                d.dismiss();
            })
            .setNegativeButton("Close", null).show();
    }

    // ------------------------------------------------------------ subtitles

    private void restoreRememberedSubtitle() {
        if (subFiles.isEmpty() && SubtitleMemory.MANUAL.equals(subtitleMemory.mode(videoUri))) {
            File remembered = subtitleMemory.file(videoUri);
            if (remembered != null) {
                subFiles.add(remembered); subLabels.add(subtitleMemory.label(videoUri));
                pendingSelectSubPath = remembered.getAbsolutePath();
                rememberedManual = true; sidecarsStarted = true;
            } else message("Remembered subtitle is missing. Choose a local subtitle again.");
        } else rememberedManual = !subFiles.isEmpty() && SubtitleMemory.MANUAL.equals(subtitleMemory.mode(videoUri));
    }
    /** Adds every imported local subtitle file to the loaded video and applies the remembered mode. */
    private void applyLoadedSubtitles() {
        if (mpv == null) return;
        boolean off = SubtitleMemory.OFF.equals(subtitleMemory.mode(videoUri));
        for (int i = 0; i < subFiles.size(); i++) {
            boolean select = !off && (pendingSelectSubPath != null
                    ? subFiles.get(i).getAbsolutePath().equals(pendingSelectSubPath)
                    : i == 0);
            mpv.command(new String[]{"sub-add", subFiles.get(i).getAbsolutePath(), select ? "select" : "auto"});
        }
        if (off) mpv.setPropertyString("sid", "no");
        pendingSelectSubPath = null;
    }
    private void openSubtitlePicker() {
        if (mpv == null || picker.pending) return;
        if (subtitleImportInFlight) { message("Finishing local subtitles. Please try again in a moment."); return; }
        picker.begin((long) (positionSec * 1000), !paused);
        mpv.setPropertyBoolean("pause", true);
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, SUBTITLE_PICK); }
        catch (Exception e) { picker.finish(); restoringPicker = true; restorePickerSnapshot(); message("No Android file picker is available."); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != SUBTITLE_PICK) return;
        picker.finish(); restoringPicker = true;
        if (started) { ensurePlayer(); restorePickerSnapshot(); }
        // Cancellation does not replace, clear or seek the media.
        if (result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            if (!SubtitleRules.localScheme(uri.getScheme())) { message("Only local subtitle files are accepted."); return; }
            importSubtitles(Collections.singletonList(uri.toString()), null, true);
        }
    }
    private void restorePickerSnapshot() {
        if (mpv == null) return;
        if (Math.abs(positionSec * 1000 - picker.position) > 700) requestSeekPosition(picker.position);
        mpv.setPropertyBoolean("pause", !picker.playWhenReady);
        savedPosition = picker.position; savedPlay = picker.playWhenReady; restoringPicker = false;
    }
    private void importSidecars() {
        ArrayList<String> uris = getIntent().getStringArrayListExtra("sidecar_uris");
        if (!rememberedManual && uris != null && !uris.isEmpty()) importSubtitles(uris, getIntent().getStringArrayListExtra("sidecar_names"), false);
    }
    private void importSubtitles(List<String> uris, List<String> names, boolean select) {
        final String importVideoUri = videoUri;
        final int generation = ++importGeneration;
        subtitleImportInFlight = true;
        imports.execute(() -> {
            ArrayList<File> files = new ArrayList<>(); ArrayList<String> labels = new ArrayList<>(); String problem = null;
            int limit = Math.min(uris.size(), 16);
            for (int i = 0; i < limit && !Thread.currentThread().isInterrupted(); i++) try {
                Uri uri = Uri.parse(uris.get(i));
                if (!SubtitleRules.localScheme(uri.getScheme())) throw new IllegalArgumentException("Only local subtitle files are accepted.");
                String name = names != null && i < names.size() ? names.get(i) : displayName(uri);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalArgumentException("Subtitle cannot be read.");
                    byte[] buffer = new byte[8192]; int count;
                    while ((count = in.read(buffer)) != -1) {
                        if (bytes.size() + count > SubtitleRules.MAX_BYTES) throw new IllegalArgumentException("Subtitle exceeds 8 MiB.");
                        bytes.write(buffer, 0, count);
                    }
                }
                String text = SubtitleRules.validateAndDecode(name, bytes.toByteArray());
                File subtitleDir = new File(getFilesDir(), "subtitles");
                if (!subtitleDir.isDirectory() && !subtitleDir.mkdirs()) throw new IllegalArgumentException("Cannot create private subtitle storage.");
                File cache = File.createTempFile("kuma-sub-", "." + SubtitleRules.extension(name), subtitleDir);
                Files.write(cache.toPath(), text.getBytes(StandardCharsets.UTF_8));
                files.add(cache); labels.add(name);
            } catch (Exception e) { problem = e.getMessage() != null ? e.getMessage() : "Subtitle cannot be read."; }
            final String issue = problem;
            ui.post(() -> {
                if (destroyed || generation != importGeneration || !importVideoUri.equals(videoUri)) { for (File f : files) f.delete(); return; }
                subtitleImportInFlight = false;
                if (!files.isEmpty()) {
                    if (select) { subFiles.clear(); subLabels.clear(); }
                    for (int i = 0; i < files.size(); i++) { subFiles.add(files.get(i)); subLabels.add(labels.get(i)); }                    if (select) {
                        subtitleMemory.remember(importVideoUri, files.get(0), labels.get(0));
                        rememberedManual = true;
                        pendingSelectSubPath = files.get(0).getAbsolutePath();
                    }
                    if (mpv != null && fileLoaded) {
                        boolean off = SubtitleMemory.OFF.equals(subtitleMemory.mode(videoUri));
                        for (int i = 0; i < files.size(); i++) {
                            boolean pick = select && i == 0 && !off;
                            mpv.command(new String[]{"sub-add", files.get(i).getAbsolutePath(), pick ? "select" : "auto"});
                        }
                        if (off) mpv.setPropertyString("sid", "no");
                        if (select) pendingSelectSubPath = null;
                    }
                    message(select ? "Local subtitle added." : "Matching local subtitles loaded.");
                }
                if (issue != null) message("Subtitle not loaded: " + issue);
            });
        });
    }
    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) { String n = c.getString(0); if (n != null) return n; }
        } catch (Exception ignored) {}
        String name = uri.getLastPathSegment(); return name != null ? name : "Video";
    }

    // ------------------------------------------------------------- lifecycle

    private void setPlayerStatus(String value) {
        if (status == null) return;
        status.setText(value == null ? "" : value);
        status.setVisibility(value == null || value.isEmpty() ? View.GONE : View.VISIBLE);
    }
    private void setBufferingFeedback(boolean visible) {
        if (bufferingFeedback != null) { bufferingFeedback.setText("Buffering…"); bufferingFeedback.setVisibility(visible ? View.VISIBLE : View.GONE); }
    }
    private void updateOutputStatus() {
        boolean television = externalDisplay != null && externalDisplay.isOnTelevision();
        if (tvHint != null) tvHint.setVisibility(television ? View.VISIBLE : View.GONE);
        if (tvChip != null) tvChip.setVisibility(television ? View.VISIBLE : View.GONE);
        if (seekCoordinator.hasPending()) { showSeekFeedback(null); return; }
        setPlayerStatus("");
    }
    @Override protected void onStop() {
        started = false;
        if (externalDisplay != null) externalDisplay.stop();
        seekCoordinator.cancel(); seeking = false; activeSeekGeneration = -1;
        if (mpv != null) {
            if (picker.retainPlayerOnStop()) mpv.setPropertyBoolean("pause", true); // retained, surface binding intact
            else {
                savedPosition = (long) (positionSec * 1000); savedPlay = !paused;
                Integer aid = mpv.getPropertyInt("aid"); savedAid = aid != null ? aid : -1;
                releasePlayer();
            }
        }
        super.onStop();
    }
    @Override public void onConfigurationChanged(Configuration config) { super.onConfigurationChanged(config); configureFullscreen(); getWindow().getDecorView().requestApplyInsets(); }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("current_video_uri", videoUri); out.putBoolean("controls_hidden", controlsHidden);
        out.putStringArrayList("current_sidecar_uris", getIntent().getStringArrayListExtra("sidecar_uris"));
        out.putStringArrayList("current_sidecar_names", getIntent().getStringArrayListExtra("sidecar_names"));
        out.putLong("position", mpv != null ? (long) (positionSec * 1000) : savedPosition);
        out.putBoolean("play", mpv != null ? !paused : savedPlay);
        if (mpv != null) { Integer aid = mpv.getPropertyInt("aid"); if (aid != null) out.putInt("aid", aid); }
        out.putBoolean("picker", picker.pending); out.putLong("picker_pos", picker.position);
        out.putBoolean("picker_play", picker.playWhenReady); out.putBoolean("compact", compact);
        ArrayList<String> paths = new ArrayList<>(), names = new ArrayList<>();
        for (int i = 0; i < subFiles.size(); i++) { paths.add(subFiles.get(i).getAbsolutePath()); names.add(subLabels.get(i)); }
        out.putStringArrayList("sub_paths", paths); out.putStringArrayList("sub_names", names);
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy() {
        if (externalDisplay != null) externalDisplay.stop();
        destroyed = true; importGeneration++; seekCoordinator.cancel(); seeking = false;
        ui.removeCallbacksAndMessages(null); imports.shutdownNow();
        if (noisyRegistered) { unregisterReceiver(noisyReceiver); noisyRegistered = false; }
        releasePlayer();
        super.onDestroy();
    }
    private void message(String text) { if (!destroyed) Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
}

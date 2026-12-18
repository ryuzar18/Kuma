package com.ishar.kuma;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import dev.jdtech.mpv.MPVLib;

/**
 * Android supplies the display transport. Never casts or streams a media URI.
 * mpv renders into exactly one surface at a time: when a Presentation display
 * appears, the video output is moved to the TV's SurfaceView and back again
 * when it goes away — playback itself is never restarted.
 *
 * Surface swaps follow the upstream mpv-android contract (BaseMPVView.kt):
 * the video output is torn down (vo=null, force-window=no) BEFORE the
 * surface is detached, and re-enabled (attach, force-window=yes, vo=gpu-next,
 * android-surface-size, video no->auto to force a frame) ONLY inside the new
 * surface's surfaceCreated. A plain detach+attach is not enough: mpv's
 * Android GPU context creates its EGL surface once at VO init and never
 * rebinds it to a new wid while the VO lives (deep research 2026-12-15).
 * That is why 2.0.2's persistent rebind still left the TV black.
 */
final class ExternalDisplayController implements DisplayManager.DisplayListener {
    interface Listener { void onOutputChanged(boolean television); }
    /** Live swap state for the temporary diagnostic overlay in PlayerActivity. */
    interface DiagListener { void onDiagChanged(String text); }
    private static final String VO_IN_USE = "gpu-next";
    /** Give the TV surface this long to appear before returning video to the phone. */
    private static final long TV_SURFACE_TIMEOUT_MS = 3000;
    private final Activity activity;
    private final SurfaceView phone;
    private final Listener listener;
    private final DisplayManager manager;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MPVLib mpv;
    private VideoPresentation presentation;
    private Surface phoneSurface, tvSurface;
    private int phoneWidth, phoneHeight, tvWidth, tvHeight;
    private int selectedDisplayId = -1;
    /** The surface mpv is currently attached to with the VO enabled, or null. */
    private Surface attachedSurface;
    private boolean voOn;
    private boolean listening;
    private DiagListener diagListener;

    ExternalDisplayController(Activity activity, SurfaceView phone, Listener listener) {
        this.activity = activity; this.phone = phone; this.listener = listener;
        manager = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
    }
    void start(MPVLib mpv) {
        // A fresh mpv instance is attached to nothing: the attachment record
        // belonged to the previous (now destroyed) instance. The same
        // retained instance keeps its valid record (picker path).
        if (this.mpv != mpv) { attachedSurface = null; voOn = false; }
        this.mpv = mpv;
        if (!listening && manager != null) {
            manager.registerDisplayListener(this, main); listening = true;
        }
        refresh();
    }
    boolean isOnTelevision() { return presentation != null && presentation.isShowing(); }

    void setDiagListener(DiagListener l) { diagListener = l; }

    void phoneSurfaceReady(Surface surface) {
        phoneSurface = surface;
        // surfaceChanged normally delivers the size first, but if it has
        // not run yet, read the laid-out view size so the first attach
        // still reports android-surface-size.
        if (phoneWidth <= 0 || phoneHeight <= 0) { phoneWidth = phone.getWidth(); phoneHeight = phone.getHeight(); }
        if (!isOnTelevision()) attachTo(surface, phoneWidth, phoneHeight);
        reportDiag();
    }
    void phoneSurfaceGone() {
        Surface gone = phoneSurface; phoneSurface = null;
        // Tear the VO down exactly when mpv was attached to the surface
        // that just died, so mpv is never left on a destroyed surface.
        if (attachedSurface == gone) teardownVo();
        reportDiag();
    }
    void phoneSurfaceChanged(int width, int height) {
        phoneWidth = width; phoneHeight = height;
        if (mpv != null && attachedSurface == phoneSurface && voOn && width > 0 && height > 0) {
            mpv.setPropertyString("android-surface-size", width + "x" + height);
        } else if (mpv != null && phoneSurface != null && attachedSurface == null && !isOnTelevision()) {
            attachTo(phoneSurface, width, height);
        }
        reportDiag();
    }

    /**
     * Upstream teardown: disable the video output first, then detach.
     * Idempotent; safe to call when nothing is attached.
     */
    private void teardownVo() {
        if (mpv == null) { attachedSurface = null; voOn = false; return; }
        if (voOn) { mpv.setPropertyString("vo", "null"); voOn = false; }
        mpv.setPropertyString("force-window", "no");
        if (attachedSurface != null) { mpv.detachSurface(); attachedSurface = null; }
    }

    /**
     * Upstream attach: attach the surface, re-enable the window, re-enable
     * the VO with the surface size, then force a frame (mpv sends no frame
     * while paused / after a surface change — mpv-android #991). Only called
     * from a surface's surfaceCreated / surfaceChanged with a valid surface,
     * or from attachPhoneSoon on the next looper frame. Never re-attaches in
     * the same call stack as a teardown: setProperty(vo=null) does not wait
     * for VO deinit (upstream FIXME in BaseMPVView), so a teardown here
     * defers the attach to the next looper frame instead.
     */
    private void attachTo(Surface surface, int width, int height) {
        if (mpv == null || surface == null || !surface.isValid()) return;
        if (attachedSurface == surface && voOn) return;
        if (attachedSurface != null) {
            teardownVo();
            final Surface target = surface;
            final int w = width, h = height;
            main.post(() -> {
                if (mpv == null || activity.isFinishing()) return;
                // Stale if something else was attached since; never re-post.
                if (attachedSurface != null) return;
                if (target == tvSurface && isOnTelevision()) attachTo(target, w, h);
                else if (target == phoneSurface && !isOnTelevision()) attachTo(target, w, h);
            });
            return;
        }
        mpv.attachSurface(surface);
        attachedSurface = surface;
        mpv.setOptionString("force-window", "yes");
        if (width > 0 && height > 0) mpv.setPropertyString("android-surface-size", width + "x" + height);
        mpv.setPropertyString("vo", VO_IN_USE);
        voOn = true;
        mpv.setPropertyString("video", "no");
        mpv.setPropertyString("video", "auto");
        reportDiag();
    }

    /** Attach to the phone surface on the next looper frame, if still phone-only. */
    private void attachPhoneSoon() {
        main.post(() -> {
            if (mpv == null || activity.isFinishing() || isOnTelevision()) return;
            if (phoneSurface != null && attachedSurface == null) attachTo(phoneSurface, phoneWidth, phoneHeight);
        });
    }

    private void refresh() {
        if (mpv == null || manager == null || activity.isFinishing()) return;
        Display selected = null;
        for (Display display : manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (display.isValid()) {
                if (selected == null) selected = display;
                if (presentation != null && display.getDisplayId() == presentation.getDisplay().getDisplayId()) { selected = display; break; }
            }
        }
        selectedDisplayId = selected != null ? selected.getDisplayId() : -1;
        if (presentation != null && selected != null && presentation.getDisplay().getDisplayId() == selected.getDisplayId()) {
            // A failed TV attach is not retried by any other path: if the
            // TV surface exists but mpv is not attached to it, try once now.
            if (tvSurface != null && attachedSurface != tvSurface) attachTo(tvSurface, tvWidth, tvHeight);
            reportDiag(); return;
        }
        dismissPresentation();
        if (selected == null) { attachPhoneSoon(); listener.onOutputChanged(false); reportDiag(); return; }
        final VideoPresentation next = new VideoPresentation(activity, selected);
        try {
            next.show();
            presentation = next;
            // Tear the VO down from the phone surface BEFORE hiding the
            // phone view: hiding destroys that surface, and mpv must never
            // be left attached to it. The TV surface is attached only when
            // its surfaceCreated fires (a later looper frame), never here.
            teardownVo();
            phone.setVisibility(View.INVISIBLE);
            next.setOnDismissListener(dialog -> {
                if (presentation == next) {
                    presentation = null;
                    Surface gone = tvSurface; tvSurface = null;
                    if (attachedSurface == gone) teardownVo();
                    phone.setVisibility(View.VISIBLE);
                    attachPhoneSoon();
                    listener.onOutputChanged(false);
                    reportDiag();
                }
            });
            listener.onOutputChanged(true);
            reportDiag();
            // If the TV surface never appears, do not leave both screens
            // black: give the phone its video back. The guard makes this a
            // no-op if the surface arrived in time or the Presentation went
            // away first.
            main.postDelayed(() -> {
                if (activity.isFinishing()) return;
                if (presentation == next && tvSurface == null) {
                    dismissPresentation();
                    attachPhoneSoon();
                    listener.onOutputChanged(false);
                    reportDiag();
                }
            }, TV_SURFACE_TIMEOUT_MS);
        } catch (WindowManager.InvalidDisplayException | WindowManager.BadTokenException | SecurityException error) {
            try { next.dismiss(); } catch (RuntimeException ignored) {}
            if (presentation == next) presentation = null;
            tvSurface = null;
            selectedDisplayId = -1;
            phone.setVisibility(View.VISIBLE);
            attachPhoneSoon();
            listener.onOutputChanged(false);
            reportDiag();
        }
    }
    private void dismissPresentation() {
        VideoPresentation old = presentation; presentation = null;
        if (old != null) {
            old.setOnDismissListener(null);
            Surface gone = tvSurface; tvSurface = null;
            if (attachedSurface == gone) teardownVo();
            old.dismiss();
        }
        phone.setVisibility(View.VISIBLE);
    }
    void stop() {
        if (listening && manager != null) manager.unregisterDisplayListener(this);
        listening = false;
        dismissPresentation();
        selectedDisplayId = -1;
        mpv = null;
        listener.onOutputChanged(false);
        reportDiag();
    }
    @Override public void onDisplayAdded(int id) { refresh(); }
    @Override public void onDisplayChanged(int id) { refresh(); }
    @Override public void onDisplayRemoved(int id) { refresh(); }

    /** One-line-per-field snapshot for the temporary diagnostic overlay. */
    String diagText() {
        StringBuilder b = new StringBuilder("DIAG (temporary)\n");
        b.append("TV display: ").append(selectedDisplayId >= 0 ? "yes id=" + selectedDisplayId : "no").append('\n');
        b.append("TV surface: ").append(tvSurface != null ? "yes " + tvWidth + "x" + tvHeight : "no").append('\n');
        b.append("Attached: ").append(attachedSurface == null ? "none" : attachedSurface == tvSurface ? "tv" : attachedSurface == phoneSurface ? "phone" : "?").append('\n');
        b.append("vo: ").append(safeProp("vo")).append("  current-vo: ").append(safeProp("current-vo")).append('\n');
        b.append("video: ").append(safeProp("video"));
        return b.toString();
    }
    private String safeProp(String name) {
        if (mpv == null) return "-";
        try { String v = mpv.getPropertyString(name); return v != null ? v : "?"; }
        catch (RuntimeException e) { return "?"; }
    }
    private void reportDiag() {
        if (diagListener != null) diagListener.onDiagChanged(diagText());
    }

    private final class VideoPresentation extends Presentation {
        SurfaceView view;
        VideoPresentation(Context context, Display display) { super(context, display); }
        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            Window window = getWindow();
            if (window != null) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                window.setBackgroundDrawableResource(android.R.color.black);
            }
            view = new SurfaceView(getContext());
            // The SurfaceView's surface sits BEHIND its window by default and
            // is only visible through a punched hole; put it on top so the
            // Presentation window cannot cover the video (research §3).
            // Must be set before the view attaches to the window manager.
            view.setZOrderOnTop(true);
            view.setBackgroundColor(Color.BLACK);
            view.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override public void surfaceCreated(SurfaceHolder holder) {
                    if (presentation == VideoPresentation.this) {
                        tvSurface = holder.getSurface();
                        Rect frame = holder.getSurfaceFrame();
                        tvWidth = frame.width(); tvHeight = frame.height();
                        attachTo(tvSurface, tvWidth, tvHeight);
                    }
                    reportDiag();
                }
                @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                    if (presentation == VideoPresentation.this) {
                        tvSurface = holder.getSurface();
                        tvWidth = width; tvHeight = height;
                        // Upstream: surfaceChanged only reports the size.
                        // Never re-attach here — it destroys/recreates the
                        // EGL surface on every change.
                        if (mpv != null && attachedSurface == tvSurface && voOn && width > 0 && height > 0) {
                            mpv.setPropertyString("android-surface-size", width + "x" + height);
                        } else if (mpv != null && tvSurface != null && tvSurface.isValid() && width > 0 && height > 0 && attachedSurface == null) {
                            // surfaceCreated ran before the surface was valid
                            // (or before mpv existed): attach now, once.
                            attachTo(tvSurface, width, height);
                        }
                    }
                    reportDiag();
                }
                @Override public void surfaceDestroyed(SurfaceHolder holder) {
                    if (tvSurface == holder.getSurface()) {
                        Surface gone = tvSurface; tvSurface = null;
                        if (attachedSurface == gone) teardownVo();
                    }
                    reportDiag();
                }
            });
            setContentView(view);
        }
    }
}

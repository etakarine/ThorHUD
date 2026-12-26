package com.thorhud.app;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Foreground service hosting the ThorHUD overlay on either the AYN Thor's
 * Top screen (default display) or Bottom screen (secondary display),
 * with 6 anchor positions plus optional Free-Drag placement.
 */
public class HudOverlayService extends Service {
    public static final String ACTION_START = "com.thorhud.app.START";
    public static final String ACTION_STOP = "com.thorhud.app.STOP";
    public static final String ACTION_TOGGLE_HIDDEN = "com.thorhud.app.TOGGLE_HIDDEN";
    public static final String ACTION_STATE_CHANGED = "com.thorhud.app.STATE_CHANGED";

    private static final String CHANNEL_ID = "thorhud_overlay";
    private static final int NOTIF_ID = 1001;

    public static volatile boolean isRunning = false;
    public static volatile TelemetryEngine.Snapshot lastSnapshot = null;

    private DisplayManager displayManager;
    private WindowManager overlayWm;
    private HudPillView pillView;
    private WindowManager.LayoutParams layoutParams;
    private int attachedDisplayId = -1;

    private TelemetryEngine telemetry;
    private boolean userHidden = false;
    private boolean homeHidden = false;

    // Free-drag tracking
    private float dragStartRawX, dragStartRawY;
    private int dragStartLpX, dragStartLpY;

    private final BroadcastReceiver configReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyConfigLive();
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            boolean off = Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
            if (telemetry != null) telemetry.setPaused(off);
            if (!off && isRunning) UpdateCheck.checkIfDue(HudOverlayService.this);
        }
    };

    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) { attachOrUpdateOverlay(); }
        @Override public void onDisplayRemoved(int displayId) {
            if (displayId == attachedDisplayId) attachOrUpdateOverlay();
        }
        @Override public void onDisplayChanged(int displayId) {
            if (displayId == attachedDisplayId && pillView != null && overlayWm != null && layoutParams != null) {
                try { overlayWm.updateViewLayout(pillView, layoutParams); } catch (Throwable ignored) {}
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        createNotificationChannel();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(configReceiver, new IntentFilter(HudPrefs.ACTION_CONFIG_CHANGED), Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(configReceiver, new IntentFilter(HudPrefs.ACTION_CONFIG_CHANGED));
        }
        IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screen.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, screen);
        if (displayManager != null) {
            displayManager.registerDisplayListener(displayListener, null);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action)) {
            HudPrefs.setEnabled(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_TOGGLE_HIDDEN.equals(action)) {
            userHidden = !userHidden;
            updateVisibility();
            updateNotification();
            return START_STICKY;
        }

        if (!Settings.canDrawOverlays(this)) {
            HudPrefs.setEnabled(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }

        startForegroundCompat();
        isRunning = true;
        HudPrefs.setEnabled(this, true);
        userHidden = false;

        if (telemetry == null) {
            telemetry = new TelemetryEngine(this, this::onTelemetry);
        }
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        telemetry.setPaused(pm != null && !pm.isInteractive());
        telemetry.start(HudPrefs.getRefreshMs(this));

        attachOrUpdateOverlay();
        broadcastState();
        HudTileService.requestUpdate(this);
        UpdateCheck.checkIfDue(this);
        return START_STICKY;
    }

    private void onTelemetry(TelemetryEngine.Snapshot snap) {
        lastSnapshot = snap;
        if (pillView != null) {
            pillView.updateSnapshot(snap);
        }
        boolean shouldHideForHome = HudPrefs.isAutoHideHome(this)
                && telemetry != null
                && telemetry.isHomePackage(snap.fgPkg);
        if (shouldHideForHome != homeHidden) {
            homeHidden = shouldHideForHome;
            updateVisibility();
        }
        sendBroadcast(new Intent(ACTION_STATE_CHANGED).setPackage(getPackageName()));
    }

    private void applyConfigLive() {
        if (!isRunning) return;
        if (telemetry != null) {
            telemetry.updateInterval(HudPrefs.getRefreshMs(this));
            if (!HudPrefs.isAutoHideHome(this) && homeHidden) {
                homeHidden = false;
            }
        }
        attachOrUpdateOverlay();
        updateVisibility();
    }

    private Display resolveTargetDisplay() {
        if (displayManager == null) return null;
        Display[] displays = displayManager.getDisplays();
        if (displays == null || displays.length == 0) return null;
        if (HudPrefs.getScreen(this) == HudPrefs.SCREEN_BOTTOM) {
            for (Display d : displays) {
                if (d.getDisplayId() != Display.DEFAULT_DISPLAY) return d;
            }
        }
        for (Display d : displays) {
            if (d.getDisplayId() == Display.DEFAULT_DISPLAY) return d;
        }
        return displays[0];
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachOrUpdateOverlay() {
        if (!Settings.canDrawOverlays(this)) return;
        Display target = resolveTargetDisplay();
        if (target == null) return;

        int targetId = target.getDisplayId();
        boolean needRecreate = (pillView == null || overlayWm == null || attachedDisplayId != targetId);

        if (needRecreate) {
            detachOverlay();
            try {
                Context dispCtx = createDisplayContext(target);
                overlayWm = (WindowManager) dispCtx.getSystemService(WINDOW_SERVICE);
                pillView = new HudPillView(dispCtx);
                attachedDisplayId = targetId;
                layoutParams = buildLayoutParams(dispCtx);
                applyThemeAndValues();
                attachDragListenerIfNeeded();
                overlayWm.addView(pillView, layoutParams);
            } catch (Throwable t) {
                try {
                    overlayWm = (WindowManager) getSystemService(WINDOW_SERVICE);
                    pillView = new HudPillView(this);
                    attachedDisplayId = Display.DEFAULT_DISPLAY;
                    layoutParams = buildLayoutParams(this);
                    applyThemeAndValues();
                    attachDragListenerIfNeeded();
                    overlayWm.addView(pillView, layoutParams);
                } catch (Throwable ignored) {
                    pillView = null;
                }
            }
        } else {
            layoutParams = buildLayoutParams(pillView.getContext());
            applyThemeAndValues();
            attachDragListenerIfNeeded();
            try {
                overlayWm.updateViewLayout(pillView, layoutParams);
            } catch (Throwable ignored) {}
        }
        updateVisibility();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachDragListenerIfNeeded() {
        if (pillView == null) return;
        if (!HudPrefs.isFreeDrag(this)) {
            pillView.setOnTouchListener(null);
            return;
        }
        pillView.setOnTouchListener((v, ev) -> {
            if (overlayWm == null || layoutParams == null) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartRawX = ev.getRawX();
                    dragStartRawY = ev.getRawY();
                    dragStartLpX = layoutParams.x;
                    dragStartLpY = layoutParams.y;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    layoutParams.x = Math.max(0, Math.round(dragStartLpX + (ev.getRawX() - dragStartRawX)));
                    layoutParams.y = Math.max(0, Math.round(dragStartLpY + (ev.getRawY() - dragStartRawY)));
                    try { overlayWm.updateViewLayout(pillView, layoutParams); } catch (Throwable ignored) {}
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    HudPrefs.setFreePosition(this, layoutParams.x, layoutParams.y);
                    return true;
                default:
                    return false;
            }
        });
    }

    private void applyThemeAndValues() {
        if (pillView == null) return;
        pillView.applyConfig(
                HudPrefs.getTheme(this),
                HudPrefs.getSizePercent(this),
                HudPrefs.getOpacityPercent(this),
                HudPrefs.getLayoutMode(this),
                HudPrefs.isTempF(this),
                HudPrefs.isColorCues(this),
                HudPrefs.getActiveItems(this));
        pillView.setAlpha(1f); // opacity is on the window here, see windowAlpha()
        TelemetryEngine.Snapshot snap = lastSnapshot;
        if (snap != null) {
            pillView.updateSnapshot(snap);
        }
    }

    /**
     * Android 12+ drops taps that pass through another app's window above a set opacity (80% by
     * default), even a click-through one, and it only looks at the window's own alpha.
     */
    private float windowAlpha(boolean clickThrough) {
        float alpha = HudPrefs.getOpacityPercent(this) / 100f;
        if (!clickThrough || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return alpha;
        InputManager im = (InputManager) getSystemService(INPUT_SERVICE);
        float max = im != null ? im.getMaximumObscuringOpacityForTouch() : 0.8f;
        return Math.min(alpha, Math.max(0f, max - 0.01f)); // stay just under the limit
    }

    private WindowManager.LayoutParams buildLayoutParams(Context ctx) {
        boolean free = HudPrefs.isFreeDrag(this);
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (!free) {
            // Completely click-through when anchored so it never eats touches in games
            flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        lp.alpha = windowAlpha(!free);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;

        if (free) {
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = HudPrefs.getFreeX(this);
            lp.y = HudPrefs.getFreeY(this);
            return lp;
        }

        int marginPx = Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, HudPrefs.getMarginDp(this), ctx.getResources().getDisplayMetrics()));
        int pos = HudPrefs.getPos(this);
        switch (pos) {
            case HudPrefs.POS_TOP_CENTER:    lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;    lp.x = 0;        lp.y = marginPx; break;
            case HudPrefs.POS_TOP_RIGHT:     lp.gravity = Gravity.TOP | Gravity.END;                  lp.x = marginPx; lp.y = marginPx; break;
            case HudPrefs.POS_BOTTOM_LEFT:   lp.gravity = Gravity.BOTTOM | Gravity.START;             lp.x = marginPx; lp.y = marginPx; break;
            case HudPrefs.POS_BOTTOM_CENTER: lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; lp.x = 0;        lp.y = marginPx; break;
            case HudPrefs.POS_BOTTOM_RIGHT:  lp.gravity = Gravity.BOTTOM | Gravity.END;               lp.x = marginPx; lp.y = marginPx; break;
            case HudPrefs.POS_TOP_LEFT:
            default:                         lp.gravity = Gravity.TOP | Gravity.START;                lp.x = marginPx; lp.y = marginPx; break;
        }
        return lp;
    }

    private void updateVisibility() {
        if (pillView != null) {
            pillView.setVisibility((userHidden || homeHidden) ? View.GONE : View.VISIBLE);
        }
    }

    private void detachOverlay() {
        if (pillView != null && overlayWm != null) {
            try { overlayWm.removeView(pillView); } catch (Throwable ignored) {}
        }
        pillView = null;
        overlayWm = null;
        attachedDisplayId = -1;
    }

    private void startForegroundCompat() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, buildNotification());
    }

    private Notification buildNotification() {
        Intent openApp = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent piOpen = PendingIntent.getActivity(this, 0, openApp, PendingIntent.FLAG_IMMUTABLE);

        Intent toggleHide = new Intent(this, HudOverlayService.class).setAction(ACTION_TOGGLE_HIDDEN);
        PendingIntent piHide = PendingIntent.getService(this, 1, toggleHide, PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, HudOverlayService.class).setAction(ACTION_STOP);
        PendingIntent piStop = PendingIntent.getService(this, 2, stop, PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_qs_tile)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(getString(R.string.notif_text))
                .setContentIntent(piOpen)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, getString(userHidden ? R.string.notif_show : R.string.notif_hide), piHide)
                .addAction(0, getString(R.string.notif_stop), piStop)
                .build();
    }

    private void createNotificationChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setSound(null, null);
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
    }

    private void broadcastState() {
        sendBroadcast(new Intent(ACTION_STATE_CHANGED).setPackage(getPackageName()));
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        detachOverlay();
        if (telemetry != null) {
            telemetry.stop();
            telemetry = null;
        }
        try { unregisterReceiver(configReceiver); } catch (Throwable ignored) {}
        try { unregisterReceiver(screenReceiver); } catch (Throwable ignored) {}
        if (displayManager != null) {
            try { displayManager.unregisterDisplayListener(displayListener); } catch (Throwable ignored) {}
        }
        broadcastState();
        HudTileService.requestUpdate(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, HudOverlayService.class).setAction(ACTION_START);
        ctx.startForegroundService(i);
    }

    public static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, HudOverlayService.class));
        HudPrefs.setEnabled(ctx, false);
        HudTileService.requestUpdate(ctx);
    }
}

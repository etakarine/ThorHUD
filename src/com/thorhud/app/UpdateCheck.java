package com.thorhud.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks GitHub for the latest release and tells the user when it is newer than this app.
 * This is the only code that uses the network. It never downloads or installs anything:
 * the user is sent to the release page.
 */
final class UpdateCheck {
    static final String RELEASE_PAGE = "https://github.com/etakarine/ThorHUD/releases/latest";
    private static final String API = "https://api.github.com/repos/etakarine/ThorHUD/releases/latest";

    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private static final long RETRY_MS = 60L * 60 * 1000;
    private static final int MAX_BYTES = 256 * 1024;

    private static final String K_AUTO = "update_auto";
    private static final String K_NEXT_AT = "update_next_at";
    private static final String K_LATEST = "update_latest";
    private static final String K_NOTIFIED = "update_notified";

    private static final String CHANNEL_ID = "thorhud_updates";
    private static final int NOTIF_ID = 1002;

    private static final Pattern TAG = Pattern.compile("\"tag_name\"\\s*:\\s*\"v?(\\d+(?:\\.\\d+)*)\"");
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    interface Callback { void onDone(boolean ok); }

    private UpdateCheck() {}

    static boolean isAuto(Context ctx) {
        return HudPrefs.sp(ctx).getBoolean(K_AUTO, true);
    }

    static void setAuto(Context ctx, boolean on) {
        HudPrefs.sp(ctx).edit().putBoolean(K_AUTO, on).apply();
    }

    /** Checks at most once a day, or again after an hour if GitHub could not be reached. */
    static void checkIfDue(Context ctx) {
        if (!isAuto(ctx)) return;
        long wait = HudPrefs.sp(ctx).getLong(K_NEXT_AT, 0L) - System.currentTimeMillis();
        if (wait > 0 && wait <= DAY_MS) return; // a longer wait means the clock was changed
        check(ctx, null);
    }

    /** Runs in the background. The callback is called on that background thread. */
    static void check(Context context, Callback cb) {
        final Context ctx = context.getApplicationContext();
        if (!BUSY.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            String latest = null;
            try {
                latest = parseTag(fetch());
            } catch (Exception ignored) { // offline or GitHub unavailable: try again later
            }
            try {
                SharedPreferences.Editor e = HudPrefs.sp(ctx).edit();
                e.putLong(K_NEXT_AT, System.currentTimeMillis() + (latest != null ? DAY_MS : RETRY_MS));
                if (latest != null) e.putString(K_LATEST, latest);
                e.apply();
                if (availableVersion(ctx) != null) notifyOnce(ctx);
                ctx.sendBroadcast(new Intent(HudOverlayService.ACTION_STATE_CHANGED).setPackage(ctx.getPackageName()));
            } finally {
                BUSY.set(false);
            }
            if (cb != null) cb.onDone(latest != null);
        }, "thorhud-update");
        t.setDaemon(true);
        t.start();
    }

    /** The newer version found by the last check, or null when this app is up to date. */
    static String availableVersion(Context ctx) {
        String latest = HudPrefs.sp(ctx).getString(K_LATEST, "");
        return isNewer(latest, installedVersion(ctx)) ? latest : null;
    }

    static String installedVersion(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    static Intent releasePageIntent() {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASE_PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** One silent notification per new version, so it never nags. */
    private static void notifyOnce(Context ctx) {
        String version = availableVersion(ctx);
        SharedPreferences sp = HudPrefs.sp(ctx);
        if (version == null || version.equals(sp.getString(K_NOTIFIED, ""))) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) return;

        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, ctx.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT);
        ch.setSound(null, null);
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);

        PendingIntent open = PendingIntent.getActivity(ctx, 3, releasePageIntent(), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(NOTIF_ID, new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_qs_tile)
                .setContentTitle(ctx.getString(R.string.update_title, version))
                .setContentText(ctx.getString(R.string.update_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
        sp.edit().putString(K_NOTIFIED, version).apply();
    }

    static String fetch() throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
        try {
            c.setConnectTimeout(10_000);
            c.setReadTimeout(10_000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "ThorHUD"); // GitHub requires one
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_BYTES) throw new IOException("reply too large");
                }
                return out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    /** "v1.2.0" in the release JSON -> "1.2.0", or null if there is no plain version tag. */
    static String parseTag(String json) {
        Matcher m = TAG.matcher(json);
        return m.find() ? m.group(1) : null;
    }

    /** Compares number by number, so 1.10.0 is newer than 1.9.0. */
    static boolean isNewer(String candidate, String installed) {
        try {
            String[] a = candidate.split("\\.");
            String[] b = installed.split("\\.");
            for (int i = 0; i < Math.max(a.length, b.length); i++) {
                int x = i < a.length ? Integer.parseInt(a[i]) : 0;
                int y = i < b.length ? Integer.parseInt(b[i]) : 0;
                if (x != y) return x > y;
            }
        } catch (NumberFormatException ignored) { // unknown version: don't alert
        }
        return false;
    }
}

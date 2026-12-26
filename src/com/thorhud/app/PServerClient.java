package com.thorhud.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.IBinder;
import android.os.Parcel;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Lightweight, serialized, timeout-bounded wrapper around AYN's built-in PServerBinder
 * vendor service (no Shizuku, no Magisk, no Wireless Debugging pairing).
 */
public final class PServerClient {
    private static final String SERVICE_NAME = "PServerBinder";
    private static final long CALL_TIMEOUT_MS = 2000L;

    private static final ReentrantLock LOCK = new ReentrantLock();
    private static final Map<String, String> WRITTEN_SCRIPTS = new HashMap<>();
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "thorhud-pserver");
        t.setDaemon(true);
        return t;
    });

    private static volatile IBinder cachedBinder;
    private static volatile boolean probed;

    private PServerClient() {}

    @SuppressLint("PrivateApi")
    private static IBinder getBinder() {
        IBinder b = cachedBinder;
        if (b != null && b.isBinderAlive()) return b;
        synchronized (PServerClient.class) {
            b = cachedBinder;
            if (b != null && b.isBinderAlive()) return b;
            try {
                Class<?> sm = Class.forName("android.os.ServiceManager");
                Method m = sm.getDeclaredMethod("getService", String.class);
                Object raw = m.invoke(null, SERVICE_NAME);
                if (raw instanceof IBinder) {
                    cachedBinder = (IBinder) raw;
                } else {
                    cachedBinder = null;
                }
            } catch (Throwable ignored) {
                cachedBinder = null;
            }
            probed = true;
            return cachedBinder;
        }
    }

    public static boolean isAvailable() {
        return getBinder() != null;
    }

    /** Executes a short inline command (<256 bytes) with timeout. Returns stdout or null on failure. */
    public static String exec(final String cmd) {
        final IBinder binder = getBinder();
        if (binder == null) return null;

        LOCK.lock();
        try {
            Future<String> fut = EXEC.submit(() -> transact(binder, cmd));
            return fut.get(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
            return null;
        } finally {
            LOCK.unlock();
        }
    }

    /**
     * Writes script contents to world-readable/executable app storage (only when changed)
     * and invokes it via `sh '<path>'`, sidestepping PServer's ~256-byte inline limit.
     */
    @SuppressLint("SetWorldReadable")
    public static String execScript(Context ctx, String scriptName, String contents) {
        if (getBinder() == null) return null;
        File dir = new File(ctx.getFilesDir(), "root-scripts");
        File scriptFile = new File(dir, scriptName);
        String path = scriptFile.getAbsolutePath();

        LOCK.lock();
        try {
            String prev = WRITTEN_SCRIPTS.get(path);
            if (!contents.equals(prev) || !scriptFile.exists()) {
                if (!dir.exists() && !dir.mkdirs()) return null;
                try (FileOutputStream fos = new FileOutputStream(scriptFile)) {
                    fos.write(contents.getBytes(StandardCharsets.UTF_8));
                }
                // PServer runs as root under a different uid, so the script must be readable & executable.
                scriptFile.setReadable(true, false);
                scriptFile.setExecutable(true, false);
                dir.setExecutable(true, false);
                WRITTEN_SCRIPTS.put(path, contents);
            }
            final String cmd = "sh '" + path.replace("'", "'\\''") + "'";
            final IBinder binder = getBinder();
            if (binder == null) return null;
            Future<String> fut = EXEC.submit(() -> transact(binder, cmd));
            return fut.get(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
            return null;
        } finally {
            LOCK.unlock();
        }
    }

    private static String transact(IBinder binder, String cmd) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeStringArray(new String[]{cmd, "1"});
            boolean ok = binder.transact(0, data, reply, 0);
            if (!ok) return null;
            byte[] bytes = reply.createByteArray();
            if (bytes == null) return null;
            String out = new String(bytes, StandardCharsets.UTF_8).trim();
            return "null".equals(out) ? null : out;
        } catch (Throwable ignored) {
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }
}

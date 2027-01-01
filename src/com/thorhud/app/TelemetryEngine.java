package com.thorhud.app;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Single-call-per-tick telemetry engine tuned for the AYN Thor (QCS8550 / Adreno 740).
 *
 * Uses AYN's built-in PServerBinder (zero Shizuku, zero Magisk) to pull all hardware metrics
 * in one shell script call per tick, outputting one line. Frame-time totals follow the sensor
 * values as "~" separated parts, see {@link FrameStats}:
 *   TH|cpuTemp|gpuTemp|gpuLoad|gpuMhz|cpuKhz|statTot|statIdle|curUa|voltUv|fgPkg~S|...~L|...
 *
 * Battery %, charging state, battery temp, and RAM come directly from Android APIs (0 root calls).
 */
public final class TelemetryEngine {

    public static final int HISTORY_SIZE = 24;

    public static final class Snapshot {
        public final int fps;          // -1 if unavailable
        public final int low1Fps;      // -1 if unavailable
        public final float frameMs;    // NaN if unavailable
        public final float[] fpsHistory; // oldest -> newest (0 = empty)
        public final int historyCount;
        public final float cpuTempC;   // NaN if unavailable
        public final float gpuTempC;   // NaN if unavailable
        public final float batTempC;   // NaN if unavailable
        public final int cpuLoadPct;   // -1 if unavailable
        public final int gpuLoadPct;   // -1 if unavailable
        public final int cpuMhz;       // -1 if unavailable
        public final int gpuMhz;       // -1 if unavailable
        public final float powerW;     // NaN if unavailable
        public final float ramUsedGb;  // NaN if unavailable
        public final float ramTotalGb; // NaN if unavailable
        public final int batteryPct;   // 0..100, -1 if unknown
        public final boolean charging;
        public final String fgPkg;
        public final boolean pServerOk;
        public final String zoneLabel;

        public Snapshot(
                int fps, int low1Fps, float frameMs, float[] fpsHistory, int historyCount,
                float cpuTempC, float gpuTempC, float batTempC,
                int cpuLoadPct, int gpuLoadPct, int cpuMhz, int gpuMhz,
                float powerW, float ramUsedGb, float ramTotalGb,
                int batteryPct, boolean charging, String fgPkg,
                boolean pServerOk, String zoneLabel) {
            this.fps = fps;
            this.low1Fps = low1Fps;
            this.frameMs = frameMs;
            this.fpsHistory = fpsHistory;
            this.historyCount = historyCount;
            this.cpuTempC = cpuTempC;
            this.gpuTempC = gpuTempC;
            this.batTempC = batTempC;
            this.cpuLoadPct = cpuLoadPct;
            this.gpuLoadPct = gpuLoadPct;
            this.cpuMhz = cpuMhz;
            this.gpuMhz = gpuMhz;
            this.powerW = powerW;
            this.ramUsedGb = ramUsedGb;
            this.ramTotalGb = ramTotalGb;
            this.batteryPct = batteryPct;
            this.charging = charging;
            this.fgPkg = fgPkg;
            this.pServerOk = pServerOk;
            this.zoneLabel = zoneLabel;
        }
    }

    public interface Listener {
        void onSnapshot(Snapshot s);
    }

    private static final String SCRIPT_NAME = "thorhud_sample_v4.sh";
    private static final String DISCOVER_SCRIPT = "thorhud_zones_v2.sh";
    // Bridges one tick without frames; longer than that is a real stall and shows "--"
    private static final long HOLD_FPS_MS = 1500L;

    // Start the totals over before the reply gets longer than PServer is known to return (~1000)
    private static final int MAX_LINE = 800;

    private final Context ctx;
    private final Listener listener;
    private final ActivityManager am;
    private final ActivityManager.MemoryInfo memInfo = new ActivityManager.MemoryInfo();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<String> homePackages = new HashSet<>();

    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> task;
    private volatile boolean running;
    private volatile boolean paused;
    private volatile boolean timeStatsEnabled;
    private volatile int intervalMs = 1000;

    // Battery (0 root calls)
    private volatile int batteryPct = -1;
    private volatile boolean charging;
    private volatile boolean pluggedIn;
    private volatile float batTempC = Float.NaN;
    private volatile boolean batteryRegistered;

    /** The one sensor AYN's own TEMP tile shows on the Thor (looked up by name, not zone number). */
    private static final String AYN_CPU_ZONE = "cpu-0-1";

    // Discovered sysfs paths
    private volatile String cpuZonesCache;
    private volatile String gpuZonesCache;
    private volatile String zoneLabel = "auto";

    // Delta/history state
    private int lastGoodFps = -1;
    private float lastGoodFrameMs = Float.NaN;
    private long lastGoodFpsAt = 0L;
    private String lastFgPkg = "";
    private long prevCpuTotal = -1L;
    private long prevCpuIdle = -1L;
    private final FrameStats frameStats = new FrameStats();

    // Choreographer fallback
    private int choreoFrames;
    private long choreoWindowStart;
    private volatile int choreoFps = -1;
    private final Choreographer.FrameCallback choreoCb = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) return;
            long now = frameTimeNanos / 1_000_000L;
            if (choreoWindowStart == 0L) choreoWindowStart = now;
            choreoFrames++;
            long dt = now - choreoWindowStart;
            if (dt >= 500L) {
                choreoFps = Math.round(choreoFrames * 1000f / dt);
                choreoFrames = 0;
                choreoWindowStart = now;
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            readBatteryIntent(intent);
        }
    };

    public TelemetryEngine(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
        this.am = (ActivityManager) this.ctx.getSystemService(Context.ACTIVITY_SERVICE);
        refreshHomePackages();
    }

    public boolean isHomePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (homePackages.contains(pkg)) return true;
        String low = pkg.toLowerCase(Locale.ROOT);
        return low.contains("launcher") && !low.contains("retroarch");
    }

    private void refreshHomePackages() {
        homePackages.clear();
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = pm.queryIntentActivities(home, 0);
            for (ResolveInfo ri : list) {
                if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                    homePackages.add(ri.activityInfo.packageName);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void readBatteryIntent(Intent intent) {
        if (intent == null) return;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level >= 0 && scale > 0) {
            batteryPct = Math.max(0, Math.min(100, Math.round(level * 100f / scale)));
        }
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        pluggedIn = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        int rawBatTemp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
        if (rawBatTemp > 0) {
            batTempC = rawBatTemp / 10f;
        }
    }

    private void readRam(float[] out) {
        out[0] = Float.NaN;
        out[1] = Float.NaN;
        if (am == null) return;
        try {
            am.getMemoryInfo(memInfo);
            if (memInfo.totalMem > 0) {
                float totalGb = memInfo.totalMem / (1024f * 1024f * 1024f);
                float usedGb = (memInfo.totalMem - memInfo.availMem) / (1024f * 1024f * 1024f);
                out[0] = Math.max(0f, usedGb);
                out[1] = totalGb;
            }
        } catch (Throwable ignored) {}
    }

    public synchronized void start(int refreshMs) {
        this.intervalMs = refreshMs <= 600 ? 500 : 1000;
        if (running) {
            reschedule();
            return;
        }
        running = true;

        try {
            Intent sticky = ctx.registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            readBatteryIntent(sticky);
            batteryRegistered = true;
        } catch (Throwable ignored) {}

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "thorhud-poll");
            t.setDaemon(true);
            return t;
        });
        if (!paused) {
            task = scheduler.scheduleAtFixedRate(this::pollOnce, 50L, intervalMs, TimeUnit.MILLISECONDS);
        }
    }

    /** Stops all polling while the screen is off. Can be called before {@link #start}. */
    public synchronized void setPaused(boolean pause) {
        if (paused == pause) return;
        paused = pause;
        if (!running || scheduler == null) return;
        if (!pause) {
            reschedule();
            return;
        }
        if (task != null) {
            task.cancel(false);
            task = null;
        }
        // On the poll thread, so it can't overlap a running tick or the first tick after resuming
        scheduler.execute(() -> {
            if (timeStatsEnabled) {
                PServerClient.exec("dumpsys SurfaceFlinger --timestats -disable -clear >/dev/null 2>&1");
                timeStatsEnabled = false;
            }
            prevCpuTotal = -1L;
            prevCpuIdle = -1L;
        });
        main.post(() -> {
            try { Choreographer.getInstance().removeFrameCallback(choreoCb); } catch (Throwable ignored) {}
            choreoWindowStart = 0L;
            choreoFrames = 0;
        });
    }

    public synchronized void updateInterval(int refreshMs) {
        int next = refreshMs <= 600 ? 500 : 1000;
        if (next != intervalMs) {
            intervalMs = next;
            if (running) reschedule();
        }
    }

    private void reschedule() {
        if (task != null) task.cancel(false);
        if (!paused && scheduler != null && !scheduler.isShutdown()) {
            task = scheduler.scheduleAtFixedRate(this::pollOnce, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
        }
    }

    public synchronized void stop() {
        running = false;
        if (task != null) {
            task.cancel(false);
            task = null;
        }
        if (scheduler != null) {
            final ScheduledExecutorService old = scheduler;
            scheduler = null;
            Thread cleanup = new Thread(() -> {
                if (timeStatsEnabled) {
                    PServerClient.exec("dumpsys SurfaceFlinger --timestats -disable -clear >/dev/null 2>&1");
                    timeStatsEnabled = false;
                }
                old.shutdownNow();
            }, "thorhud-stop");
            cleanup.setDaemon(true);
            cleanup.start();
        }
        main.post(() -> {
            try { Choreographer.getInstance().removeFrameCallback(choreoCb); } catch (Throwable ignored) {}
        });
        if (batteryRegistered) {
            try { ctx.unregisterReceiver(batteryReceiver); } catch (Throwable ignored) {}
            batteryRegistered = false;
        }
    }

    private void pollOnce() {
        if (!running || paused) return;
        if (PServerClient.isAvailable()) {
            pollPServer();
        } else {
            pollFallback();
        }
    }

    private void pollPServer() {
        if (!timeStatsEnabled) {
            PServerClient.exec("dumpsys SurfaceFlinger --timestats -enable -clear >/dev/null 2>&1");
            frameStats.resetBaseline();
            timeStatsEnabled = true;
        }
        if (cpuZonesCache == null) {
            discoverZones();
        }

        String cpuZones = cpuZonesCache != null ? cpuZonesCache : "";
        String gpuZones = gpuZonesCache != null ? gpuZonesCache : "";
        String out = PServerClient.execScript(ctx, SCRIPT_NAME, buildSampleScript(cpuZones, gpuZones));

        int fps = -1;
        float frameMs = Float.NaN;
        float cpuTempC = Float.NaN;
        float gpuTempC = Float.NaN;
        int gpuLoadPct = -1;
        int gpuMhz = -1;
        int cpuMhz = -1;
        int cpuLoadPct = -1;
        float powerW = Float.NaN;
        String fgPkg = lastFgPkg;

        if (out != null) {
            String line = null;
            for (String l : out.split("\n")) {
                String t = l.trim();
                if (t.startsWith("TH|")) {
                    line = t;
                    break;
                }
            }
            if (line != null) {
                String[] p = line.split("~", 2)[0].split("\\|", -1);
                // TH|cpuTemp|gpuTemp|gpuLoad|gpuMhz|cpuKhz|statTot|statIdle|curUa|voltUv|fgPkg
                if (p.length >= 11) {
                    cpuTempC = normalizeTempC(parseFloatSafe(p[1]));
                    gpuTempC = normalizeTempC(parseFloatSafe(p[2]));
                    gpuLoadPct = parseLeadingInt(p[3]);
                    if (gpuLoadPct < 0 || gpuLoadPct > 100) gpuLoadPct = -1;
                    int gm = parseLeadingInt(p[4]);
                    if (gm > 0) gpuMhz = gm;
                    int ck = parseLeadingInt(p[5]);
                    if (ck > 0) cpuMhz = Math.round(ck / 1000f);
                    long tot = parseLongSafe(p[6]);
                    long idle = parseLongSafe(p[7]);
                    if (tot > 0 && idle >= 0) {
                        if (prevCpuTotal >= 0 && tot > prevCpuTotal) {
                            long dt = tot - prevCpuTotal;
                            long di = idle - prevCpuIdle;
                            if (di < 0) di = 0;
                            if (di > dt) di = dt;
                            cpuLoadPct = Math.round((dt - di) * 100f / dt);
                        }
                        prevCpuTotal = tot;
                        prevCpuIdle = idle;
                    }
                    long curUa = parseLongSafe(p[8]);
                    long voltUv = parseLongSafe(p[9]);
                    // Plugged in, this is the current going into the battery, not what the Thor uses
                    if (!pluggedIn && curUa != Long.MIN_VALUE && voltUv > 0) {
                        float w = (Math.abs((double) curUa) * (double) voltUv) / 1e12d > 0.01
                                ? (float) ((Math.abs((double) curUa) * (double) voltUv) / 1e12d)
                                : Float.NaN;
                        if (!Float.isNaN(w) && w < 60f) powerW = w;
                    }
                    String fg = p[10].trim();
                    boolean switchedApp = !fg.isEmpty() && !lastFgPkg.isEmpty() && !fg.equals(lastFgPkg);
                    if (!fg.isEmpty()) {
                        fgPkg = fg;
                        lastFgPkg = fg;
                    }
                    if (switchedApp) {
                        // Skip this tick: an app coming back would count its time away as a freeze
                        PServerClient.exec("dumpsys SurfaceFlinger --timestats -clear >/dev/null 2>&1");
                        frameStats.resetBaseline();
                    } else {
                        float f = frameStats.ingest(line, fgPkg, SystemClock.elapsedRealtime());
                        if (f > 0f) {
                            fps = Math.max(1, Math.round(f));
                            frameMs = 1000f / f;
                            lastGoodFps = fps;
                            lastGoodFrameMs = frameMs;
                            lastGoodFpsAt = SystemClock.elapsedRealtime();
                        }
                        if (line.length() > MAX_LINE) {
                            PServerClient.exec("dumpsys SurfaceFlinger --timestats -clear >/dev/null 2>&1");
                            frameStats.resetBaseline();
                        }
                    }
                }
            }
        }

        if (fps <= 0 && lastGoodFps > 0 && (SystemClock.elapsedRealtime() - lastGoodFpsAt) < HOLD_FPS_MS) {
            fps = lastGoodFps;
            frameMs = lastGoodFrameMs;
        }

        float[] ram = new float[2];
        readRam(ram);
        float[] hist = frameStats.history(HISTORY_SIZE);
        int low1 = frameStats.low1Fps(SystemClock.elapsedRealtime());

        final Snapshot snap = new Snapshot(
                fps, low1, frameMs, hist, hist.length,
                cpuTempC, gpuTempC, batTempC,
                cpuLoadPct, gpuLoadPct, cpuMhz, gpuMhz,
                powerW, ram[0], ram[1],
                batteryPct, charging, fgPkg,
                true, zoneLabel);
        main.post(() -> {
            if (running) listener.onSnapshot(snap);
        });
    }

    private void discoverZones() {
        String script =
                "ayn=; cpu=; gpu=; ts=\n" +
                "for z in /sys/class/thermal/thermal_zone*; do\n" +
                "  [ -r \"$z/type\" ] && [ -r \"$z/temp\" ] || continue\n" +
                "  read -r t < \"$z/type\" 2>/dev/null\n" +
                "  case \"$t\" in\n" +
                "    " + AYN_CPU_ZONE + ") ayn=\"$z/temp\" ;;\n" +
                "    cpu*|cpuss*) cpu=\"$cpu $z/temp\" ;;\n" +
                "    gpu*|gpuss*) gpu=\"$gpu $z/temp\" ;;\n" +
                "    tsens_tz_sensor*) ts=\"$ts $z/temp\" ;;\n" +
                "  esac\n" +
                "done\n" +
                // Same sensor as AYN; the peak of the other CPU zones is only for devices without it
                "[ -n \"$ayn\" ] && cpu=\"$ayn\"\n" +
                "[ -z \"$cpu\" ] && cpu=\"$ts\"\n" +
                "echo \"Z|$cpu|$gpu\"\n";
        String res = PServerClient.execScript(ctx, DISCOVER_SCRIPT, script);
        int nc = 0, ng = 0;
        if (res != null) {
            for (String l : res.split("\n")) {
                String t = l.trim();
                if (t.startsWith("Z|")) {
                    String[] p = t.split("\\|", -1);
                    if (p.length >= 3) {
                        cpuZonesCache = p[1].trim();
                        gpuZonesCache = p[2].trim();
                        nc = cpuZonesCache.isEmpty() ? 0 : cpuZonesCache.split("\\s+").length;
                        ng = gpuZonesCache.isEmpty() ? 0 : gpuZonesCache.split("\\s+").length;
                    }
                    break;
                }
            }
        }
        if (cpuZonesCache == null) cpuZonesCache = "";
        if (gpuZonesCache == null) gpuZonesCache = "";
        zoneLabel = nc + " CPU / " + ng + " GPU";
    }

    private static String buildSampleScript(String cpuZones, String gpuZones) {
        return
            "cmax=0\n" +
            "for f in " + cpuZones + "; do\n" +
            "  read -r v < \"$f\" 2>/dev/null || continue\n" +
            "  case \"$v\" in ''|*[!0-9-]*) continue ;; esac\n" +
            "  [ \"$v\" -gt 15000 ] && [ \"$v\" -lt 120000 ] && [ \"$v\" -gt \"$cmax\" ] && cmax=$v\n" +
            "  [ \"$v\" -gt 15 ] && [ \"$v\" -lt 120 ] && [ \"$((v*1000))\" -gt \"$cmax\" ] && cmax=$((v*1000))\n" +
            "done\n" +
            "gmax=0\n" +
            "for f in " + gpuZones + "; do\n" +
            "  read -r v < \"$f\" 2>/dev/null || continue\n" +
            "  case \"$v\" in ''|*[!0-9-]*) continue ;; esac\n" +
            "  [ \"$v\" -gt 15000 ] && [ \"$v\" -lt 120000 ] && [ \"$v\" -gt \"$gmax\" ] && gmax=$v\n" +
            "  [ \"$v\" -gt 15 ] && [ \"$v\" -lt 120 ] && [ \"$((v*1000))\" -gt \"$gmax\" ] && gmax=$((v*1000))\n" +
            "done\n" +
            "gload=; read -r gload < /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage 2>/dev/null\n" +
            "gmhz=; read -r gmhz < /sys/class/kgsl/kgsl-3d0/clock_mhz 2>/dev/null\n" +
            "ckhz=0\n" +
            "for f in /sys/devices/system/cpu/cpufreq/policy*/scaling_cur_freq; do\n" +
            "  read -r v < \"$f\" 2>/dev/null || continue\n" +
            "  case \"$v\" in ''|*[!0-9]*) continue ;; esac\n" +
            "  [ \"$v\" -gt \"$ckhz\" ] && ckhz=$v\n" +
            "done\n" +
            "read -r _ u n s id io ir si st _ < /proc/stat 2>/dev/null\n" +
            "tot=$((u+n+s+id+io+ir+si+st))\n" +
            "idle=$((id+io))\n" +
            "cur=; read -r cur < /sys/class/power_supply/battery/current_now 2>/dev/null\n" +
            "volt=; read -r volt < /sys/class/power_supply/battery/voltage_now 2>/dev/null\n" +
            "fg=$(dumpsys activity activities 2>/dev/null | awk '\n" +
            "  /topResumedActivity=|mResumedActivity:|ResumedActivity:/ {\n" +
            "    if (match($0, /[A-Za-z0-9._]+\\/[A-Za-z0-9._$]+/)) {\n" +
            "      x=substr($0, RSTART, RLENGTH); split(x, a, \"/\"); print a[1]; exit\n" +
            "    }\n" +
            "  }')\n" +
            // Totals are not cleared here: FrameStats compares them with the previous tick.
            // Everything goes on ONE line: PServer did not return multi-line output.
            "frames=$(dumpsys SurfaceFlinger --timestats -dump -maxlayers 16 2>/dev/null | awk '\n" +
            "  function hist(  i,a,o){ o=\"\"; for(i=1;i<=NF;i++){ split($i,a,\"=\"); if(a[2]+0>0) o=o (o==\"\"?\"\":\",\") (a[1]+0) \":\" a[2] } return o }\n" +
            "  $1==\"statsStart\" { printf \"~S|%s|.\", $3 }\n" +
            "  $1==\"displayRefreshRate\" { rr=$3; if(rr+0>mr+0) mr=rr }\n" +
            "  $1==\"layerName\" { layer=1; name=$0; sub(/^ *layerName = /,\"\",name); gsub(/[|~]/,\"_\",name) }\n" +
            "  !layer && /^presentToPresent histogram/ { gh=1; next }\n" +
            "  gh { gh=0; g=hist() }\n" +
            "  layer && /^present2present histogram/ { ph=1; next }\n" +
            "  ph { ph=0; h=hist(); if(h!=\"\") printf \"~L|%s|%s|%s|.\", rr, name, h }\n" +
            "  END { if(!layer) printf \"~G|%s|%s|.\", mr, g }\n" +
            "')\n" +
            "echo \"TH|$cmax|$gmax|$gload|$gmhz|$ckhz|$tot|$idle|$cur|$volt|$fg$frames\"\n";
    }

    private void pollFallback() {
        main.post(() -> {
            if (running && choreoWindowStart == 0L) {
                try { Choreographer.getInstance().postFrameCallback(choreoCb); } catch (Throwable ignored) {}
            }
        });
        float tempC = readFallbackCpuTemp();
        if (choreoFps > 0) frameStats.addPlain(choreoFps, SystemClock.elapsedRealtime());
        float[] hist = frameStats.history(HISTORY_SIZE);
        float[] ram = new float[2];
        readRam(ram);
        float fm = choreoFps > 0 ? 1000f / choreoFps : Float.NaN;
        final Snapshot snap = new Snapshot(
                choreoFps, frameStats.low1Fps(SystemClock.elapsedRealtime()), fm, hist, hist.length,
                tempC, Float.NaN, batTempC,
                -1, -1, -1, -1,
                Float.NaN, ram[0], ram[1],
                batteryPct, charging, "", false, "fallback");
        main.post(() -> {
            if (running) listener.onSnapshot(snap);
        });
    }

    private float readFallbackCpuTemp() {
        float best = Float.NaN;
        try {
            File root = new File("/sys/class/thermal");
            File[] zones = root.listFiles((d, name) -> name.startsWith("thermal_zone"));
            if (zones == null) return Float.NaN;
            for (File z : zones) {
                String type = readFirstLine(new File(z, "type"));
                if (type == null) continue;
                String low = type.toLowerCase(Locale.ROOT);
                if (!low.contains("cpu") && !low.contains("tsens")) continue;
                String raw = readFirstLine(new File(z, "temp"));
                if (raw == null) continue;
                float c = normalizeTempC(parseFloatSafe(raw));
                if (Float.isNaN(c)) continue;
                if (low.equals(AYN_CPU_ZONE)) return c;
                if (Float.isNaN(best) || c > best) best = c;
            }
        } catch (Throwable ignored) {}
        return best;
    }

    private static float normalizeTempC(float raw) {
        if (Float.isNaN(raw) || raw <= 0f) return Float.NaN;
        float c = raw > 200f ? raw / 1000f : raw;
        return (c >= 15f && c <= 120f) ? c : Float.NaN;
    }

    private static float parseFloatSafe(String s) {
        try {
            return Float.parseFloat(s.trim());
        } catch (Throwable ignored) {
            return Float.NaN;
        }
    }

    private static long parseLongSafe(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable ignored) {
            return Long.MIN_VALUE;
        }
    }

    private static int parseLeadingInt(String s) {
        if (s == null) return -1;
        String t = s.trim();
        StringBuilder num = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isDigit(c)) num.append(c);
            else if (num.length() > 0) break;
        }
        if (num.length() == 0) return -1;
        try { return Integer.parseInt(num.toString()); } catch (Throwable ignored) { return -1; }
    }

    private static String readFirstLine(File f) {
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            return br.readLine();
        } catch (Throwable ignored) {
            return null;
        }
    }
}

package com.thorhud.app;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Turns SurfaceFlinger timestats totals into FPS, 1% low and graph history.
 *
 * The totals keep growing between ticks and each tick is the difference from the previous one.
 * Clearing them every tick instead could lose a freeze that spans two ticks.
 *
 * Input parts, separated by "~" (anything else is ignored):
 *   S|statsStart|.
 *   L|refreshRate|layerName|ms:count,ms:count,...|.
 *   G|refreshRate|ms:count,...|.      (whole display, used only when no layer is reported)
 * The closing "." marks a complete part, so one that was cut short is skipped.
 *
 * No Android imports, so it can be tested on a desktop JVM. Not thread-safe: poll thread only.
 */
final class FrameStats {
    /** 1% low covers this much recent play. */
    static final long WINDOW_MS = 60_000L;
    /** Fewer frames than this is too little for a 1% low. */
    static final int MIN_LOW_FRAMES = 30;

    private static final Pattern SYSTEM_LAYERS = Pattern.compile(
            "^none$|com\\.thorhud\\.app|com\\.android\\.systemui|StatusBar|NavigationBar|ScreenDecor"
                    + "|Wallpaper|launcher3|InputMethod|Splash");

    private static final class Tick {
        final long at;
        final String source;
        final float fps;
        final Map<Float, Integer> frames; // frame time in ms -> count

        Tick(long at, String source, float fps, Map<Float, Integer> frames) {
            this.at = at;
            this.source = source;
            this.fps = fps;
            this.frames = frames;
        }
    }

    private final Map<String, Map<Integer, Integer>> baseline = new HashMap<>();
    private final ArrayDeque<Tick> ticks = new ArrayDeque<>();
    private String statsStart = "";
    private String source = "";

    /** Call after the system totals were cleared. */
    void resetBaseline() {
        baseline.clear();
        statsStart = "";
    }

    /** Returns the FPS since the previous call, or NaN if no new frame was shown. */
    float ingest(String out, String fgPkg, long nowMs) {
        Map<String, Map<Float, Integer>> layers = new HashMap<>();
        Map<Float, Integer> global = null;
        boolean anyLayer = false;

        for (String raw : out.split("~")) {
            String line = raw.trim();
            if (!line.endsWith("|.")) continue;
            String[] p = line.split("\\|", -1);
            if (line.startsWith("S|") && p.length == 3) {
                // A new start time means someone cleared the totals, so they count from zero again
                if (!p[1].equals(statsStart)) baseline.clear();
                statsStart = p[1];
            } else if (line.startsWith("L|") && p.length == 5) {
                anyLayer = true;
                Map<Float, Integer> d = delta("L|" + p[1] + "|" + p[2], p[3], number(p[1]));
                // "pkg/Activity#123" -> drop the id, which changes when a surface is recreated
                String name = p[2].replaceAll("#\\d+$", "");
                Map<Float, Integer> sum = layers.get(name);
                if (sum == null) layers.put(name, d);
                else for (Map.Entry<Float, Integer> e : d.entrySet()) add(sum, e.getKey(), e.getValue());
            } else if (line.startsWith("G|") && p.length == 4) {
                global = delta("G", p[2], number(p[1]));
            }
        }

        String best = null;
        boolean bestIsFg = false;
        int bestCount = 0;
        for (Map.Entry<String, Map<Float, Integer>> e : layers.entrySet()) {
            int n = count(e.getValue());
            if (n == 0) continue;
            boolean isFg = fgPkg != null && !fgPkg.isEmpty() && e.getKey().contains(fgPkg);
            if (!isFg && SYSTEM_LAYERS.matcher(e.getKey()).find()) continue;
            if (best == null || (isFg && !bestIsFg) || (isFg == bestIsFg && n > bestCount)) {
                best = e.getKey();
                bestIsFg = isFg;
                bestCount = n;
            }
        }

        Map<Float, Integer> frames = best != null ? layers.get(best) : null;
        if (!anyLayer && global != null && count(global) > 0) {
            best = "display";
            frames = global;
        }
        expire(nowMs);
        if (frames == null) return Float.NaN;

        double ms = 0;
        for (Map.Entry<Float, Integer> e : frames.entrySet()) ms += e.getKey() * (double) e.getValue();
        if (ms <= 0) return Float.NaN;
        float fps = (float) (count(frames) * 1000.0 / ms);
        source = best;
        ticks.addLast(new Tick(nowMs, best, fps, frames));
        return fps;
    }

    /** Adds a plain FPS reading that has no per-frame data (fallback mode). */
    void addPlain(int fps, long nowMs) {
        expire(nowMs);
        source = "fallback";
        ticks.addLast(new Tick(nowMs, source, fps, new HashMap<>()));
    }

    /** Average FPS over the slowest 1% of the current game's frames, or -1 if there are too few. */
    int low1Fps(long nowMs) {
        expire(nowMs);
        TreeMap<Float, Integer> all = new TreeMap<>();
        for (Tick t : ticks) {
            if (!t.source.equals(source)) continue;
            for (Map.Entry<Float, Integer> e : t.frames.entrySet()) add(all, e.getKey(), e.getValue());
        }
        int total = count(all);
        if (total < MIN_LOW_FRAMES) return -1;
        int want = (total + 99) / 100;
        int left = want;
        double ms = 0;
        for (Map.Entry<Float, Integer> e : all.descendingMap().entrySet()) {
            int take = Math.min(left, e.getValue());
            ms += take * (double) e.getKey();
            left -= take;
            if (left == 0) break;
        }
        return (int) Math.round(want * 1000.0 / ms);
    }

    /** Latest FPS readings of the current game, oldest first. */
    float[] history(int max) {
        List<Float> v = new ArrayList<>();
        for (Tick t : ticks) if (t.source.equals(source)) v.add(t.fps);
        int from = Math.max(0, v.size() - max);
        float[] r = new float[v.size() - from];
        for (int i = 0; i < r.length; i++) r[i] = v.get(from + i);
        return r;
    }

    private void expire(long nowMs) {
        while (!ticks.isEmpty() && nowMs - ticks.peekFirst().at > WINDOW_MS) ticks.removeFirst();
    }

    private Map<Float, Integer> delta(String key, String hist, float refreshRate) {
        Map<Integer, Integer> now = new HashMap<>();
        for (String part : hist.split(",")) {
            int c = part.indexOf(':');
            if (c <= 0) continue;
            try {
                now.put(Integer.parseInt(part.substring(0, c)), Integer.parseInt(part.substring(c + 1)));
            } catch (NumberFormatException ignored) {}
        }
        Map<Integer, Integer> before = baseline.put(key, now);
        if (before != null) {
            for (Map.Entry<Integer, Integer> e : before.entrySet()) {
                Integer n = now.get(e.getKey());
                if (n == null || n < e.getValue()) { // went down: totals were cleared
                    before = null;
                    break;
                }
            }
        }
        Map<Float, Integer> out = new HashMap<>();
        for (Map.Entry<Integer, Integer> e : now.entrySet()) {
            Integer old = before != null ? before.get(e.getKey()) : null;
            int n = e.getValue() - (old != null ? old : 0);
            if (n > 0) add(out, snap(e.getKey(), refreshRate), n);
        }
        return out;
    }

    /** Buckets are whole ms, but frames land on refreshes: 16 and 17 ms at 60 Hz are both 16.67. */
    private static float snap(int ms, float refreshRate) {
        if (!(refreshRate > 0f)) return Math.max(1, ms);
        float refresh = 1000f / refreshRate;
        return Math.max(1, Math.round(ms / refresh)) * refresh;
    }

    private static void add(Map<Float, Integer> m, Float key, int n) {
        Integer old = m.get(key);
        m.put(key, (old != null ? old : 0) + n);
    }

    private static int count(Map<Float, Integer> m) {
        int n = 0;
        for (int v : m.values()) n += v;
        return n;
    }

    private static float number(String s) {
        try {
            return Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return 0f;
        }
    }
}

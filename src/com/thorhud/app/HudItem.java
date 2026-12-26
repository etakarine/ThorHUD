package com.thorhud.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Every metric that can appear on ThorHUD, in default order.
 */
public enum HudItem {
    FPS("fps", "FPS"),
    GRAPH("graph", "FPS Graph"),
    LOW1("low1", "1% Low"),
    FRAMETIME("frametime", "Frame Time"),
    CPU_TEMP("cpu_temp", "CPU Temp"),
    GPU_TEMP("gpu_temp", "GPU Temp"),
    BAT_TEMP("bat_temp", "Battery Temp"),
    CPU_LOAD("cpu_load", "CPU Load"),
    GPU_LOAD("gpu_load", "GPU Load"),
    CPU_CLOCK("cpu_clock", "CPU Clock"),
    GPU_CLOCK("gpu_clock", "GPU Clock"),
    POWER("power", "Power (W)"),
    RAM("ram", "RAM Usage"),
    BATTERY("battery", "Battery %");

    public final String id;
    public final String label;

    HudItem(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public static HudItem fromId(String id) {
        if (id == null) return null;
        for (HudItem item : values()) {
            if (item.id.equals(id)) return item;
        }
        return null;
    }

    public static List<HudItem> presetItems(String presetId) {
        if ("normal".equals(presetId)) {
            return Arrays.asList(FPS, GRAPH, LOW1, CPU_TEMP, GPU_TEMP, POWER, BATTERY);
        }
        if ("full".equals(presetId)) {
            return Arrays.asList(values());
        }
        // "minimal" (clean default matching v1.0)
        return Arrays.asList(FPS, CPU_TEMP, BATTERY);
    }

    public static String encodeList(List<HudItem> items) {
        StringBuilder sb = new StringBuilder();
        for (HudItem i : items) {
            if (sb.length() > 0) sb.append(',');
            sb.append(i.id);
        }
        return sb.toString();
    }

    public static List<HudItem> decodeOrder(String raw) {
        Set<HudItem> seen = new LinkedHashSet<>();
        if (raw != null && !raw.isEmpty()) {
            for (String s : raw.split(",")) {
                HudItem item = fromId(s.trim());
                if (item != null) seen.add(item);
            }
        }
        for (HudItem item : values()) {
            seen.add(item);
        }
        return new ArrayList<>(seen);
    }

    public static Set<HudItem> decodeEnabled(String raw) {
        Set<HudItem> set = new LinkedHashSet<>();
        if (raw != null && !raw.isEmpty()) {
            for (String s : raw.split(",")) {
                HudItem item = fromId(s.trim());
                if (item != null) set.add(item);
            }
        }
        return set;
    }
}

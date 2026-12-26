package com.thorhud.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * SharedPreferences wrapper for ThorHUD v1.1 settings.
 */
public final class HudPrefs {
    public static final String PREFS_NAME = "thorhud_prefs";
    public static final String ACTION_CONFIG_CHANGED = "com.thorhud.app.CONFIG_CHANGED";

    public static final int POS_TOP_LEFT = 0;
    public static final int POS_TOP_CENTER = 1;
    public static final int POS_TOP_RIGHT = 2;
    public static final int POS_BOTTOM_LEFT = 3;
    public static final int POS_BOTTOM_CENTER = 4;
    public static final int POS_BOTTOM_RIGHT = 5;

    public static final int LAYOUT_PILL = 0;
    public static final int LAYOUT_TWO_LINE = 1;

    public static final int SCREEN_TOP = 0;
    public static final int SCREEN_BOTTOM = 1;

    public static final int SIZE_MIN = 60;
    public static final int SIZE_MAX = 160;
    public static final int SIZE_SMALL = 80;
    public static final int SIZE_MEDIUM = 100;
    public static final int SIZE_LARGE = 125;

    public static final String PRESET_MINIMAL = "minimal";
    public static final String PRESET_NORMAL = "normal";
    public static final String PRESET_FULL = "full";
    public static final String PRESET_CUSTOM = "custom";

    private static final String K_ENABLED = "enabled";
    private static final String K_THEME = "theme";
    private static final String K_POS = "pos";
    private static final String K_LAYOUT = "layout_mode";
    private static final String K_SCREEN = "screen";
    private static final String K_SIZE = "size_pct";
    private static final String K_OPACITY = "opacity_pct";
    private static final String K_MARGIN = "margin_dp";
    private static final String K_TEMP_F = "temp_unit_f";
    private static final String K_COLOR_CUES = "color_cues";
    private static final String K_REFRESH_MS = "refresh_ms";
    private static final String K_AUTO_HIDE_HOME = "auto_hide_home";
    private static final String K_START_ON_BOOT = "start_on_boot";
    private static final String K_PRESET = "preset";
    private static final String K_ITEMS_ENABLED = "items_enabled";
    private static final String K_ITEMS_ORDER = "items_order";
    private static final String K_FREE_DRAG = "free_drag";
    private static final String K_FREE_X = "free_x";
    private static final String K_FREE_Y = "free_y";
    private static final String K_LEGACY_CORNER = "corner";

    private HudPrefs() {}

    public static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context ctx) {
        return sp(ctx).getBoolean(K_ENABLED, false);
    }

    public static void setEnabled(Context ctx, boolean v) {
        sp(ctx).edit().putBoolean(K_ENABLED, v).apply();
    }

    public static HudTheme getTheme(Context ctx) {
        return HudTheme.fromId(sp(ctx).getString(K_THEME, HudTheme.DARK_GLASS.id));
    }

    public static void setTheme(Context ctx, HudTheme t) {
        sp(ctx).edit().putString(K_THEME, t.id).apply();
        notifyChanged(ctx);
    }

    public static int getPos(Context ctx) {
        SharedPreferences p = sp(ctx);
        if (!p.contains(K_POS) && p.contains(K_LEGACY_CORNER)) {
            int old = p.getInt(K_LEGACY_CORNER, 0);
            int mapped = old == 1 ? POS_TOP_RIGHT : old == 2 ? POS_BOTTOM_LEFT : old == 3 ? POS_BOTTOM_RIGHT : POS_TOP_LEFT;
            p.edit().putInt(K_POS, mapped).apply();
            return mapped;
        }
        int v = p.getInt(K_POS, POS_TOP_LEFT);
        return (v < 0 || v > 5) ? POS_TOP_LEFT : v;
    }

    public static void setPos(Context ctx, int pos) {
        sp(ctx).edit().putInt(K_POS, pos).apply();
        notifyChanged(ctx);
    }

    public static int getLayoutMode(Context ctx) {
        return sp(ctx).getInt(K_LAYOUT, LAYOUT_PILL) == LAYOUT_TWO_LINE ? LAYOUT_TWO_LINE : LAYOUT_PILL;
    }

    public static void setLayoutMode(Context ctx, int mode) {
        sp(ctx).edit().putInt(K_LAYOUT, mode).apply();
        notifyChanged(ctx);
    }

    public static boolean isFreeDrag(Context ctx) {
        return sp(ctx).getBoolean(K_FREE_DRAG, false);
    }

    public static void setFreeDrag(Context ctx, boolean on) {
        sp(ctx).edit().putBoolean(K_FREE_DRAG, on).apply();
        notifyChanged(ctx);
    }

    public static int getFreeX(Context ctx) {
        return sp(ctx).getInt(K_FREE_X, 24);
    }

    public static int getFreeY(Context ctx) {
        return sp(ctx).getInt(K_FREE_Y, 24);
    }

    public static void setFreePosition(Context ctx, int x, int y) {
        sp(ctx).edit().putInt(K_FREE_X, x).putInt(K_FREE_Y, y).apply();
    }

    public static int getScreen(Context ctx) {
        return sp(ctx).getInt(K_SCREEN, SCREEN_TOP) == SCREEN_BOTTOM ? SCREEN_BOTTOM : SCREEN_TOP;
    }

    public static void setScreen(Context ctx, int screen) {
        sp(ctx).edit().putInt(K_SCREEN, screen).apply();
        notifyChanged(ctx);
    }

    public static int getSizePercent(Context ctx) {
        int v = sp(ctx).getInt(K_SIZE, SIZE_MEDIUM);
        return Math.max(SIZE_MIN, Math.min(SIZE_MAX, v));
    }

    public static void setSizePercent(Context ctx, int pct) {
        sp(ctx).edit().putInt(K_SIZE, Math.max(SIZE_MIN, Math.min(SIZE_MAX, pct))).apply();
        notifyChanged(ctx);
    }

    public static int getOpacityPercent(Context ctx) {
        int v = sp(ctx).getInt(K_OPACITY, 90);
        return Math.max(20, Math.min(100, v));
    }

    public static void setOpacityPercent(Context ctx, int pct) {
        sp(ctx).edit().putInt(K_OPACITY, Math.max(20, Math.min(100, pct))).apply();
        notifyChanged(ctx);
    }

    public static int getMarginDp(Context ctx) {
        int v = sp(ctx).getInt(K_MARGIN, 10);
        return Math.max(2, Math.min(36, v));
    }

    public static void setMarginDp(Context ctx, int dp) {
        sp(ctx).edit().putInt(K_MARGIN, Math.max(2, Math.min(36, dp))).apply();
        notifyChanged(ctx);
    }

    public static boolean isTempF(Context ctx) {
        return sp(ctx).getBoolean(K_TEMP_F, false);
    }

    public static void setTempF(Context ctx, boolean f) {
        sp(ctx).edit().putBoolean(K_TEMP_F, f).apply();
        notifyChanged(ctx);
    }

    public static boolean isColorCues(Context ctx) {
        return sp(ctx).getBoolean(K_COLOR_CUES, true);
    }

    public static void setColorCues(Context ctx, boolean on) {
        sp(ctx).edit().putBoolean(K_COLOR_CUES, on).apply();
        notifyChanged(ctx);
    }

    public static int getRefreshMs(Context ctx) {
        int r = sp(ctx).getInt(K_REFRESH_MS, 1000);
        return r <= 600 ? 500 : 1000;
    }

    public static void setRefreshMs(Context ctx, int ms) {
        sp(ctx).edit().putInt(K_REFRESH_MS, ms <= 600 ? 500 : 1000).apply();
        notifyChanged(ctx);
    }

    public static boolean isAutoHideHome(Context ctx) {
        return sp(ctx).getBoolean(K_AUTO_HIDE_HOME, false);
    }

    public static void setAutoHideHome(Context ctx, boolean on) {
        sp(ctx).edit().putBoolean(K_AUTO_HIDE_HOME, on).apply();
        notifyChanged(ctx);
    }

    public static boolean isStartOnBoot(Context ctx) {
        return sp(ctx).getBoolean(K_START_ON_BOOT, false);
    }

    public static void setStartOnBoot(Context ctx, boolean on) {
        sp(ctx).edit().putBoolean(K_START_ON_BOOT, on).apply();
    }

    // ---- Items, ordering & presets ----

    public static String getPreset(Context ctx) {
        return sp(ctx).getString(K_PRESET, PRESET_MINIMAL);
    }

    public static void applyPreset(Context ctx, String presetId) {
        List<HudItem> presetList = HudItem.presetItems(presetId);
        List<HudItem> fullOrder = new ArrayList<>(presetList);
        for (HudItem item : HudItem.values()) {
            if (!fullOrder.contains(item)) fullOrder.add(item);
        }
        sp(ctx).edit()
                .putString(K_PRESET, presetId)
                .putString(K_ITEMS_ENABLED, HudItem.encodeList(presetList))
                .putString(K_ITEMS_ORDER, HudItem.encodeList(fullOrder))
                .apply();
        notifyChanged(ctx);
    }

    public static List<HudItem> getItemOrder(Context ctx) {
        String raw = sp(ctx).getString(K_ITEMS_ORDER, null);
        if (raw == null || raw.isEmpty()) {
            return HudItem.decodeOrder(HudItem.encodeList(Arrays.asList(HudItem.values())));
        }
        return HudItem.decodeOrder(raw);
    }

    public static Set<HudItem> getEnabledItems(Context ctx) {
        String raw = sp(ctx).getString(K_ITEMS_ENABLED, null);
        if (raw == null) {
            return HudItem.decodeEnabled(HudItem.encodeList(HudItem.presetItems(PRESET_MINIMAL)));
        }
        return HudItem.decodeEnabled(raw);
    }

    /** Returns ONLY the enabled items, in the user's exact custom display order. */
    public static List<HudItem> getActiveItems(Context ctx) {
        Set<HudItem> enabled = getEnabledItems(ctx);
        List<HudItem> out = new ArrayList<>();
        for (HudItem item : getItemOrder(ctx)) {
            if (enabled.contains(item)) out.add(item);
        }
        return out;
    }

    public static void setItemEnabled(Context ctx, HudItem item, boolean on) {
        Set<HudItem> enabled = getEnabledItems(ctx);
        if (on) {
            enabled.add(item);
        } else {
            // Keep at least 1 item visible so the pill never goes completely blank
            if (enabled.size() <= 1 && enabled.contains(item)) return;
            enabled.remove(item);
        }
        sp(ctx).edit()
                .putString(K_PRESET, PRESET_CUSTOM)
                .putString(K_ITEMS_ENABLED, HudItem.encodeList(new ArrayList<>(enabled)))
                .apply();
        notifyChanged(ctx);
    }

    public static void setItemOrder(Context ctx, List<HudItem> order) {
        sp(ctx).edit()
                .putString(K_PRESET, PRESET_CUSTOM)
                .putString(K_ITEMS_ORDER, HudItem.encodeList(order))
                .apply();
        notifyChanged(ctx);
    }

    public static void notifyChanged(Context ctx) {
        ctx.getApplicationContext().sendBroadcast(
                new android.content.Intent(ACTION_CONFIG_CHANGED).setPackage(ctx.getPackageName()));
    }
}

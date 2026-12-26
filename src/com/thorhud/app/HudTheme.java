package com.thorhud.app;

import android.graphics.Typeface;

/**
 * The 7 overlay visual themes inspired by popular PC/handheld OSD tools.
 */
public enum HudTheme {
    DARK_GLASS(
            "dark_glass", "Dark Glass",
            0xCC13161E, 0x42FFFFFF, 1.0f, 999f,
            0xFFF2F5FA, 0xFF7B8599, 0xFF4AD7B0,
            0xFF5CE6A0, 0xFF67D7F5, 0xFFFFC15E, 0xFFFF6B6B,
            false, false, 0),
    OLED_BLACK(
            "oled_black", "OLED Black",
            0xFF000000, 0x3AFFFFFF, 1.0f, 999f,
            0xFFFFFFFF, 0xFF6F7685, 0xFF4AD7B0,
            0xFF4ADE80, 0xFF60A5FA, 0xFFFBBF24, 0xFFF87171,
            false, false, 0),
    MANGOHUD(
            "mangohud", "MangoHUD",
            0xE014161A, 0xFF4AD7B0, 1.0f, 5f,
            0xFFECEFF4, 0xFF81A1C1, 0xFF4AD7B0,
            0xFFA3BE8C, 0xFF88C0D0, 0xFFEBCB8B, 0xFFBF616A,
            false, false, 0xFF4AD7B0),
    RTSS(
            "rtss", "RTSS",
            0xD8090B0E, 0x66FF9E2C, 1.0f, 4f,
            0xFFFFE0B2, 0xFFFF9E2C, 0xFFFF9E2C,
            0xFF80FF72, 0xFF66D9EF, 0xFFFFB74D, 0xFFFF5252,
            true, false, 0),
    CRIMSON(
            "crimson", "Crimson",
            0xDC140B0D, 0xAA9E2A32, 1.2f, 999f,
            0xFFF6ECEE, 0xFFD98B92, 0xFFE04B56,
            0xFF7BE0A8, 0xFFF0C6CB, 0xFFFFB86B, 0xFFFF5C66,
            false, false, 0),
    MINIMAL(
            "minimal", "Text Only",
            0x00000000, 0x00000000, 0f, 0f,
            0xFFFFFFFF, 0xFFD0D6E0, 0xFF4AD7B0,
            0xFF69F0AE, 0xFF80D8FF, 0xFFFFD54F, 0xFFFF6E6E,
            false, true, 0),
    LIGHT_FROST(
            "light_frost", "Light Frost",
            0xE0EEF1F6, 0x33000000, 1.0f, 999f,
            0xFF151820, 0xFF5D6678, 0xFF0E9F7D,
            0xFF15803D, 0xFF0369A1, 0xFFB45309, 0xFFDC2626,
            false, false, 0);

    public final String id;
    public final String label;
    public final int bgColor;
    public final int borderColor;
    public final float borderWidthDp;
    /** Corner radius in dp; >= 900 means full pill shape (height / 2). */
    public final float cornerRadiusDp;
    public final int textColor;
    public final int separatorColor;
    public final int accentColor;
    public final int goodColor;
    public final int midColor;
    public final int warnColor;
    public final int badColor;
    public final boolean monospace;
    public final boolean outlineOnly;
    /** Non-zero draws a sleek thin left accent bar (MangoHUD style). */
    public final int leftStripeColor;

    HudTheme(
            String id, String label,
            int bgColor, int borderColor, float borderWidthDp, float cornerRadiusDp,
            int textColor, int separatorColor, int accentColor,
            int goodColor, int midColor, int warnColor, int badColor,
            boolean monospace, boolean outlineOnly, int leftStripeColor) {
        this.id = id;
        this.label = label;
        this.bgColor = bgColor;
        this.borderColor = borderColor;
        this.borderWidthDp = borderWidthDp;
        this.cornerRadiusDp = cornerRadiusDp;
        this.textColor = textColor;
        this.separatorColor = separatorColor;
        this.accentColor = accentColor;
        this.goodColor = goodColor;
        this.midColor = midColor;
        this.warnColor = warnColor;
        this.badColor = badColor;
        this.monospace = monospace;
        this.outlineOnly = outlineOnly;
        this.leftStripeColor = leftStripeColor;
    }

    public Typeface typeface() {
        return monospace
                ? Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                : Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
    }

    public static HudTheme fromId(String id) {
        if (id != null) {
            for (HudTheme t : values()) {
                if (t.id.equals(id)) return t;
            }
        }
        return DARK_GLASS;
    }
}

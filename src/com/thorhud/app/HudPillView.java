package com.thorhud.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Pixel-crisp Canvas-drawn overlay supporting all 14 metrics in exact user order,
 * a live FPS sparkline graph, 1-line Pill or compact 2-line Card layout, and 7 themes.
 * Reused identically for both the floating WindowManager overlay and MainActivity's preview.
 */
public class HudPillView extends View {

    private HudTheme theme = HudTheme.DARK_GLASS;
    private int sizePercent = 100;
    private int opacityPercent = 90;
    private int layoutMode = HudPrefs.LAYOUT_PILL;
    private boolean tempF = false;
    private boolean colorCues = true;
    private List<HudItem> activeItems = Arrays.asList(HudItem.FPS, HudItem.CPU_TEMP, HudItem.BATTERY);

    // Live telemetry
    private int fps = -1;
    private int low1Fps = -1;
    private float frameMs = Float.NaN;
    private float[] fpsHistory = new float[0];
    private int historyCount = 0;
    private float cpuTempC = Float.NaN;
    private float gpuTempC = Float.NaN;
    private float batTempC = Float.NaN;
    private int cpuLoadPct = -1;
    private int gpuLoadPct = -1;
    private int cpuMhz = -1;
    private int gpuMhz = -1;
    private float powerW = Float.NaN;
    private float ramUsedGb = Float.NaN;
    private float ramTotalGb = Float.NaN;
    private int batteryPct = -1;
    private boolean charging = false;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stripePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint graphLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint graphFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint graphBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillRect = new RectF();
    private final RectF graphRect = new RectF();
    private final Path boltPath = new Path();
    private final Path graphPath = new Path();
    private final Path fillPath = new Path();

    private float textSizePx;
    private float padH;
    private float padV;
    private float rowGap;
    private float sepGap;
    private float sepWidth;
    private float borderWidth;
    private float stripeWidth;
    private float boltSize;
    private float graphW;
    private float graphH;
    private float fontAscent;
    private float fontDescent;

    private static final class Token {
        final HudItem item;
        final String primary;
        final int primaryColor;
        final String secondary;
        final int secondaryColor;
        final boolean isGraph;
        final boolean addBolt;

        Token(HudItem item, String primary, int primaryColor, String secondary, int secondaryColor, boolean isGraph, boolean addBolt) {
            this.item = item;
            this.primary = primary;
            this.primaryColor = primaryColor;
            this.secondary = secondary;
            this.secondaryColor = secondaryColor;
            this.isGraph = isGraph;
            this.addBolt = addBolt;
        }
    }

    private final List<Token> row1 = new ArrayList<>();
    private final List<Token> row2 = new ArrayList<>();
    private String lastSig = "";

    public HudPillView(Context context) {
        super(context);
        borderPaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        boltPaint.setStyle(Paint.Style.FILL);
        graphLinePaint.setStyle(Paint.Style.STROKE);
        graphLinePaint.setStrokeJoin(Paint.Join.ROUND);
        graphLinePaint.setStrokeCap(Paint.Cap.ROUND);
        graphFillPaint.setStyle(Paint.Style.FILL);
        graphBgPaint.setStyle(Paint.Style.FILL);
        recomputeMetrics();
    }

    public void applyConfig(HudTheme theme, int sizePercent, int opacityPercent,
                            int layoutMode, boolean tempF, boolean colorCues,
                            List<HudItem> activeItems) {
        this.theme = theme;
        this.sizePercent = sizePercent;
        this.opacityPercent = opacityPercent;
        this.layoutMode = layoutMode;
        this.tempF = tempF;
        this.colorCues = colorCues;
        this.activeItems = (activeItems == null || activeItems.isEmpty())
                ? Arrays.asList(HudItem.FPS) : new ArrayList<>(activeItems);
        recomputeMetrics();
        rebuildRows();
        requestLayout();
        invalidate();
    }

    public void updateSnapshot(TelemetryEngine.Snapshot s) {
        if (s == null) return;
        this.fps = s.fps;
        this.low1Fps = s.low1Fps;
        this.frameMs = s.frameMs;
        this.fpsHistory = s.fpsHistory != null ? s.fpsHistory : new float[0];
        this.historyCount = s.historyCount;
        this.cpuTempC = s.cpuTempC;
        this.gpuTempC = s.gpuTempC;
        this.batTempC = s.batTempC;
        this.cpuLoadPct = s.cpuLoadPct;
        this.gpuLoadPct = s.gpuLoadPct;
        this.cpuMhz = s.cpuMhz;
        this.gpuMhz = s.gpuMhz;
        this.powerW = s.powerW;
        this.ramUsedGb = s.ramUsedGb;
        this.ramTotalGb = s.ramTotalGb;
        this.batteryPct = s.batteryPct;
        this.charging = s.charging;
        String oldSig = lastSig;
        rebuildRows();
        if (!oldSig.equals(lastSig)) {
            requestLayout();
        }
        invalidate();
    }

    public void applySampleValues() {
        float[] demoHist = new float[]{
                58, 59, 60, 60, 57, 55, 59, 60, 60, 60, 58, 60,
                59, 54, 58, 60, 60, 59, 60, 60, 58, 60, 60, 60
        };
        updateSnapshot(new TelemetryEngine.Snapshot(
                60, 54, 16.7f, demoHist, demoHist.length,
                54f, 51f, 29f, 36, 72, 2803, 520,
                5.4f, 6.2f, 12.0f, 78, false, "preview", true, "preview"));
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void recomputeMetrics() {
        float scale = sizePercent / 100f;
        textSizePx = dp(11.5f) * scale;
        padH = theme.outlineOnly ? dp(4f) * scale : dp(9.5f) * scale;
        padV = theme.outlineOnly ? dp(2f) * scale : dp(4.5f) * scale;
        rowGap = dp(3.5f) * scale;
        sepGap = dp(6f) * scale;
        sepWidth = Math.max(1f, dp(1f) * scale);
        borderWidth = theme.borderWidthDp > 0f ? Math.max(1f, dp(theme.borderWidthDp) * Math.min(scale, 1.2f)) : 0f;
        stripeWidth = theme.leftStripeColor != 0 ? dp(2.8f) * scale : 0f;
        boltSize = dp(9f) * scale;
        graphW = dp(36f) * scale;
        graphH = dp(11.5f) * scale;

        android.graphics.Typeface tf = theme.typeface();
        textPaint.setTypeface(tf);
        textPaint.setTextSize(textSizePx);
        strokePaint.setTypeface(tf);
        strokePaint.setTextSize(textSizePx);
        strokePaint.setStrokeWidth(Math.max(2f, dp(2.5f) * scale));
        strokePaint.setColor(0xE8000000);
        graphLinePaint.setStrokeWidth(Math.max(1.2f, dp(1.3f) * scale));

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        fontAscent = fm.ascent;
        fontDescent = fm.descent;

        setAlpha(opacityPercent / 100f);
    }

    private void rebuildRows() {
        row1.clear();
        row2.clear();

        int tempCount = 0;
        if (activeItems.contains(HudItem.CPU_TEMP)) tempCount++;
        if (activeItems.contains(HudItem.GPU_TEMP)) tempCount++;
        if (activeItems.contains(HudItem.BAT_TEMP)) tempCount++;
        boolean prefixTemps = tempCount > 1;

        List<Token> all = new ArrayList<>(activeItems.size());
        StringBuilder sig = new StringBuilder();
        for (HudItem item : activeItems) {
            Token t = buildToken(item, prefixTemps);
            all.add(t);
            sig.append(item.id).append(':').append(t.primary.length()).append(':').append(t.secondary.length()).append(t.addBolt ? 'b' : '-').append(',');
        }
        sig.append(layoutMode);
        lastSig = sig.toString();

        if (layoutMode == HudPrefs.LAYOUT_TWO_LINE && all.size() >= 2) {
            int split = (all.size() + 1) / 2;
            for (int i = 0; i < split; i++) row1.add(all.get(i));
            for (int i = split; i < all.size(); i++) row2.add(all.get(i));
        } else {
            row1.addAll(all);
        }
    }

    private Token buildToken(HudItem item, boolean prefixTemps) {
        int mutedText = withAlpha(theme.textColor, 0.72f);
        int dimText = withAlpha(theme.textColor, 0.55f);
        switch (item) {
            case FPS:
                return new Token(item, fps > 0 ? String.valueOf(fps) : "--",
                        fpsColor(fps), " FPS", mutedText, false, false);
            case GRAPH:
                return new Token(item, "", theme.accentColor, "", mutedText, true, false);
            case LOW1:
                return new Token(item, "1%L ", mutedText,
                        low1Fps > 0 ? String.valueOf(low1Fps) : "--", fpsColor(low1Fps), false, false);
            case FRAMETIME:
                return new Token(item, Float.isNaN(frameMs) ? "--" : String.format(Locale.US, "%.1f", frameMs),
                        Float.isNaN(frameMs) ? dimText : theme.textColor, "ms", mutedText, false, false);
            case CPU_TEMP:
                return new Token(item, prefixTemps ? "C " : "", mutedText,
                        formatCpuTemp(cpuTempC), tempColor(cpuTempC, 60f, 75f), false, false);
            case GPU_TEMP:
                return new Token(item, prefixTemps ? "G " : "G ", mutedText,
                        formatTemp(gpuTempC), tempColor(gpuTempC, 60f, 75f), false, false);
            case BAT_TEMP:
                return new Token(item, "B ", mutedText,
                        formatTemp(batTempC), tempColor(batTempC, 38f, 44f), false, false);
            case CPU_LOAD:
                return new Token(item, "C ", mutedText,
                        cpuLoadPct >= 0 ? cpuLoadPct + "%" : "--%", loadColor(cpuLoadPct), false, false);
            case GPU_LOAD:
                return new Token(item, "G ", mutedText,
                        gpuLoadPct >= 0 ? gpuLoadPct + "%" : "--%", loadColor(gpuLoadPct), false, false);
            case CPU_CLOCK:
                return new Token(item, "C ", mutedText,
                        cpuMhz > 0 ? String.format(Locale.US, "%.1fG", cpuMhz / 1000f) : "--",
                        cpuMhz > 0 ? theme.textColor : dimText, false, false);
            case GPU_CLOCK:
                return new Token(item, "G ", mutedText,
                        gpuMhz > 0 ? gpuMhz + "M" : "--",
                        gpuMhz > 0 ? theme.textColor : dimText, false, false);
            case POWER:
                return new Token(item, Float.isNaN(powerW) ? "--" : String.format(Locale.US, "%.1f", powerW),
                        Float.isNaN(powerW) ? dimText : powerColor(powerW), "W", mutedText, false, false);
            case RAM:
                if (Float.isNaN(ramUsedGb) || Float.isNaN(ramTotalGb)) {
                    return new Token(item, "RAM ", mutedText, "--", dimText, false, false);
                }
                return new Token(item, String.format(Locale.US, "%.1f", ramUsedGb),
                        theme.textColor, "/" + Math.round(ramTotalGb) + "G", mutedText, false, false);
            case BATTERY:
            default:
                return new Token(item, batteryPct >= 0 ? batteryPct + "%" : "--%",
                        batteryColor(), "", mutedText, false, charging);
        }
    }

    /** AYN's TEMP tile drops the decimals instead of rounding, so the CPU reading does too. */
    private String formatCpuTemp(float c) {
        return Float.isNaN(c) || tempF ? formatTemp(c) : (int) c + "°";
    }

    private String formatTemp(float c) {
        if (Float.isNaN(c)) return "--°";
        int v = tempF ? Math.round(c * 9f / 5f + 32f) : Math.round(c);
        return v + "°";
    }

    private float rowWidth(List<Token> tokens) {
        if (tokens.isEmpty()) return 0f;
        float scale = sizePercent / 100f;
        float w = 0f;
        for (int i = 0; i < tokens.size(); i++) {
            if (i > 0) w += sepGap + sepWidth + sepGap;
            Token t = tokens.get(i);
            if (t.isGraph) {
                w += graphW;
            } else {
                if (!t.primary.isEmpty()) w += textPaint.measureText(t.primary);
                if (!t.secondary.isEmpty()) w += textPaint.measureText(t.secondary);
                if (t.addBolt) w += dp(2.2f) * scale + boltSize * 0.65f;
            }
        }
        return w;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float textH = fontDescent - fontAscent;
        float contentW = Math.max(rowWidth(row1), rowWidth(row2));
        float contentH = row2.isEmpty() ? textH : (textH * 2f + rowGap);
        float extra = theme.outlineOnly ? dp(2f) * (sizePercent / 100f) : borderWidth;
        float stripePad = stripeWidth > 0 ? stripeWidth + dp(2f) * (sizePercent / 100f) : 0f;
        int w = (int) Math.ceil(stripePad + padH + contentW + padH + extra * 2f);
        int h = (int) Math.ceil(padV + contentH + padV + extra * 2f);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float inset = borderWidth / 2f;
        float scale = sizePercent / 100f;

        if (!theme.outlineOnly) {
            pillRect.set(inset, inset, w - inset, h - inset);
            float radius;
            if (theme.cornerRadiusDp >= 900f) {
                radius = row2.isEmpty() ? pillRect.height() / 2f : dp(10f) * scale;
            } else {
                radius = dp(theme.cornerRadiusDp) * scale;
            }

            bgPaint.setColor(theme.bgColor);
            canvas.drawRoundRect(pillRect, radius, radius, bgPaint);

            if (stripeWidth > 0f) {
                canvas.save();
                Path clip = new Path();
                clip.addRoundRect(pillRect, radius, radius, Path.Direction.CW);
                canvas.clipPath(clip);
                stripePaint.setColor(theme.leftStripeColor);
                canvas.drawRect(pillRect.left, pillRect.top, pillRect.left + stripeWidth, pillRect.bottom, stripePaint);
                canvas.restore();
            }

            if (borderWidth > 0f && theme.borderColor != 0) {
                borderPaint.setColor(theme.borderColor);
                borderPaint.setStrokeWidth(borderWidth);
                canvas.drawRoundRect(pillRect, radius, radius, borderPaint);
            }
        }

        float textH = fontDescent - fontAscent;
        float extra = theme.outlineOnly ? dp(2f) * scale : borderWidth;
        float stripePad = stripeWidth > 0 ? stripeWidth + dp(2f) * scale : 0f;
        float startX = extra + stripePad + padH;

        if (row2.isEmpty()) {
            float top = (h - textH) / 2f;
            drawRow(canvas, row1, startX, top, textH, scale);
        } else {
            float totalH = textH * 2f + rowGap;
            float top1 = (h - totalH) / 2f;
            drawRow(canvas, row1, startX, top1, textH, scale);
            drawRow(canvas, row2, startX, top1 + textH + rowGap, textH, scale);
        }
    }

    private void drawRow(Canvas canvas, List<Token> tokens, float startX, float topY, float textH, float scale) {
        float x = startX;
        float baseline = topY - fontAscent;
        float centerY = topY + textH / 2f;

        for (int i = 0; i < tokens.size(); i++) {
            if (i > 0) {
                x += sepGap;
                drawSeparator(canvas, x, centerY, textH);
                x += sepWidth + sepGap;
            }
            Token t = tokens.get(i);
            if (t.isGraph) {
                drawSparkline(canvas, x, centerY - graphH / 2f, graphW, graphH, scale);
                x += graphW;
            } else {
                if (!t.primary.isEmpty()) {
                    drawText(canvas, t.primary, x, baseline, t.primaryColor);
                    x += textPaint.measureText(t.primary);
                }
                if (!t.secondary.isEmpty()) {
                    drawText(canvas, t.secondary, x, baseline, t.secondaryColor);
                    x += textPaint.measureText(t.secondary);
                }
                if (t.addBolt) {
                    x += dp(2.2f) * scale;
                    drawBolt(canvas, x, centerY, boltSize, theme.accentColor);
                    x += boltSize * 0.65f;
                }
            }
        }
    }

    private void drawSparkline(Canvas canvas, float left, float top, float gw, float gh, float scale) {
        graphRect.set(left, top, left + gw, top + gh);
        if (!theme.outlineOnly) {
            graphBgPaint.setColor(theme == HudTheme.LIGHT_FROST ? 0x18000000 : 0x24FFFFFF);
            canvas.drawRoundRect(graphRect, dp(2f) * scale, dp(2f) * scale, graphBgPaint);
        } else {
            graphBgPaint.setColor(0x55000000);
            canvas.drawRoundRect(graphRect, dp(2f) * scale, dp(2f) * scale, graphBgPaint);
        }

        if (historyCount < 2 || fpsHistory.length < 2) return;

        float maxVal = 60f;
        for (int i = 0; i < historyCount; i++) {
            if (fpsHistory[i] > maxVal) maxVal = fpsHistory[i];
        }
        // Round ceiling cleanly so 60fps sits nicely near the top and 30fps near the middle
        maxVal = maxVal <= 62f ? 65f : maxVal * 1.08f;

        float pad = dp(1f) * scale;
        float iw = gw - pad * 2f;
        float ih = gh - pad * 2f;
        int n = historyCount;
        float stepX = n > 1 ? iw / (n - 1) : iw;

        graphPath.reset();
        fillPath.reset();
        for (int i = 0; i < n; i++) {
            float v = Math.max(0f, Math.min(maxVal, fpsHistory[i]));
            float px = left + pad + i * stepX;
            float py = top + pad + ih * (1f - v / maxVal);
            if (i == 0) {
                graphPath.moveTo(px, py);
                fillPath.moveTo(px, top + gh - pad);
                fillPath.lineTo(px, py);
            } else {
                graphPath.lineTo(px, py);
                fillPath.lineTo(px, py);
            }
        }
        fillPath.lineTo(left + pad + (n - 1) * stepX, top + gh - pad);
        fillPath.close();

        int lineCol = colorCues ? fpsColor(fps) : theme.accentColor;
        graphFillPaint.setColor(withAlpha(lineCol, 0.25f));
        canvas.drawPath(fillPath, graphFillPaint);
        graphLinePaint.setColor(lineCol);
        canvas.drawPath(graphPath, graphLinePaint);
    }

    private void drawText(Canvas canvas, String text, float x, float baseline, int color) {
        if (theme.outlineOnly) {
            canvas.drawText(text, x, baseline, strokePaint);
        }
        textPaint.setColor(color);
        canvas.drawText(text, x, baseline, textPaint);
    }

    private void drawSeparator(Canvas canvas, float x, float centerY, float textH) {
        float sepH = textH * 0.68f;
        float top = centerY - sepH / 2f;
        if (theme.outlineOnly) {
            sepPaint.setColor(0xAA000000);
            canvas.drawRect(x - 1f, top - 1f, x + sepWidth + 1f, top + sepH + 1f, sepPaint);
        }
        sepPaint.setColor(theme.separatorColor);
        canvas.drawRect(x, top, x + sepWidth, top + sepH, sepPaint);
    }

    private void drawBolt(Canvas canvas, float left, float centerY, float size, int color) {
        float bw = size * 0.62f;
        float top = centerY - size * 0.48f;
        boltPath.reset();
        boltPath.moveTo(left + bw * 0.62f, top);
        boltPath.lineTo(left, top + size * 0.54f);
        boltPath.lineTo(left + bw * 0.44f, top + size * 0.54f);
        boltPath.lineTo(left + bw * 0.32f, top + size);
        boltPath.lineTo(left + bw, top + size * 0.42f);
        boltPath.lineTo(left + bw * 0.56f, top + size * 0.42f);
        boltPath.close();
        if (theme.outlineOnly) {
            float prev = strokePaint.getStrokeWidth();
            strokePaint.setStrokeWidth(Math.max(1.5f, size * 0.16f));
            canvas.drawPath(boltPath, strokePaint);
            strokePaint.setStrokeWidth(prev);
        }
        boltPaint.setColor(color);
        canvas.drawPath(boltPath, boltPaint);
    }

    private int fpsColor(int val) {
        if (!colorCues || val <= 0) return val <= 0 ? withAlpha(theme.textColor, 0.55f) : theme.textColor;
        if (val >= 50) return theme.goodColor;
        if (val >= 30) return theme.midColor;
        if (val >= 20) return theme.warnColor;
        return theme.badColor;
    }

    private int tempColor(float c, float warnC, float badC) {
        if (!colorCues || Float.isNaN(c)) return Float.isNaN(c) ? withAlpha(theme.textColor, 0.55f) : theme.textColor;
        if (c < warnC) return theme.goodColor;
        if (c < badC) return theme.warnColor;
        return theme.badColor;
    }

    private int loadColor(int pct) {
        if (!colorCues || pct < 0) return pct < 0 ? withAlpha(theme.textColor, 0.55f) : theme.textColor;
        if (pct >= 90) return theme.warnColor;
        return theme.textColor;
    }

    private int powerColor(float w) {
        if (!colorCues || Float.isNaN(w)) return theme.textColor;
        if (w >= 14f) return theme.badColor;
        if (w >= 9f) return theme.warnColor;
        return theme.textColor;
    }

    private int batteryColor() {
        if (!colorCues || batteryPct < 0) return batteryPct < 0 ? withAlpha(theme.textColor, 0.55f) : theme.textColor;
        if (batteryPct <= 15) return theme.badColor;
        if (batteryPct <= 30) return theme.warnColor;
        return theme.textColor;
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.round(((color >>> 24) & 0xFF) * alpha);
        return (a << 24) | (color & 0x00FFFFFF);
    }
}

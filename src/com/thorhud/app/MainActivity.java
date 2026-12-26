package com.thorhud.app;

import android.Manifest;
import android.app.Activity;
import android.app.StatusBarManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Clean, dark handheld-friendly settings & live preview screen for ThorHUD v1.1.
 */
public class MainActivity extends Activity {
    private static final int REQ_NOTIF = 101;
    private static final int BG = 0xFF0E1015;
    private static final int CARD = 0xFF171B24;
    private static final int CARD_BORDER = 0xFF262C3A;
    private static final int ROW_BG = 0xFF1D222E;
    private static final int TEXT = 0xFFF0F2F7;
    private static final int MUTED = 0xFF9BA2B2;
    private static final int ACCENT = 0xFF4AD7B0;
    private static final int CHIP_OFF = 0xFF202633;
    private static final int WARN = 0xFFFFC15E;
    private static final int ERR = 0xFFFF6B6B;

    private HudPillView previewPill;
    private FrameLayout previewStage;
    private Switch masterSwitch;
    private Switch freeDragSwitch;
    private TextView statusBadge;
    private TextView diagText;
    private TextView permBtn;
    private TextView battBtn;
    private TextView updateBanner;
    private TextView updateBtn;
    private LinearLayout itemsContainer;

    private final List<Chip> themeChips = new ArrayList<>();
    private final List<Chip> presetChips = new ArrayList<>();
    private final List<Chip> layoutChips = new ArrayList<>();
    private final List<Chip> sizeChips = new ArrayList<>();
    private final List<Chip> posChips = new ArrayList<>();
    private final List<Chip> screenChips = new ArrayList<>();
    private final List<Chip> unitChips = new ArrayList<>();
    private final List<Chip> rateChips = new ArrayList<>();

    private SeekBar sizeSeek;
    private TextView sizeVal;
    private SeekBar opacitySeek;
    private TextView opacityVal;
    private SeekBar marginSeek;
    private TextView marginVal;

    private boolean updatingUi = false;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            syncRuntimeState();
        }
    };

    private static final class Chip {
        final TextView view;
        final int tag;
        final String strTag;
        final HudTheme theme;
        Chip(TextView v, int tag, String strTag, HudTheme theme) {
            this.view = v;
            this.tag = tag;
            this.strTag = strTag;
            this.theme = theme;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        syncAllControls();
        syncRuntimeState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stateReceiver, new IntentFilter(HudOverlayService.ACTION_STATE_CHANGED), Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, new IntentFilter(HudOverlayService.ACTION_STATE_CHANGED));
        }
        syncRuntimeState();
        UpdateCheck.checkIfDue(this);
    }

    @Override
    protected void onPause() {
        try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) {}
        super.onPause();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // ---- Pinned top header + live preview ----
        LinearLayout topWrap = new LinearLayout(this);
        topWrap.setOrientation(LinearLayout.VERTICAL);
        topWrap.setPadding(dp(16), dp(12), dp(16), dp(10));
        topWrap.setBackgroundColor(0xFF10131A);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText("ThorHUD");
        title.setTextColor(TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        titleCol.addView(title);

        statusBadge = new TextView(this);
        statusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        statusBadge.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        statusBadge.setPadding(0, dp(2), 0, 0);
        titleCol.addView(statusBadge);
        header.addView(titleCol);

        masterSwitch = new Switch(this);
        masterSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (updatingUi) return;
            toggleService(checked);
        });
        header.addView(masterSwitch);
        topWrap.addView(header);

        updateBanner = makeActionButton("", true, this::openReleasePage);
        updateBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams bannerLp = matchWrapMarginBottom(0);
        bannerLp.topMargin = dp(8);
        topWrap.addView(updateBanner, bannerLp);

        previewStage = new PreviewBackdrop(this);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(106));
        stageLp.topMargin = dp(8);
        previewStage.setLayoutParams(stageLp);

        TextView previewLabel = new TextView(this);
        previewLabel.setText("LIVE PREVIEW");
        previewLabel.setTextColor(0x48FFFFFF);
        previewLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        previewLabel.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        previewLabel.setLetterSpacing(0.12f);
        previewStage.addView(previewLabel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        previewPill = new HudPillView(this);
        previewPill.applySampleValues();
        previewStage.addView(previewPill, makePreviewPillParams());
        topWrap.addView(previewStage);
        root.addView(topWrap);

        View div = new View(this);
        div.setBackgroundColor(CARD_BORDER);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        // ---- Scrollable settings ----
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(12), dp(16), dp(26));

        // 1. Presets & Layout
        LinearLayout presetCard = makeCard(list, "PRESETS & LAYOUT");
        LinearLayout pRow = makeRow(presetCard, dp(10));
        addStrChip(pRow, presetChips, "Minimal", HudPrefs.PRESET_MINIMAL, () -> selectPreset(HudPrefs.PRESET_MINIMAL));
        addStrChip(pRow, presetChips, "Normal", HudPrefs.PRESET_NORMAL, () -> selectPreset(HudPrefs.PRESET_NORMAL));
        addStrChip(pRow, presetChips, "Full", HudPrefs.PRESET_FULL, () -> selectPreset(HudPrefs.PRESET_FULL));
        addStrChip(pRow, presetChips, "Custom", HudPrefs.PRESET_CUSTOM, () -> syncPresetChips());

        LinearLayout lRow = makeRow(presetCard, 0);
        addChipToRow(lRow, layoutChips, "1-Line Pill", HudPrefs.LAYOUT_PILL, () -> {
            HudPrefs.setLayoutMode(this, HudPrefs.LAYOUT_PILL);
            syncChoiceChips(layoutChips, HudPrefs.LAYOUT_PILL);
            updatePreview();
        });
        addChipToRow(lRow, layoutChips, "2-Line Card", HudPrefs.LAYOUT_TWO_LINE, () -> {
            HudPrefs.setLayoutMode(this, HudPrefs.LAYOUT_TWO_LINE);
            syncChoiceChips(layoutChips, HudPrefs.LAYOUT_TWO_LINE);
            updatePreview();
        });

        // 2. Items & Order (toggle + ▲/▼)
        LinearLayout itemsCard = makeCard(list, "ITEMS & ORDER");
        TextView itemsHint = makeSubLabel("Tap an item to show/hide. Use arrows to reorder.");
        itemsCard.addView(itemsHint);
        itemsContainer = new LinearLayout(this);
        itemsContainer.setOrientation(LinearLayout.VERTICAL);
        itemsCard.addView(itemsContainer);

        // 3. Theme card
        LinearLayout themeCard = makeCard(list, "THEME");
        HorizontalScrollView hScroll = new HorizontalScrollView(this);
        hScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (HudTheme t : HudTheme.values()) {
            TextView tv = makeChip(t.label, () -> {
                HudPrefs.setTheme(this, t);
                syncThemeChips();
                updatePreview();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            themeRow.addView(tv, lp);
            themeChips.add(new Chip(tv, 0, t.id, t));
        }
        hScroll.addView(themeRow);
        themeCard.addView(hScroll);

        // 4. Size & Opacity card
        LinearLayout lookCard = makeCard(list, "SIZE & OPACITY");
        LinearLayout sizePresets = makeRow(lookCard, dp(10));
        addChipToRow(sizePresets, sizeChips, "Small", HudPrefs.SIZE_SMALL, () -> {
            HudPrefs.setSizePercent(this, HudPrefs.SIZE_SMALL);
            syncSlidersAndSizeChips();
            updatePreview();
        });
        addChipToRow(sizePresets, sizeChips, "Medium", HudPrefs.SIZE_MEDIUM, () -> {
            HudPrefs.setSizePercent(this, HudPrefs.SIZE_MEDIUM);
            syncSlidersAndSizeChips();
            updatePreview();
        });
        addChipToRow(sizePresets, sizeChips, "Large", HudPrefs.SIZE_LARGE, () -> {
            HudPrefs.setSizePercent(this, HudPrefs.SIZE_LARGE);
            syncSlidersAndSizeChips();
            updatePreview();
        });

        sizeVal = new TextView(this);
        sizeSeek = addSlider(lookCard, "Size", sizeVal, HudPrefs.SIZE_MAX - HudPrefs.SIZE_MIN, progress -> {
            int pct = HudPrefs.SIZE_MIN + progress;
            sizeVal.setText(pct + "%");
            HudPrefs.setSizePercent(this, pct);
            syncChoiceChips(sizeChips, pct);
            updatePreview();
        });

        opacityVal = new TextView(this);
        opacitySeek = addSlider(lookCard, "Opacity", opacityVal, 80, progress -> {
            int pct = 20 + progress;
            opacityVal.setText(pct + "%");
            HudPrefs.setOpacityPercent(this, pct);
            updatePreview();
        });

        marginVal = new TextView(this);
        marginSeek = addSlider(lookCard, "Edge Margin", marginVal, 34, progress -> {
            int m = 2 + progress;
            marginVal.setText(m + " dp");
            HudPrefs.setMarginDp(this, m);
            updatePreview();
        });

        // 5. Placement card
        LinearLayout placeCard = makeCard(list, "PLACEMENT");
        DisplayManager dm = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        int displayCount = (dm != null && dm.getDisplays() != null) ? dm.getDisplays().length : 1;
        placeCard.addView(makeSubLabel(displayCount > 1
                ? "Screen (" + displayCount + " displays detected)"
                : "Screen (single display detected)"));
        LinearLayout screenRow = makeRow(placeCard, dp(10));
        addChipToRow(screenRow, screenChips, "Top Screen", HudPrefs.SCREEN_TOP, () -> {
            HudPrefs.setScreen(this, HudPrefs.SCREEN_TOP);
            syncChoiceChips(screenChips, HudPrefs.SCREEN_TOP);
        });
        addChipToRow(screenRow, screenChips, "Bottom Screen", HudPrefs.SCREEN_BOTTOM, () -> {
            HudPrefs.setScreen(this, HudPrefs.SCREEN_BOTTOM);
            syncChoiceChips(screenChips, HudPrefs.SCREEN_BOTTOM);
        });

        placeCard.addView(makeSubLabel("Anchor Position (locked & click-through)"));
        LinearLayout pRow1 = makeRow(placeCard, dp(6));
        addPosChip(pRow1, "Top-Left", HudPrefs.POS_TOP_LEFT);
        addPosChip(pRow1, "Top-Center", HudPrefs.POS_TOP_CENTER);
        addPosChip(pRow1, "Top-Right", HudPrefs.POS_TOP_RIGHT);
        LinearLayout pRow2 = makeRow(placeCard, dp(8));
        addPosChip(pRow2, "Bot-Left", HudPrefs.POS_BOTTOM_LEFT);
        addPosChip(pRow2, "Bot-Center", HudPrefs.POS_BOTTOM_CENTER);
        addPosChip(pRow2, "Bot-Right", HudPrefs.POS_BOTTOM_RIGHT);

        freeDragSwitch = addSwitchRow(placeCard, "Free drag position",
                "Unlock to drag the pill anywhere. Turn off to lock & click-through.",
                HudPrefs.isFreeDrag(this), on -> {
                    HudPrefs.setFreeDrag(this, on);
                    if (on) {
                        Toast.makeText(this, "Drag the overlay pill to position it, then turn off Free drag to lock it.", Toast.LENGTH_SHORT).show();
                    }
                    updatePreview();
                });

        // 6. Display & Behavior card
        LinearLayout optCard = makeCard(list, "DISPLAY & BEHAVIOR");
        optCard.addView(makeSubLabel("Temperature Unit"));
        LinearLayout unitRow = makeRow(optCard, dp(10));
        addChipToRow(unitRow, unitChips, "Celsius (°C)", 0, () -> {
            HudPrefs.setTempF(this, false);
            syncChoiceChips(unitChips, 0);
            updatePreview();
        });
        addChipToRow(unitRow, unitChips, "Fahrenheit (°F)", 1, () -> {
            HudPrefs.setTempF(this, true);
            syncChoiceChips(unitChips, 1);
            updatePreview();
        });

        optCard.addView(makeSubLabel("Refresh Rate"));
        LinearLayout rateRow = makeRow(optCard, dp(10));
        addChipToRow(rateRow, rateChips, "0.5s (Fast)", 500, () -> {
            HudPrefs.setRefreshMs(this, 500);
            syncChoiceChips(rateChips, 500);
        });
        addChipToRow(rateRow, rateChips, "1.0s (Light)", 1000, () -> {
            HudPrefs.setRefreshMs(this, 1000);
            syncChoiceChips(rateChips, 1000);
        });

        addSwitchRow(optCard, "Color cues", "Green/cyan/amber/red tints for FPS, temp, watts & battery",
                HudPrefs.isColorCues(this), on -> {
                    HudPrefs.setColorCues(this, on);
                    updatePreview();
                });

        addSwitchRow(optCard, "Auto-hide on home screen", "Show in games & apps; hide on launcher",
                HudPrefs.isAutoHideHome(this), on -> HudPrefs.setAutoHideHome(this, on));

        addSwitchRow(optCard, "Start on boot", "Turn ThorHUD back on after a restart",
                HudPrefs.isStartOnBoot(this), on -> HudPrefs.setStartOnBoot(this, on));

        // 7. Setup & Diagnostics card
        LinearLayout setupCard = makeCard(list, "SETUP & DIAGNOSTICS");
        setupCard.addView(makeActionButton("Add Quick Settings Tile", true, this::requestAddQsTile), matchWrapMarginBottom(dp(8)));

        permBtn = makeActionButton("Grant Overlay Permission", false, () ->
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))));
        setupCard.addView(permBtn, matchWrapMarginBottom(dp(8)));

        battBtn = makeActionButton("Set Battery to Unrestricted", false, () -> {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable t) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
        setupCard.addView(battBtn, matchWrapMarginBottom(dp(8)));

        updateBtn = makeActionButton("Check for Updates", false, this::checkForUpdates);
        setupCard.addView(updateBtn, matchWrapMarginBottom(dp(4)));
        addSwitchRow(setupCard, "Check for updates automatically", "Asks GitHub once a day. The only thing that uses the internet",
                UpdateCheck.isAuto(this), on -> UpdateCheck.setAuto(this, on));

        diagText = new TextView(this);
        diagText.setTextColor(MUTED);
        diagText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        diagText.setTypeface(Typeface.MONOSPACE);
        setupCard.addView(diagText);

        scroll.addView(list);
        root.addView(scroll);
        setContentView(root);
    }

    private void addPosChip(LinearLayout row, String label, int pos) {
        addChipToRow(row, posChips, label, pos, () -> {
            HudPrefs.setFreeDrag(this, false);
            HudPrefs.setPos(this, pos);
            updatingUi = true;
            freeDragSwitch.setChecked(false);
            updatingUi = false;
            syncChoiceChips(posChips, pos);
            updatePreview();
        });
    }

    private void selectPreset(String presetId) {
        HudPrefs.applyPreset(this, presetId);
        syncPresetChips();
        rebuildItemsList();
        updatePreview();
    }

    private void rebuildItemsList() {
        itemsContainer.removeAllViews();
        List<HudItem> order = HudPrefs.getItemOrder(this);
        Set<HudItem> enabled = HudPrefs.getEnabledItems(this);

        // Display enabled items first (in exact order), then disabled items underneath
        List<HudItem> displayOrder = new ArrayList<>();
        for (HudItem i : order) if (enabled.contains(i)) displayOrder.add(i);
        for (HudItem i : order) if (!enabled.contains(i)) displayOrder.add(i);

        int activeCount = 0;
        for (HudItem i : displayOrder) if (enabled.contains(i)) activeCount++;

        for (int idx = 0; idx < displayOrder.size(); idx++) {
            final HudItem item = displayOrder.get(idx);
            final boolean isOn = enabled.contains(item);
            final int myIdx = idx;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable rbg = new GradientDrawable();
            rbg.setCornerRadius(dp(9));
            rbg.setColor(isOn ? 0x1A4AD7B0 : ROW_BG);
            rbg.setStroke(dp(1), isOn ? 0x664AD7B0 : CARD_BORDER);
            row.setBackground(rbg);
            row.setPadding(dp(10), dp(6), dp(6), dp(6));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(5);
            row.setLayoutParams(rlp);

            // Toggle area (dot + label)
            LinearLayout clickArea = new LinearLayout(this);
            clickArea.setOrientation(LinearLayout.HORIZONTAL);
            clickArea.setGravity(Gravity.CENTER_VERTICAL);
            clickArea.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            clickArea.setPadding(dp(2), dp(4), dp(8), dp(4));

            TextView dot = new TextView(this);
            dot.setText(isOn ? "●  " : "○  ");
            dot.setTextColor(isOn ? ACCENT : 0xFF5A6275);
            dot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            clickArea.addView(dot);

            TextView lbl = new TextView(this);
            lbl.setText(item.label);
            lbl.setTextColor(isOn ? TEXT : MUTED);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            lbl.setTypeface(Typeface.create(Typeface.SANS_SERIF, isOn ? Typeface.BOLD : Typeface.NORMAL));
            clickArea.addView(lbl);

            clickArea.setOnClickListener(v -> {
                if (isOn && enabled.size() <= 1) {
                    Toast.makeText(this, "Keep at least 1 item visible", Toast.LENGTH_SHORT).show();
                    return;
                }
                HudPrefs.setItemEnabled(this, item, !isOn);
                // Keep newly toggled-on item at the end of enabled items
                if (!isOn) {
                    List<HudItem> next = new ArrayList<>();
                    Set<HudItem> newEn = HudPrefs.getEnabledItems(this);
                    for (HudItem x : displayOrder) if (x != item && newEn.contains(x)) next.add(x);
                    next.add(item);
                    for (HudItem x : displayOrder) if (x != item && !newEn.contains(x)) next.add(x);
                    HudPrefs.setItemOrder(this, next);
                }
                syncPresetChips();
                rebuildItemsList();
                updatePreview();
            });
            row.addView(clickArea);

            // Up / Down arrows for active items
            if (isOn) {
                boolean canUp = myIdx > 0;
                boolean canDown = myIdx < activeCount - 1;
                TextView upBtn = makeArrowBtn("▲", canUp, () -> {
                    if (!canUp) return;
                    swapOrder(displayOrder, myIdx, myIdx - 1);
                });
                TextView dnBtn = makeArrowBtn("▼", canDown, () -> {
                    if (!canDown) return;
                    swapOrder(displayOrder, myIdx, myIdx + 1);
                });
                row.addView(upBtn);
                row.addView(dnBtn);
            }
            itemsContainer.addView(row);
        }
    }

    private void swapOrder(List<HudItem> list, int a, int b) {
        HudItem tmp = list.get(a);
        list.set(a, list.get(b));
        list.set(b, tmp);
        HudPrefs.setItemOrder(this, list);
        syncPresetChips();
        rebuildItemsList();
        updatePreview();
    }

    private TextView makeArrowBtn(String symbol, boolean enabled, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(symbol);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTextColor(enabled ? TEXT : 0xFF3E4554);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34), dp(30));
        lp.leftMargin = dp(4);
        tv.setLayoutParams(lp);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(6));
        bg.setColor(enabled ? CHIP_OFF : 0x00000000);
        if (enabled) bg.setStroke(dp(1), CARD_BORDER);
        tv.setBackground(bg);
        if (enabled) tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private void toggleService(boolean on) {
        if (on) {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Grant overlay permission first", Toast.LENGTH_SHORT).show();
                updatingUi = true;
                masterSwitch.setChecked(false);
                updatingUi = false;
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                return;
            }
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            }
            HudOverlayService.start(this);
        } else {
            HudOverlayService.stop(this);
        }
        syncRuntimeState();
    }

    private void openReleasePage() {
        try {
            startActivity(UpdateCheck.releasePageIntent());
        } catch (Throwable t) {
            Toast.makeText(this, "No browser found. Visit " + UpdateCheck.RELEASE_PAGE, Toast.LENGTH_LONG).show();
        }
    }

    private void checkForUpdates() {
        if (UpdateCheck.availableVersion(this) != null) {
            openReleasePage();
            return;
        }
        Toast.makeText(this, "Checking GitHub…", Toast.LENGTH_SHORT).show();
        UpdateCheck.check(this, ok -> runOnUiThread(() -> {
            String v = UpdateCheck.availableVersion(this);
            Toast.makeText(this, !ok ? "Couldn't reach GitHub. Check your connection"
                    : v != null ? "ThorHUD " + v + " is available"
                    : "You have the latest version", Toast.LENGTH_SHORT).show();
        }));
    }

    private void requestAddQsTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            StatusBarManager sbm = getSystemService(StatusBarManager.class);
            if (sbm != null) {
                sbm.requestAddTileService(
                        new ComponentName(this, HudTileService.class),
                        getString(R.string.tile_label),
                        Icon.createWithResource(this, R.drawable.ic_qs_tile),
                        getMainExecutor(),
                        result -> {
                            String msg;
                            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                                msg = "ThorHUD tile added to Quick Settings!";
                            } else if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                                msg = "ThorHUD tile is already in Quick Settings";
                            } else {
                                msg = "Swipe down Quick Settings -> Edit to add ThorHUD";
                            }
                            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                        });
                return;
            }
        }
        Toast.makeText(this, "Swipe down Quick Settings -> Edit to add ThorHUD", Toast.LENGTH_LONG).show();
    }

    private void syncAllControls() {
        syncPresetChips();
        syncChoiceChips(layoutChips, HudPrefs.getLayoutMode(this));
        rebuildItemsList();
        syncThemeChips();
        syncSlidersAndSizeChips();
        syncChoiceChips(screenChips, HudPrefs.getScreen(this));
        syncChoiceChips(posChips, HudPrefs.isFreeDrag(this) ? -1 : HudPrefs.getPos(this));
        syncChoiceChips(unitChips, HudPrefs.isTempF(this) ? 1 : 0);
        syncChoiceChips(rateChips, HudPrefs.getRefreshMs(this));
        updatePreview();
    }

    private void syncPresetChips() {
        String p = HudPrefs.getPreset(this);
        for (Chip c : presetChips) {
            styleChip(c.view, p.equals(c.strTag), ACCENT);
        }
    }

    private void syncSlidersAndSizeChips() {
        updatingUi = true;
        int sz = HudPrefs.getSizePercent(this);
        sizeSeek.setProgress(sz - HudPrefs.SIZE_MIN);
        sizeVal.setText(sz + "%");

        int op = HudPrefs.getOpacityPercent(this);
        opacitySeek.setProgress(op - 20);
        opacityVal.setText(op + "%");

        int m = HudPrefs.getMarginDp(this);
        marginSeek.setProgress(m - 2);
        marginVal.setText(m + " dp");
        updatingUi = false;
        syncChoiceChips(sizeChips, sz);
    }

    private void syncThemeChips() {
        HudTheme cur = HudPrefs.getTheme(this);
        for (Chip c : themeChips) {
            boolean sel = c.theme == cur;
            styleChip(c.view, sel, sel ? c.theme.accentColor : CHIP_OFF);
        }
    }

    private void syncChoiceChips(List<Chip> chips, int selectedTag) {
        for (Chip c : chips) {
            styleChip(c.view, c.tag == selectedTag, ACCENT);
        }
    }

    private void updatePreview() {
        previewPill.applyConfig(
                HudPrefs.getTheme(this),
                HudPrefs.getSizePercent(this),
                HudPrefs.getOpacityPercent(this),
                HudPrefs.getLayoutMode(this),
                HudPrefs.isTempF(this),
                HudPrefs.isColorCues(this),
                HudPrefs.getActiveItems(this));
        previewPill.setLayoutParams(makePreviewPillParams());
        TelemetryEngine.Snapshot snap = HudOverlayService.lastSnapshot;
        if (HudOverlayService.isRunning && snap != null) {
            previewPill.updateSnapshot(snap);
        } else {
            previewPill.applySampleValues();
        }
    }

    private FrameLayout.LayoutParams makePreviewPillParams() {
        int pos = HudPrefs.getPos(this);
        int grav;
        switch (pos) {
            case HudPrefs.POS_TOP_CENTER:    grav = Gravity.TOP | Gravity.CENTER_HORIZONTAL; break;
            case HudPrefs.POS_TOP_RIGHT:     grav = Gravity.TOP | Gravity.END; break;
            case HudPrefs.POS_BOTTOM_LEFT:   grav = Gravity.BOTTOM | Gravity.START; break;
            case HudPrefs.POS_BOTTOM_CENTER: grav = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; break;
            case HudPrefs.POS_BOTTOM_RIGHT:  grav = Gravity.BOTTOM | Gravity.END; break;
            default:                         grav = Gravity.TOP | Gravity.START; break;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, grav);
        int m = Math.min(dp(HudPrefs.getMarginDp(this)), dp(16));
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private void syncRuntimeState() {
        updatingUi = true;
        boolean running = HudOverlayService.isRunning;
        masterSwitch.setChecked(running);
        freeDragSwitch.setChecked(HudPrefs.isFreeDrag(this));
        updatingUi = false;

        boolean hasOverlay = Settings.canDrawOverlays(this);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean unrestricted = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());

        permBtn.setText(hasOverlay ? "Overlay Permission: Granted ✓" : "Grant Overlay Permission (Required)");
        styleActionBtn(permBtn, !hasOverlay, hasOverlay);
        battBtn.setText(unrestricted ? "Battery Optimization: Unrestricted ✓" : "Set Battery to Unrestricted");
        styleActionBtn(battBtn, false, unrestricted);

        String installed = UpdateCheck.installedVersion(this);
        String newer = UpdateCheck.availableVersion(this);
        updateBanner.setVisibility(newer != null ? View.VISIBLE : View.GONE);
        updateBanner.setText("ThorHUD " + newer + " is available. Tap to open GitHub");
        updateBtn.setText(newer != null ? "Open Download Page (" + newer + ")" : "Check for Updates (installed: " + installed + ")");

        boolean ps = PServerClient.isAvailable();
        if (!hasOverlay) {
            statusBadge.setText("● Overlay permission needed");
            statusBadge.setTextColor(ERR);
        } else if (ps) {
            statusBadge.setText(running ? "● Active · PServer ready (v" + installed + ")" : "● PServer ready (v" + installed + ")");
            statusBadge.setTextColor(running ? ACCENT : 0xFF8BE2C8);
        } else {
            statusBadge.setText(running ? "● Active · Fallback mode" : "● Fallback mode (no PServer)");
            statusBadge.setTextColor(WARN);
        }

        TelemetryEngine.Snapshot s = HudOverlayService.lastSnapshot;
        if (s != null && running) {
            String cpuT = Float.isNaN(s.cpuTempC) ? "--" : String.format(Locale.US, "%.1f°C", s.cpuTempC);
            String gpuT = Float.isNaN(s.gpuTempC) ? "--" : String.format(Locale.US, "%.1f°C", s.gpuTempC);
            String batT = Float.isNaN(s.batTempC) ? "--" : String.format(Locale.US, "%.1f°C", s.batTempC);
            String w = Float.isNaN(s.powerW) ? "--" : String.format(Locale.US, "%.2fW", s.powerW);
            String ram = Float.isNaN(s.ramUsedGb) ? "--" : String.format(Locale.US, "%.1f/%.0fG", s.ramUsedGb, s.ramTotalGb);
            String fm = Float.isNaN(s.frameMs) ? "--" : String.format(Locale.US, "%.1fms", s.frameMs);
            diagText.setText(
                    "Backend: " + (s.pServerOk ? "PServerBinder" : "Fallback") + "  |  Zones: " + s.zoneLabel + "\n"
                    + "FPS: " + (s.fps > 0 ? s.fps : "--") + "  1%L: " + (s.low1Fps > 0 ? s.low1Fps : "--") + "  Frame: " + fm + "\n"
                    + "Temp: C " + cpuT + " · G " + gpuT + " · B " + batT + "\n"
                    + "Load: C " + (s.cpuLoadPct >= 0 ? s.cpuLoadPct + "%" : "--")
                    + " · G " + (s.gpuLoadPct >= 0 ? s.gpuLoadPct + "%" : "--")
                    + "  |  Clk: " + (s.cpuMhz > 0 ? s.cpuMhz + "M" : "--") + "/" + (s.gpuMhz > 0 ? s.gpuMhz + "M" : "--") + "\n"
                    + "Power: " + w + "  |  RAM: " + ram + "  |  Bat: " + s.batteryPct + "%" + (s.charging ? " ⚡" : "") + "\n"
                    + "FG: " + (s.fgPkg == null || s.fgPkg.isEmpty() ? "unknown" : s.fgPkg));
            previewPill.updateSnapshot(s);
        } else {
            diagText.setText("Backend: " + (ps ? "PServerBinder (detected)" : "Fallback (non-AYN device)")
                    + "\nTurn on ThorHUD to see live sensor values.");
        }
    }

    // ---- UI helpers ----

    private LinearLayout makeCard(LinearLayout parent, String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), CARD_BORDER);
        card.setBackground(bg);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        parent.addView(card, lp);

        TextView h = new TextView(this);
        h.setText(heading);
        h.setTextColor(ACCENT);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        h.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        h.setLetterSpacing(0.1f);
        h.setPadding(0, 0, 0, dp(8));
        card.addView(h);
        return card;
    }

    private TextView makeSubLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setPadding(0, dp(2), 0, dp(6));
        return tv;
    }

    private LinearLayout makeRow(LinearLayout parent, int bottomMargin) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = bottomMargin;
        parent.addView(row, lp);
        return row;
    }

    private void addChipToRow(LinearLayout row, List<Chip> bucket, String label, int tag, Runnable onClick) {
        TextView tv = makeChip(label, onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(6);
        row.addView(tv, lp);
        bucket.add(new Chip(tv, tag, null, null));
    }

    private void addStrChip(LinearLayout row, List<Chip> bucket, String label, String tag, Runnable onClick) {
        TextView tv = makeChip(label, onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(6);
        row.addView(tv, lp);
        bucket.add(new Chip(tv, 0, tag, null));
    }

    private TextView makeChip(String label, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        tv.setPadding(dp(8), dp(8), dp(8), dp(8));
        tv.setSingleLine(true);
        tv.setFocusable(true);
        tv.setOnClickListener(v -> onClick.run());
        styleChip(tv, false, ACCENT);
        return tv;
    }

    private void styleChip(TextView tv, boolean selected, int accentColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        if (selected) {
            bg.setColor(0x28000000 | (accentColor & 0x00FFFFFF));
            bg.setStroke(dp(1.2f), accentColor);
            tv.setTextColor(TEXT);
        } else {
            bg.setColor(CHIP_OFF);
            bg.setStroke(dp(1), CARD_BORDER);
            tv.setTextColor(MUTED);
        }
        tv.setBackground(bg);
    }

    private interface IntListener { void onChange(int val); }
    private interface BoolListener { void onChange(boolean val); }

    private SeekBar addSlider(LinearLayout parent, String label, TextView valView, int max, IntListener cb) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextColor(TEXT);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(lbl);

        valView.setTextColor(ACCENT);
        valView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        valView.setTypeface(Typeface.MONOSPACE);
        header.addView(valView);
        parent.addView(header);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setPadding(dp(4), dp(4), dp(4), dp(10));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (updatingUi || !fromUser) return;
                cb.onChange(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        parent.addView(sb);
        return sb;
    }

    private Switch addSwitchRow(LinearLayout parent, String label, String sub, boolean initial, BoolListener cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(5));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(MUTED);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        textCol.addView(t);
        textCol.addView(s);
        row.addView(textCol);

        Switch sw = new Switch(this);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, c) -> {
            if (updatingUi) return;
            cb.onChange(c);
        });
        row.addView(sw);
        row.setOnClickListener(v -> sw.toggle());
        parent.addView(row);
        return sw;
    }

    private TextView makeActionButton(String text, boolean primary, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        tv.setPadding(dp(12), dp(11), dp(12), dp(11));
        tv.setFocusable(true);
        tv.setOnClickListener(v -> onClick.run());
        styleActionBtn(tv, primary, false);
        return tv;
    }

    private void styleActionBtn(TextView tv, boolean accentFill, boolean done) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        if (accentFill) {
            bg.setColor(ACCENT);
            tv.setTextColor(0xFF0A1412);
        } else if (done) {
            bg.setColor(0x1E4AD7B0);
            bg.setStroke(dp(1), 0x554AD7B0);
            tv.setTextColor(ACCENT);
        } else {
            bg.setColor(CHIP_OFF);
            bg.setStroke(dp(1), CARD_BORDER);
            tv.setTextColor(TEXT);
        }
        tv.setBackground(bg);
    }

    private LinearLayout.LayoutParams matchWrapMarginBottom(int px) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = px;
        return lp;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private final class PreviewBackdrop extends FrameLayout {
        private final Paint grad = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);

        PreviewBackdrop(Context c) {
            super(c);
            setWillNotDraw(false);
            border.setStyle(Paint.Style.STROKE);
            border.setColor(CARD_BORDER);
            border.setStrokeWidth(dp(1));
            grid.setColor(0x12FFFFFF);
            grid.setStrokeWidth(dp(1));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            grad.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xFF1F2B3D, 0xFF283747, 0xFF475766, 0xFF1A222D},
                    new float[]{0f, 0.45f, 0.72f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float r = dp(12);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), r, r, grad);
            int step = dp(24);
            for (int x = step; x < getWidth(); x += step) {
                canvas.drawLine(x, 0, x, getHeight(), grid);
            }
            for (int y = step; y < getHeight(); y += step) {
                canvas.drawLine(0, y, getWidth(), y, grid);
            }
            canvas.drawRoundRect(0.5f, 0.5f, getWidth() - 0.5f, getHeight() - 0.5f, r, r, border);
        }
    }
}

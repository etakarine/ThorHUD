package com.thorhud.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/**
 * 1-tap Quick Settings tile for toggling ThorHUD from anywhere.
 */
public class HudTileService extends TileService {

    public static void requestUpdate(Context ctx) {
        try {
            TileService.requestListeningState(
                    ctx.getApplicationContext(),
                    new ComponentName(ctx.getApplicationContext(), HudTileService.class));
        } catch (Throwable ignored) {}
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        syncTile(HudOverlayService.isRunning);
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant overlay permission in ThorHUD first", Toast.LENGTH_SHORT).show();
            Intent open = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivityAndCollapse(open);
            return;
        }
        if (HudOverlayService.isRunning) {
            HudOverlayService.stop(this);
            syncTile(false);
        } else {
            HudOverlayService.start(this);
            syncTile(true);
        }
    }

    private void syncTile(boolean active) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(getString(R.string.tile_label));
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_qs_tile));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.setSubtitle(getString(active ? R.string.tile_active : R.string.tile_inactive));
        }
        tile.updateTile();
    }
}

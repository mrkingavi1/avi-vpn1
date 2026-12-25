package com.example.netshare;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class ShareTile extends TileService {
    @Override
    public void onStartListening() { show(ShareService.sharing); }

    @Override
    public void onClick() {
        if (isLocked()) unlockAndRun(this::toggle); else toggle();
    }

    private void toggle() {
        if (ShareService.sharing) {
            startService(new Intent(this, ShareService.class).setAction("stop"));
            show(false);
        } else if (checkSelfPermission(MainActivity.sharePermission())
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            start(ShareService.class, "share");
        } else {
            open("share");
        }
    }

    private void start(Class<?> service, String action) {
        Intent i = new Intent(this, service);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            show(true);
        } catch (Exception e) {
            open(action);   // the phone refused a background start
        }
    }

    @SuppressWarnings("deprecation")
    private void open(String action) {
        MainActivity.pending = action;
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(i);
        }
    }

    private void show(boolean on) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}

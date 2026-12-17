package com.esp.pult;

import android.annotation.TargetApi;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Плитка быстрых настроек: тап — открыть приложение (оно само подключится). */
@TargetApi(Build.VERSION_CODES.N)
public class PultTileService extends TileService {
    @Override
    public void onStartListening() {
        Tile t = getQsTile();
        if (t != null) {
            t.setState(Tile.STATE_INACTIVE);
            t.setLabel(getString(R.string.app_name));
            t.updateTile();
        }
    }

    @Override
    public void onClick() {
        Intent i = new Intent(this, NativeV6Activity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(pi);
        else startActivityAndCollapse(i);
    }
}

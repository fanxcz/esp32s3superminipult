package com.esp.pult;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

public class PultWidget extends AppWidgetProvider {
    private static final String[] CMDS = {"click l", "click r", "press WIN+L", "panic"};
    private static final int[] IDS = {R.id.w_lmb, R.id.w_rmb, R.id.w_lock, R.id.w_panic};

    @Override public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) update(ctx, mgr, id);
    }

    private void update(Context ctx, AppWidgetManager mgr, int id) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_pult);
        for (int i = 0; i < IDS.length; i++) {
            Intent it = new Intent(ctx, MainActivity.class);
            it.setAction("com.esp.pult.CMD");
            it.putExtra("cmd", CMDS[i]);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, i, it,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            v.setOnClickPendingIntent(IDS[i], pi);
        }
        mgr.updateAppWidget(id, v);
    }

    public static void refresh(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, PultWidget.class));
        if (ids.length > 0) {
            Intent it = new Intent(ctx, PultWidget.class);
            it.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
            it.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
            ctx.sendBroadcast(it);
        }
    }
}

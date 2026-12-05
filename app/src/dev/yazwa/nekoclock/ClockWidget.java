package dev.yazwa.nekoclock;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

public class ClockWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        ClockService.start(context, ClockService.ACTION_REBUILD);
    }

    @Override
    public void onEnabled(Context context) {
        ClockService.start(context, ClockService.ACTION_REBUILD);
    }

    @Override
    public void onDisabled(Context context) {
        ClockService.start(context, ClockService.ACTION_REBUILD);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle newOptions) {
        ClockService.start(context, ClockService.ACTION_REBUILD);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        ClockService.start(context, ClockService.ACTION_REBUILD);
    }
}

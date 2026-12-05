package dev.yazwa.nekoclock;

import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/** Lets the widget be pinned to the home screen without opening the app (adb tooling). */
public class PinReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(context);
            boolean ok = false;
            if (Build.VERSION.SDK_INT >= 26 && m.isRequestPinAppWidgetSupported()) {
                ok = m.requestPinAppWidget(new ComponentName(context, ClockWidget.class), null, null);
            }
            Log.i(ClockService.TAG, "pin requested, result=" + ok);
        } catch (Throwable t) {
            Log.w(ClockService.TAG, "pin request failed", t);
        }
    }
}

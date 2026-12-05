package dev.yazwa.nekoclock;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

/**
 * Keeps the animation alive: after boot, after an app update and as a periodic watchdog.
 * A foreground service cannot be started from a plain widget update broadcast, but boot
 * and package-replace broadcasts are allowed.
 */
public class ReviveReceiver extends BroadcastReceiver {
    static final String ACTION_WATCHDOG = "dev.yazwa.nekoclock.WATCHDOG";
    private static final long INTERVAL_MS = 15L * 60L * 1000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        Log.i(ClockService.TAG, "revive: " + (intent == null ? "null" : intent.getAction()));
        AppWidgetManager m = AppWidgetManager.getInstance(context);
        if (m.getAppWidgetIds(new ComponentName(context, ClockWidget.class)).length == 0) {
            ReviveReceiver.cancel(context);
            return;
        }
        // Arm the regular watchdog first: a failed background start schedules a 60 s retry
        // of its own, and that retry must not be overwritten by the 15 min interval.
        schedule(context, INTERVAL_MS);
        ClockService.start(context, ClockService.ACTION_REBUILD);
    }

    static void schedule(Context c, long delayMs) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, ReviveReceiver.class);
            i.setAction(ACTION_WATCHDOG);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getBroadcast(c, 21, i, flags);
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + delayMs, pi);
        } catch (Throwable t) {
            Log.w(ClockService.TAG, "watchdog schedule failed", t);
        }
    }

    static void cancel(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, ReviveReceiver.class);
            i.setAction(ACTION_WATCHDOG);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            am.cancel(PendingIntent.getBroadcast(c, 21, i, flags));
        } catch (Throwable ignored) {
        }
    }
}

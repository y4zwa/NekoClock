package dev.yazwa.nekoclock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseArray;
import android.view.View;
import android.widget.RemoteViews;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Locale;

/**
 * Animated clock widget: every frame is composited here and pushed into the widget as a
 * plain bitmap, because RemoteViews cannot play animated images or be animated by us.
 * Each widget instance keeps its own scale and last pushed frame, so two widgets of
 * different sizes on one launcher both look right.
 */
public class ClockService extends Service {
    static final String TAG = "NekoClock";
    static final String ACTION_START = "dev.yazwa.nekoclock.action.START";
    static final String ACTION_REBUILD = "dev.yazwa.nekoclock.action.REBUILD";

    private static final long TICK_MS = 80L;
    /** Static sprite themes only need a cheap once-a-second check for minute/second changes. */
    private static final long STATIC_TICK_MS = 1000L;
    private static final int NOTIF_ID = 41;
    private static final String CHANNEL = "clock";
    private static final int MAX_AUTO_SCALE = 6;
    /**
     * RemoteViews bitmaps are copied into a single Binder transaction (~1 MB), so a full
     * clock of six digits at 3x+ can exceed it and silently fail to update (the widget
     * freezes or looks empty). Keep every push below this budget; extra digits go out on
     * the following 80 ms ticks.
     */
    private static final int UPDATE_BUDGET = 400 * 1024;

    private static final int[] IDS = {R.id.d0, R.id.d1, R.id.d2, R.id.d3, R.id.d4, R.id.d5};

    private final SparseArray<WidgetState> states = new SparseArray<>();
    private Handler handler;
    private boolean interactive = true;
    private boolean rebuild = true;
    private BroadcastReceiver screenReceiver;

    /** Everything a single widget instance needs to know between ticks. */
    private static final class WidgetState {
        int scale = 1;
        int shownLen = -1;
        boolean shownColon = true;
        boolean published = false;
        final int[] lastDigit = {-1, -1, -1, -1, -1, -1};
        final int[] lastFrame = {-1, -1, -1, -1, -1, -1};
        final Bitmap[] bitmaps = new Bitmap[IDS.length];
        final Canvas[] canvases = new Canvas[IDS.length];

        void forgetFrames() {
            Arrays.fill(lastDigit, -1);
            Arrays.fill(lastFrame, -1);
        }
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            try {
                step();
            } catch (Throwable t) {
                Log.w(TAG, "tick failed", t);
            }
            if (handler != null && interactive) handler.postDelayed(this, tickDelay());
        }
    };

    private long tickDelay() {
        return (Prefs.anim(this) && Sprites.isAnimated()) ? TICK_MS : STATIC_TICK_MS;
    }

    /** Stops a service that was kept alive while the user is about to pin the widget. */
    private final Runnable stopIfEmpty = new Runnable() {
        @Override
        public void run() {
            AppWidgetManager m = AppWidgetManager.getInstance(ClockService.this);
            int n = m.getAppWidgetIds(new ComponentName(ClockService.this, ClockWidget.class)).length;
            if (n == 0) {
                states.clear();
                ReviveReceiver.cancel(ClockService.this);
                stopSelf();
            }
        }
    };

    static void start(Context c, String action) {
        Intent i = new Intent(c, ClockService.class);
        if (action != null) i.setAction(action);
        try {
            c.startForegroundService(i);
        } catch (Throwable t) {
            Log.w(TAG, "startForegroundService failed", t);
            try {
                c.startService(i);
            } catch (Throwable t2) {
                Log.w(TAG, "startService failed", t2);
            }
            // background start is not allowed: retry later via the watchdog alarm
            ReviveReceiver.schedule(c, 60L * 1000L);
        }
    }

    @Override
    protected void attachBaseContext(Context base) {
        String lang = Prefs.lang(base);
        if (!lang.isEmpty()) {
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            cfg.setLocale(new Locale(lang));
            base = base.createConfigurationContext(cfg);
        }
        super.attachBaseContext(base);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        Sprites.load(this);
        startForegroundCompat();

        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String a = intent.getAction();
                if (Intent.ACTION_SCREEN_ON.equals(a) || Intent.ACTION_USER_PRESENT.equals(a)) {
                    interactive = true;
                    resume();
                } else if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                    interactive = false;
                    pause();
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenReceiver, f);

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        interactive = pm == null || pm.isInteractive();
        Log.i(TAG, "service created, interactive=" + interactive);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        int widgetCount = mgr.getAppWidgetIds(new ComponentName(this, ClockWidget.class)).length;
        if (widgetCount == 0) {
            if (action == null) {
                // Started from the settings screen: the user is probably one tap away from
                // pinning the widget, and Android 12+ forbids a background FGS start from
                // the widget-update broadcast. Linger in the foreground for a few minutes
                // so that broadcast lands in an already running service.
                startForegroundCompat();
                handler.removeCallbacks(stopIfEmpty);
                handler.postDelayed(stopIfEmpty, 3L * 60L * 1000L);
                return START_NOT_STICKY;
            }
            states.clear();
            ReviveReceiver.cancel(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        handler.removeCallbacks(stopIfEmpty);
        startForegroundCompat();
        ReviveReceiver.schedule(this, 15L * 60L * 1000L);
        if (ACTION_REBUILD.equals(action) || ACTION_START.equals(action)) rebuild = true;
        if (interactive) resume();
        return START_STICKY;
    }

    private void pause() {
        if (handler != null) handler.removeCallbacks(ticker);
    }

    private void resume() {
        if (handler == null) return;
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    private WidgetState state(int id) {
        WidgetState st = states.get(id);
        if (st == null) {
            st = new WidgetState();
            states.put(id, st);
        }
        return st;
    }

    private void step() {
        AppWidgetManager m = AppWidgetManager.getInstance(this);
        int[] ids = m.getAppWidgetIds(new ComponentName(this, ClockWidget.class));
        if (ids.length == 0) {
            states.clear();
            return;
        }
        Sprites.load(this, Prefs.theme(this));

        Calendar cal = Calendar.getInstance();
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);
        if (Prefs.amPm(this)) {
            hour = hour % 12;
            if (hour == 0) hour = 12;
        }
        String digits = String.format(Locale.US, "%02d%02d", hour, minute);
        boolean colon = Prefs.colon(this);
        boolean anim = Prefs.anim(this) && Sprites.isAnimated();
        int speed = Prefs.speed(this);
        long el = SystemClock.elapsedRealtime();

        for (int id : ids) {
            WidgetState st = state(id);
            boolean full = rebuild || st.shownLen != digits.length() || st.shownColon != colon;
            if (full) {
                st.shownLen = digits.length();
                st.shownColon = colon;
                st.forgetFrames();
                applyScale(m, id, digits.length(), colon, st);
                if (st.published) {
                    // Keep the current bitmaps on screen; only chrome (visibility,
                    // colons, click) changes. Digits are refreshed right below.
                    m.partiallyUpdateAppWidget(id, chrome(digits, colon, st.scale));
                } else {
                    // First ever update for this widget: publish the layout once.
                    m.updateAppWidget(id, chrome(digits, colon, st.scale));
                    st.published = true;
                }
            }

            // Push changed digits in transactions that fit the Binder budget. On a
            // rebuild all slots are dirty, so the clock is complete before this tick ends.
            int perUpdate = Math.max(1, UPDATE_BUDGET / Math.max(1, digitBytes(st.scale)));
            RemoteViews partial = new RemoteViews(getPackageName(), R.layout.widget);
            int inBatch = 0;
            for (int i = 0; i < digits.length() && i < IDS.length; i++) {
                int d = digits.charAt(i) - '0';
                int f = anim ? Sprites.frameAt(d, el, speed) : 0;
                if (d == st.lastDigit[i] && f == st.lastFrame[i]) continue;
                Bitmap bmp = digitBitmap(st, i, d, f);
                if (bmp == null) continue;
                st.lastDigit[i] = d;
                st.lastFrame[i] = f;
                partial.setImageViewBitmap(IDS[i], bmp);
                if (++inBatch >= perUpdate) {
                    m.partiallyUpdateAppWidget(id, partial);
                    partial = new RemoteViews(getPackageName(), R.layout.widget);
                    inBatch = 0;
                }
            }
            if (inBatch > 0) m.partiallyUpdateAppWidget(id, partial);
        }
        rebuild = false;
        pruneStates(ids);
    }

    private void pruneStates(int[] ids) {
        for (int i = states.size() - 1; i >= 0; i--) {
            int id = states.keyAt(i);
            boolean alive = false;
            for (int candidate : ids) {
                if (candidate == id) {
                    alive = true;
                    break;
                }
            }
            if (!alive) states.removeAt(i);
        }
    }

    private void applyScale(AppWidgetManager m, int id, int digits, boolean colon, WidgetState st) {
        int wDp = 180;
        int hDp = 70;
        Bundle o = m.getAppWidgetOptions(id);
        if (o != null) {
            int w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0);
            if (w <= 0) w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
            int h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
            if (h <= 0) h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
            if (w > 0) wDp = w;
            if (h > 0) hDp = h;
        }
        float dens = getResources().getDisplayMetrics().density;
        int nativeWidth = digits * Sprites.W + (colon ? Sprites.COLON_W * (digits > 4 ? 2 : 1) : 0);
        int auto = Math.min((int) (wDp * dens) / Math.max(1, nativeWidth),
                (int) (hDp * dens) / Sprites.H);
        // A fixed scale is an upper bound: never let the clock overflow the cell
        // (that looked like the last digit being cut off).
        int fit = Math.max(1, Math.min(auto, MAX_AUTO_SCALE));
        int fixed = Prefs.scale(this);
        int s = fixed > 0 ? Math.min(fixed, fit) : fit;
        if (s != st.scale) {
            st.scale = s;
            Arrays.fill(st.bitmaps, null);
            Arrays.fill(st.canvases, null);
        }
        Log.i(TAG, "widget " + id + " " + wDp + "x" + hDp + "dp -> scale " + st.scale
                + " (fit " + fit + ", fixed " + fixed + "), digits " + digits);
    }

    /** Reuses one bitmap per digit slot instead of caching every scaled frame. */
    private Bitmap digitBitmap(WidgetState st, int slot, int digit, int frame) {
        int w = Sprites.W * st.scale;
        int h = Sprites.H * st.scale;
        if (st.bitmaps[slot] == null
                || st.bitmaps[slot].getWidth() != w
                || st.bitmaps[slot].getHeight() != h) {
            st.bitmaps[slot] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            st.canvases[slot] = new Canvas(st.bitmaps[slot]);
        }
        Canvas canvas = st.canvases[slot];
        canvas.drawColor(0, PorterDuff.Mode.CLEAR);
        Sprites.draw(canvas, digit, frame, st.scale, 0, 0);
        return st.bitmaps[slot];
    }

    private int digitBytes(int scale) {
        return Sprites.W * scale * Sprites.H * scale * 4;
    }

    /** Layout-only RemoteViews shared by the first update and later rebuilds. */
    private RemoteViews chrome(String digits, boolean colon, int scale) {
        RemoteViews rv = new RemoteViews(getPackageName(), R.layout.widget);
        for (int i = 0; i < IDS.length; i++) {
            rv.setViewVisibility(IDS[i], i < digits.length() ? View.VISIBLE : View.GONE);
        }
        rv.setViewVisibility(R.id.sep1, colon ? View.VISIBLE : View.GONE);
        rv.setViewVisibility(R.id.sep2, colon && digits.length() > 4 ? View.VISIBLE : View.GONE);
        Bitmap c = Sprites.colon(scale);
        if (c != null) {
            rv.setImageViewBitmap(R.id.sep1, c);
            rv.setImageViewBitmap(R.id.sep2, c);
        }
        rv.setOnClickPendingIntent(R.id.root, openPendingIntent(this));
        return rv;
    }

    private static PendingIntent openPendingIntent(Context c) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(c, 11, i, flags);
    }

    private void startForegroundCompat() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.notif_channel),
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notif_text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(Notification.PRIORITY_MIN)
                .setContentIntent(openPendingIntent(this));
        startForeground(NOTIF_ID, b.build());
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "service destroyed");
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (screenReceiver != null) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Throwable ignored) {
            }
            screenReceiver = null;
        }
        states.clear();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

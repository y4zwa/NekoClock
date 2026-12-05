package dev.yazwa.nekoclock;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    private static final String NAME = "nekoclock";

    private Prefs() {
    }

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    /** 0 = auto (fit to widget), 1..6 = fixed pixel scale */
    static int scale(Context c) {
        return sp(c).getInt("scale", 0);
    }

    static void scale(Context c, int v) {
        sp(c).edit().putInt("scale", v).apply();
    }

    static boolean anim(Context c) {
        return sp(c).getBoolean("anim", true);
    }

    static void anim(Context c, boolean v) {
        sp(c).edit().putBoolean("anim", v).apply();
    }

    static boolean seconds(Context c) {
        return sp(c).getBoolean("seconds", false);
    }

    static void seconds(Context c, boolean v) {
        sp(c).edit().putBoolean("seconds", v).apply();
    }

    static boolean colon(Context c) {
        return sp(c).getBoolean("colon", true);
    }

    static void colon(Context c, boolean v) {
        sp(c).edit().putBoolean("colon", v).apply();
    }

    /** Animation speed in percent of the original GIF timing: 50..300. */
    static int speed(Context c) {
        return sp(c).getInt("speed", 75);
    }

    static void speed(Context c, int v) {
        sp(c).edit().putInt("speed", v).apply();
    }

    /** App language override: "" = system, "en" or "ru". Used below Android 13. */
    static String lang(Context c) {
        return sp(c).getString("lang", "");
    }

    static void lang(Context c, String v) {
        sp(c).edit().putString("lang", v == null ? "" : v).apply();
    }

    /** Keep the foreground-service notification hidden (needs POST_NOTIFICATIONS denied). */
    static boolean hideNotif(Context c) {
        return sp(c).getBoolean("hide_notif", true);
    }

    static void hideNotif(Context c, boolean v) {
        sp(c).edit().putBoolean("hide_notif", v).apply();
    }
}

package dev.yazwa.nekoclock;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pixel sprites: one theme at a time, several frames each, delays from the original GIFs. */
final class Sprites {
    static final String[] THEME_IDS = {
            "rule34", "naked", "green", "summer", "pink", "blue", "purple"
    };

    static int W = 45;
    static int H = 100;
    static int COLON_W = 9;

    private static final Map<Integer, int[]> STARTS = new HashMap<>();
    private static final Map<Integer, Integer> TOTALS = new HashMap<>();
    private static final Map<Integer, List<Bitmap>> FRAMES = new HashMap<>();
    private static final Map<Integer, Bitmap> COLONS = new HashMap<>();
    private static String loadedTheme = null;
    private static boolean animated = false;

    private Sprites() {
    }

    static synchronized boolean load(Context c) {
        return load(c, Prefs.theme(c));
    }

    static synchronized boolean load(Context c, String theme) {
        if (theme == null || theme.isEmpty()) theme = "rule34";
        if (theme.equals(loadedTheme) && !FRAMES.isEmpty()) return true;
        STARTS.clear();
        TOTALS.clear();
        FRAMES.clear();
        COLONS.clear();
        loadedTheme = null;
        animated = false;
        try {
            InputStream in = c.getAssets().open("digits/" + theme + "/meta.txt");
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            boolean sized = false;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                String[] p = line.split("\\s+");
                if (p.length < 3) continue;
                int digit = Integer.parseInt(p[0]);
                int n = Integer.parseInt(p[1]);
                if (n > 1) animated = true;
                int[] starts = new int[n];
                int acc = 0;
                for (int i = 0; i < n; i++) {
                    starts[i] = acc;
                    acc += Integer.parseInt(p[2 + i]);
                }
                STARTS.put(digit, starts);
                TOTALS.put(digit, acc);
                List<Bitmap> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    InputStream fi = c.getAssets().open("digits/" + theme + "/" + digit + "_" + i + ".png");
                    Bitmap b = BitmapFactory.decodeStream(fi);
                    fi.close();
                    if (b == null) throw new IllegalStateException("bad frame " + digit + "/" + i);
                    if (!sized) {
                        W = b.getWidth();
                        H = b.getHeight();
                        COLON_W = Math.max(1, Math.round(9f * H / 100f));
                        sized = true;
                    }
                    list.add(b);
                }
                FRAMES.put(digit, list);
            }
            br.close();
            if (FRAMES.isEmpty()) throw new IllegalStateException("empty theme " + theme);
            loadedTheme = theme;
            return true;
        } catch (Exception e) {
            Log.w(ClockService.TAG, "sprites load failed: " + theme, e);
            if (!"rule34".equals(theme)) {
                return load(c, "rule34");
            }
            return false;
        }
    }

    /** True when the loaded theme has multi-frame digits (currently only rule34). */
    static boolean isAnimated() {
        return animated;
    }

    static int frameAt(int digit, long elapsedMs, int speedPercent) {
        int[] starts = STARTS.get(digit);
        Integer total = TOTALS.get(digit);
        if (starts == null || total == null || total <= 0) return 0;
        if (speedPercent <= 0) speedPercent = 100;
        long scaled = elapsedMs * speedPercent / 100L;
        int t = (int) (scaled % total);
        for (int i = starts.length - 1; i >= 0; i--) {
            if (t >= starts[i]) return i;
        }
        return 0;
    }

    /** Source frame, native theme size. */
    static Bitmap src(int digit, int frame) {
        List<Bitmap> list = FRAMES.get(digit);
        if (list == null || list.isEmpty()) return null;
        return list.get(Math.min(frame, list.size() - 1));
    }

    private static final Paint NO_FILTER = new Paint();

    static {
        NO_FILTER.setFilterBitmap(false);
        NO_FILTER.setAntiAlias(false);
    }

    /** Draws a source frame scaled by an integer factor without smoothing. */
    static void draw(Canvas canvas, int digit, int frame, int scale, float left, float top) {
        Bitmap b = src(digit, frame);
        if (b == null) return;
        canvas.drawBitmap(b, null,
                new RectF(left, top, left + W * scale, top + H * scale), NO_FILTER);
    }

    /** Two small squares, vertically centered on the clock cards. */
    static Bitmap colon(int scale) {
        Bitmap b = COLONS.get(scale);
        if (b != null) return b;
        Bitmap full = Bitmap.createBitmap(COLON_W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(full);
        Paint p = new Paint();
        p.setColor(Color.WHITE);
        p.setAntiAlias(false);
        float k = H / 100f;
        int sq = Math.max(1, Math.round(5f * k));
        int gap = Math.max(1, Math.round(4f * k));
        int left = Math.max(0, Math.round(2f * k));
        int right = Math.min(COLON_W, left + sq);
        int top = Math.round(H / 2f - sq - gap / 2f);
        int bottom = top + sq + gap;
        cv.drawRect(left, top, right, top + sq, p);
        cv.drawRect(left, bottom, right, bottom + sq, p);
        if (scale <= 1) {
            COLONS.put(scale, full);
            return full;
        }
        Bitmap s = Bitmap.createScaledBitmap(full, COLON_W * scale, H * scale, false);
        COLONS.put(scale, s);
        return s;
    }
}

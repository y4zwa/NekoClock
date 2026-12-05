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

/** Pixel sprites: 45x100, several frames each, delays taken from the original GIFs. */
final class Sprites {
    static final int W = 45;
    static final int H = 100;
    static final int COLON_W = 9;

    private static final Map<Integer, int[]> STARTS = new HashMap<>();
    private static final Map<Integer, Integer> TOTALS = new HashMap<>();
    private static final Map<Integer, List<Bitmap>> FRAMES = new HashMap<>();
    private static final Map<Integer, Bitmap> COLONS = new HashMap<>();
    private static boolean loaded = false;

    private Sprites() {
    }

    static synchronized boolean load(Context c) {
        if (loaded) return true;
        try {
            InputStream in = c.getAssets().open("digits/rule34/meta.txt");
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                String[] p = line.split("\\s+");
                if (p.length < 3) continue;
                int digit = Integer.parseInt(p[0]);
                int n = Integer.parseInt(p[1]);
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
                    InputStream fi = c.getAssets().open("digits/rule34/" + digit + "_" + i + ".png");
                    Bitmap b = BitmapFactory.decodeStream(fi);
                    fi.close();
                    if (b == null) throw new IllegalStateException("bad frame " + digit + "/" + i);
                    list.add(b);
                }
                FRAMES.put(digit, list);
            }
            br.close();
            loaded = true;
        } catch (Exception e) {
            Log.w(ClockService.TAG, "sprites load failed", e);
        }
        return loaded;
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

    /** Source frame, native 45x100. */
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
        cv.drawRect(2, 43, 7, 48, p);
        cv.drawRect(2, 52, 7, 57, p);
        if (scale <= 1) {
            COLONS.put(scale, full);
            return full;
        }
        Bitmap s = Bitmap.createScaledBitmap(full, COLON_W * scale, H * scale, false);
        COLONS.put(scale, s);
        return s;
    }
}

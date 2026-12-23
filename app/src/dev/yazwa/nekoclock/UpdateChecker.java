package dev.yazwa.nekoclock;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Lightweight GitHub Releases check: one request, cached for 6 hours. */
final class UpdateChecker {
    interface Listener {
        void onResult(String latestVersion, String releaseUrl);
    }

    private static final String API_URL =
            "https://api.github.com/repos/y4zwa/NekoClock/releases/latest";
    private static final long CACHE_MS = 6L * 60L * 60L * 1000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static String cachedVersion;
    private static String cachedUrl;
    private static long cachedAt;
    private static boolean checking;

    private UpdateChecker() {
    }

    static void check(Context context, Listener listener) {
        String version;
        String url;
        synchronized (UpdateChecker.class) {
            if (cachedVersion != null && System.currentTimeMillis() - cachedAt < CACHE_MS) {
                version = cachedVersion;
                url = cachedUrl;
            } else {
                version = null;
                url = null;
            }
        }
        if (version != null) {
            final String v = version;
            final String u = url;
            MAIN.post(() -> listener.onResult(v, u));
            return;
        }
        synchronized (UpdateChecker.class) {
            if (checking) return;
            checking = true;
        }
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            String fetchedVersion = null;
            String fetchedUrl = null;
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(API_URL).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "NekoClock");
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_OK) {
                    String body = readAll(conn.getInputStream());
                    JSONObject json = new JSONObject(body);
                    String tag = json.optString("tag_name", "").trim();
                    if (!tag.isEmpty()) {
                        fetchedVersion = tag;
                        String html = json.optString("html_url", "").trim();
                        fetchedUrl = html.isEmpty()
                                ? "https://github.com/y4zwa/NekoClock/releases/latest" : html;
                    }
                }
                conn.disconnect();
            } catch (Throwable ignored) {
                // Offline or GitHub unavailable: stay silent.
            }
            synchronized (UpdateChecker.class) {
                checking = false;
                if (fetchedVersion != null) {
                    cachedVersion = fetchedVersion;
                    cachedUrl = fetchedUrl;
                    cachedAt = System.currentTimeMillis();
                }
            }
            if (fetchedVersion != null) {
                final String v = fetchedVersion;
                final String u = fetchedUrl;
                MAIN.post(() -> listener.onResult(v, u));
            }
        }, "nekoclock-update-check").start();
    }

    private static String readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } finally {
            in.close();
        }
    }

    static boolean isNewer(String remote, String current) {
        int[] r = parse(remote);
        int[] c = parse(current);
        for (int i = 0; i < 3; i++) {
            if (r[i] != c[i]) return r[i] > c[i];
        }
        return false;
    }

    private static int[] parse(String s) {
        int[] out = {0, 0, 0};
        if (s == null) return out;
        s = s.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int cut = s.indexOf('-');
        if (cut >= 0) s = s.substring(0, cut);
        cut = s.indexOf('+');
        if (cut >= 0) s = s.substring(0, cut);
        String[] parts = s.split("\\.");
        for (int i = 0; i < 3 && i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9].*$", ""));
            } catch (Throwable ignored) {
                out[i] = 0;
            }
        }
        return out;
    }
}

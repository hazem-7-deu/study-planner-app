package com.hazem7deu.studyplanner;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * One anonymous install count, sent once per install.
 *
 * The device is identified by a salted SHA-256 of the Android ID. The hash is kept on the device
 * and never leaves it: the ping itself carries no identifier, no name, no account and no location,
 * it only increments a public counter. A failed ping is retried on a later launch and marked done
 * after the first success, so one install counts once. Nothing here ever blocks the app.
 */
final class InstallPing {

    private static final String COUNTER = "https://abacus.jasoncameron.dev/hit/hazem-studyplanner/app";
    private static final String DAILY = "https://abacus.jasoncameron.dev/hit/hazem-studyplanner/daily";
    private static final String SALT = "study-planner-install-v1:";
    private static final String PREFS = "install_ping";

    private InstallPing() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean allowed(Context c) { return prefs(c).getBoolean("allowed", true); }

    static void setAllowed(Context c, boolean on) {
        prefs(c).edit().putBoolean("allowed", on).apply();
        if (on) maybeSend(c);
    }

    /** The salted hash of the device's own id, kept on the device and never transmitted. */
    static String deviceHash(Context c) {
        String id;
        try {
            id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        } catch (Exception e) {
            id = null;
        }
        if (id == null) id = "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((SALT + id).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < d.length; i++) {
                String h = Integer.toHexString(d[i] & 0xFF);
                if (h.length() == 1) sb.append('0');
                sb.append(h);
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** One hit per calendar day, the first time the app is opened that day: daily active devices. */
    static void maybeDaily(final Context c) {
        final SharedPreferences p = prefs(c);
        if (!p.getBoolean("allowed", true)) return;
        final String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
        if (today.equals(p.getString("lastDay", ""))) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(DAILY).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestProperty("User-Agent", "study-planner-app");
                    if (conn.getResponseCode() == 200) {
                        InputStream in = conn.getInputStream();
                        byte[] buf = new byte[256];
                        while (in.read(buf) > 0) { /* drain */ }
                        in.close();
                        p.edit().putString("lastDay", today).apply();
                    }
                } catch (Exception ignored) {
                    // offline: silent, tried again the next time the app opens that day
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    static void maybeSend(final Context c) {
        final SharedPreferences p = prefs(c);
        if (p.getBoolean("sent", false)) return;
        if (!p.getBoolean("allowed", true)) return;
        final String hash = deviceHash(c);
        if (hash.length() == 0) return;
        if (hash.length() > 0 && !p.contains("hash")) p.edit().putString("hash", hash).apply();

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(COUNTER).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestProperty("User-Agent", "study-planner-app");
                    int code = conn.getResponseCode();
                    if (code == 200) {
                        InputStream in = conn.getInputStream();
                        byte[] buf = new byte[256];
                        while (in.read(buf) > 0) { /* drain, the body carries nothing we keep */ }
                        in.close();
                        p.edit().putBoolean("sent", true).apply();
                    }
                } catch (Exception ignored) {
                    // offline or unreachable: silent, tried again on a later launch
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }
}

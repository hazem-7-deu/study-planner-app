package com.hazem7deu.studyplanner;

import android.app.Activity;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Quiet update check against the app's own GitHub releases.
 *
 * Runs off the UI thread on launch, reports a newer version to the page through
 * window.__updateAvailable(version, url) and stays completely silent on any failure: offline,
 * rate-limited, malformed answer, no releases at all.
 */
final class Updates {

    private static final String LATEST = "https://api.github.com/repos/hazem7-deu/study-planner-app/releases/latest";

    /** The last answer from the server, kept so the page can pull it whenever it is ready. */
    private static volatile String pendingVersion = "";
    private static volatile String pendingUrl = "";
    /** What the last check actually did, so a silent failure can be read on the phone itself. */
    private static volatile String lastStatus = "";

    static String statusText() { return lastStatus; }

    private static void note(String s) { lastStatus = s; }

    private Updates() {}

    static String pendingJson() {
        if (pendingVersion.length() == 0 || pendingUrl.length() == 0) return "";
        try {
            JSONObject o = new JSONObject();
            o.put("version", pendingVersion);
            o.put("url", pendingUrl);
            return o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Hand the notice to the page; safe to call repeatedly, the page ignores a repeat. */
    static void deliver(WebView web) {
        if (web == null) return;
        String v = pendingVersion, u = pendingUrl;
        if (v.length() == 0 || u.length() == 0) return;
        String js = "window.__updateAvailable&&window.__updateAvailable("
                + JSONObject.quote(v) + "," + JSONObject.quote(u) + ")";
        try {
            web.evaluateJavascript(js, null);
        } catch (Exception ignored) {
        }
    }

    static void check(final Activity activity, final WebView web, final String current) {
        if (web == null) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = null;
                    String tag = "";
                    try {
                        HttpURLConnection conn = (HttpURLConnection) new URL(LATEST).openConnection();
                        conn.setConnectTimeout(8000);
                        conn.setReadTimeout(8000);
                        conn.setRequestProperty("Accept", "application/vnd.github+json");
                        conn.setRequestProperty("User-Agent", "study-planner-app");
                        int code = conn.getResponseCode();
                        if (code != 200) { note("api:" + code); return; }
                        InputStream in = conn.getInputStream();
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        in.close();
                        o = new JSONObject(new String(out.toByteArray(), "UTF-8"));
                        tag = o.optString("tag_name", "").trim();
                    } catch (Exception e) {
                        note("net:" + e.getClass().getSimpleName());
                        return;
                    }
                    if (tag.startsWith("v") || tag.startsWith("V")) tag = tag.substring(1);
                    if (tag.length() == 0) { note("api:notag"); return; }
                    if (compare(tag, current) <= 0) { note("same:" + current); return; }
                    String url = o.optString("html_url", "");
                    JSONArray assets = o.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.getJSONObject(i);
                            if ("study-planner.apk".equals(a.optString("name"))) {
                                url = a.optString("browser_download_url", url);
                                break;
                            }
                        }
                    }
                    if (!url.startsWith("https://github.com/hazem-7-deu/study-planner-app/releases/")) return;
                    final String fv = tag, fu = url;
                    pendingVersion = fv;
                    pendingUrl = fu;
                    note("newer:" + fv);
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            deliver(web);
                        }
                    });
                } catch (Exception e) {
                    // offline or unreachable: stay silent for the student, but record it
                    note("err:" + e.getClass().getSimpleName());
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    static int compare(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int p = i < x.length ? num(x[i]) : 0;
            int q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }
}

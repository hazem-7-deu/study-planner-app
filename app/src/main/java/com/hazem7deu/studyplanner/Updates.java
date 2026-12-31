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

    private Updates() {}

    static void check(final Activity activity, final WebView web, final String current) {
        if (web == null) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    HttpURLConnection conn = (HttpURLConnection) new URL(LATEST).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestProperty("Accept", "application/vnd.github+json");
                    conn.setRequestProperty("User-Agent", "study-planner-app");
                    if (conn.getResponseCode() != 200) return;
                    InputStream in = conn.getInputStream();
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    in.close();
                    JSONObject o = new JSONObject(new String(out.toByteArray(), "UTF-8"));
                    String tag = o.optString("tag_name", "").trim();
                    if (tag.startsWith("v") || tag.startsWith("V")) tag = tag.substring(1);
                    if (tag.length() == 0) return;
                    if (compare(tag, current) <= 0) return;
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
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (web == null) return;
                            String js = "window.__updateAvailable&&window.__updateAvailable("
                                    + JSONObject.quote(fv) + "," + JSONObject.quote(fu) + ")";
                            web.evaluateJavascript(js, null);
                        }
                    });
                } catch (Exception ignored) {
                    // offline or unreachable: stay silent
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

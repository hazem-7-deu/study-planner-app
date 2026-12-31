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
 * Two routes, tried in this order:
 *   1. the stable download link. GitHub answers it with a redirect to the newest release, and the
 *      version sits in that redirect's path. One plain HTTPS request, no API, no rate limit, and
 *      it cannot 404 while any release exists because the link is the file itself.
 *   2. the releases API, as a fallback if the redirect does not name a version.
 *
 * The answer is handed to the page through window.__updateAvailable(version, url) and kept in
 * pendingJson() so the page can pull it whenever it is ready. Nothing is shown when the installed
 * version is the newest one, and nothing is shown at all when the phone is offline.
 */
final class Updates {

    private static final String BASE = "https://github.com/hazem-7-deu/study-planner-app/releases/";
    private static final String STABLE = BASE + "latest/download/study-planner.apk";
    private static final String LATEST = "https://api.github.com/repos/hazem-7-deu/study-planner-app/releases/latest";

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
        final WebView target = web;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String firstFail = "";
                try {
                    String[] hit = fromRedirect();
                    if (hit != null) { apply(activity, target, current, hit[0], hit[1]); return; }
                    firstFail = "api:404@stable";
                } catch (Exception e) {
                    firstFail = "net:" + e.getClass().getSimpleName() + "@stable";
                }
                try {
                    String[] hit = fromApi();
                    if (hit != null) { apply(activity, target, current, hit[0], hit[1]); return; }
                    note("api:404@api");
                } catch (Exception e) {
                    note(firstFail.length() > 0 ? firstFail : "net:" + e.getClass().getSimpleName() + "@api");
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void apply(final Activity activity, final WebView web, String current,
                              final String ver, final String url) {
        if (compare(ver, current) <= 0) {
            note("same:" + current);
            return;
        }
        pendingVersion = ver;
        pendingUrl = url;
        note("newer:" + ver);
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                deliver(web);
            }
        });
    }

    /** Follow the stable download link's redirects and read the version out of the release path. */
    private static String[] fromRedirect() throws Exception {
        String url = STABLE;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestMethod("GET");
            c.setRequestProperty("Accept", "text/html,application/octet-stream");
            c.setRequestProperty("User-Agent", "study-planner-app");
            int code = c.getResponseCode();
            String loc = c.getHeaderField("Location");
            c.disconnect();
            if (loc == null || loc.length() == 0) return null;
            if (loc.startsWith("http://") || loc.startsWith("https://")) {
                url = loc;
            } else if (loc.startsWith("/")) {
                url = "https://github.com" + loc;
            } else {
                url = "https://github.com/" + loc;
            }
            String v = versionIn(url);
            if (v.length() > 0) {
                return new String[]{ v, BASE + "download/v" + v + "/study-planner.apk" };
            }
            if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) return null;
        }
        return null;
    }

    /** "…/releases/download/v2.9/study-planner.apk" → "2.9". */
    static String versionIn(String url) {
        int i = url.indexOf("/download/v");
        if (i < 0) return "";
        int j = i + "/download/v".length();
        int k = url.indexOf('/', j);
        String v = k > j ? url.substring(j, k) : url.substring(j);
        return v.matches("[0-9]+(\\.[0-9]+)*") ? v : "";
    }

    private static String[] fromApi() throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(LATEST).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "study-planner-app");
        int code = conn.getResponseCode();
        if (code != 200) return null;
        InputStream in = conn.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        JSONObject o = new JSONObject(new String(out.toByteArray(), "UTF-8"));
        String tag = o.optString("tag_name", "").trim();
        if (tag.startsWith("v") || tag.startsWith("V")) tag = tag.substring(1);
        if (tag.length() == 0) return null;
        String url = "";
        JSONArray assets = o.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                if ("study-planner.apk".equals(a.optString("name"))) {
                    url = a.optString("browser_download_url", "");
                    break;
                }
            }
        }
        if (url.length() == 0) url = BASE + "download/v" + tag + "/study-planner.apk";
        return new String[]{ tag, url };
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

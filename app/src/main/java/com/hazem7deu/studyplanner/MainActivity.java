package com.hazem7deu.studyplanner;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

import android.util.Base64;

import org.json.JSONObject;

import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewClientCompat;

/**
 * Thin shell around the offline study planner.
 *
 * The planner (one HTML page, its Arabic webfont and no other assets) lives in assets/app and is
 * served through WebViewAssetLoader on https://appassets.androidplatform.net/assets/app/index.html,
 * so the page keeps a normal https origin and its localStorage persists between launches.
 *
 * Everything the student types is stored in that localStorage: no account, no server, no network.
 * The manifest has no INTERNET permission at all.
 */
public class MainActivity extends Activity {

    public static final String APP_URL = "https://appassets.androidplatform.net/assets/app/index.html";
    private static final String STORE_FILE = "planner.json";
    private static final String BANK_FILE = "questions.json";

    private FrameLayout rootView;

    private WebView webView;
    private static final int REQ_PHOTO = 11;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final WebViewAssetLoader assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setTextZoom(100);
        webView.addJavascriptInterface(new Store(), "AndroidStore");
        webView.addJavascriptInterface(new NotifyBridge(), "AndroidNotify");
        webView.addJavascriptInterface(new AppBridge(), "AndroidApp");
        paintNight(systemDark());
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setWebViewClient(new WebViewClientCompat() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // the check may have finished before the page defined its hook: hand it over now
                Updates.deliver(view);
                injectStudyTab(view);
            }
        });

        if (!SignCheck.ok(this)) {
            showTamperScreen();
            return;
        }

        rootView = new FrameLayout(this);
        rootView.setBackgroundColor(0xFFF4F1FF);
        rootView.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(rootView);
        paintNight(systemDark());

        if (savedInstanceState == null) {
            webView.loadUrl(APP_URL);
        } else {
            webView.restoreState(savedInstanceState);
        }

        // Quiet check against the app's own releases; silent when offline.
        Updates.check(this, webView, versionName());
        // One anonymous install count, once per install, off the UI thread.
        InstallPing.maybeSend(this);
        InstallPing.maybeDaily(this);
    }

    /**
     * Durable copy of the planner state in the app's private files directory.
     *
     * localStorage alone is flushed to disk by Chromium on its own schedule, which can lose the
     * last thing the student typed if the app is killed. Every save also lands here, synchronously,
     * written to a temp file and renamed so a half-written file can never replace a good one.
     */
    public class Store {
        @JavascriptInterface
        public String load() {
            return StoreFile.read(MainActivity.this, STORE_FILE);
        }

        /**
         * Optional question bank. Nothing ships with questions: the page's built-in bank is empty,
         * so a fresh install has nothing to solve. A questions file in the app's private directory
         * (used by the instrumented test) takes over when it is there.
         */
        @JavascriptInterface
        public String loadBank() {
            return StoreFile.read(MainActivity.this, BANK_FILE);
        }

        @JavascriptInterface
        public void save(String json) {
            if (json == null) return;
            StoreFile.write(MainActivity.this, STORE_FILE, json);
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private boolean notificationsGranted() {
        if (Build.VERSION.SDK_INT < 33) return true;
        return checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
    }

    private void askForNotifications() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (notificationsGranted()) return;
        try {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
        } catch (Exception ignored) {
        }
    }

    /** The daily plan notification: the page reads and writes its state here. */
    public class NotifyBridge {
        @JavascriptInterface
        public String status() {
            JSONObject o = new JSONObject();
            try {
                o.put("enabled", Notify.enabled(MainActivity.this));
                o.put("hour", Notify.hour(MainActivity.this));
                o.put("minute", Notify.minute(MainActivity.this));
                o.put("granted", notificationsGranted());
            } catch (Exception ignored) {
            }
            return o.toString();
        }

        @JavascriptInterface
        public String configure(boolean enabled, int hour, int minute) {
            Notify.configure(MainActivity.this, enabled, hour, minute);
            if (enabled && !notificationsGranted()) askForNotifications();
            return status();
        }

        @JavascriptInterface
        public String ask() {
            askForNotifications();
            return status();
        }
    }

    /** Opening a link outside the WebView, used by the update notice. */
    private void showTamperScreen() {
        android.widget.TextView tv = new android.widget.TextView(this);
        tv.setText("النسخة دي مش النسخة الأصلية من التطبيق، فمش هتشتغل. نزّل النسخة الرسمية من صفحة التطبيق.");
        tv.setTextSize(17);
        tv.setGravity(android.view.Gravity.CENTER);
        tv.setPadding(60, 60, 60, 60);
        tv.setTextColor(0xFF1D1A2B);
        tv.setBackgroundColor(0xFFF4F1FF);
        setContentView(tv);
    }

    /** Only the app's own release downloads may be opened from the page. */
    private static boolean trusted(String url) {
        if (url == null) return false;
        if (!url.startsWith("https://")) return false;
        return url.startsWith("https://github.com/hazem-7-deu/study-planner-app/releases/");
    }

    private static final int REQ_EXPORT = 9001;
    private static final int REQ_IMPORT = 9002;
    private String pendingExport = null;

    /** A one-line message back to the page. */
    private void toastJs(final String msg) {
        if (webView == null) return;
        final String js = "window.__toast&&window.__toast(" + org.json.JSONObject.quote(msg) + ")";
        webView.post(new Runnable() {
            @Override
            public void run() {
                webView.evaluateJavascript(js, null);
            }
        });
    }

    /**
     * Adds the «مذاكرة» tab to the planner's own tab bar.
     *
     * The page is one static document, so the button is appended once and kept: it opens the
     * in-app gateway to the lesson platform. Nothing else about the planner changes.
     */
    private void injectStudyTab(WebView view) {
        final String js = "(function(){if(document.getElementById('tab-study'))return;"
                + "var inner=document.querySelector('.tabs .inner');if(!inner)return;"
                + "var b=document.createElement('button');b.className='tab';b.id='tab-study';b.type='button';"
                + "b.innerHTML='<span class=\"icwrap\"><svg viewBox=\"0 0 24 24\"><rect x=\"3\" y=\"5\" width=\"18\" height=\"14\" rx=\"3\"/><path d=\"M10 9.5v5l4.2-2.5z\"/></svg></span>مذاكرة';"
                + "b.onclick=function(){try{AndroidApp.openStudy();}catch(e){}};"
                + "inner.appendChild(b);})();";
        try {
            view.evaluateJavascript(js, null);
        } catch (Exception ignored) {
        }
    }

    public class AppBridge {
        /** Opens the in-app gateway to the lesson platform (the «مذاكرة» tab). */
        @JavascriptInterface
        public void openStudy() {
            try {
                startActivity(new Intent(MainActivity.this, EdnuvaActivity.class));
            } catch (Exception ignored) {
            }
        }

        /**
         * The system photo picker: it hands back one image and grants no storage or media
         * permission. The image is copied into the app's own storage (as a small data URL inside
         * the planner state) so it survives the original being deleted.
         */
        @JavascriptInterface
        public void pickPhoto() {
            try {
                Intent i;
                if (Build.VERSION.SDK_INT >= 33) {
                    i = new Intent("android.provider.action.PICK_IMAGES");
                } else {
                    i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                }
                i.setType("image/*");
                startActivityForResult(i, REQ_PHOTO);
            } catch (Exception ignored) {
            }
        }

        /** Writes the planner state to a file the user picks, through the system save dialog. */
        @JavascriptInterface
        public void exportData(String json) {
            try {
                pendingExport = json;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("application/json");
                i.putExtra(Intent.EXTRA_TITLE, "study-planner-backup.json");
                startActivityForResult(i, REQ_EXPORT);
            } catch (Exception e) {
                pendingExport = null;
                toastJs("مقدرتش أفتح شاشة الحفظ");
            }
        }

        /** Reads a backup file the user picks and hands the text back to the page. */
        @JavascriptInterface
        public void importData() {
            try {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, REQ_IMPORT);
            } catch (Exception e) {
                toastJs("مقدرتش أفتح شاشة الملفات");
            }
        }

        /** The page pulls this on load in case the check landed before it was ready. */
        /** Download the release inside the app and hand it to the system installer. */
        @JavascriptInterface
        public boolean installUpdate(String url) {
            if (!Updater.canInstall(MainActivity.this)) {
                Updater.askPermission(MainActivity.this);
                return false;
            }
            Updater.start(MainActivity.this, webView, url);
            return true;
        }

        @JavascriptInterface
        public boolean canInstall() {
            return Updater.canInstall(MainActivity.this);
        }

        @JavascriptInterface
        public String pendingUpdate() {
            return Updates.pendingJson();
        }

        /** What the last check did, so the settings screen can show it instead of staying silent. */
        @JavascriptInterface
        public String updateStatus() {
            return Updates.statusText();
        }

        /** Run the check again on demand from the page. */
        @JavascriptInterface
        public void checkUpdate() {
            Updates.check(MainActivity.this, webView, versionName());
        }

        @JavascriptInterface
        public boolean pingEnabled() {
            return InstallPing.allowed(MainActivity.this);
        }

        @JavascriptInterface
        public boolean setPing(boolean on) {
            InstallPing.setAllowed(MainActivity.this, on);
            return InstallPing.allowed(MainActivity.this);
        }

        /** Follow-the-phone: the page asks whether the system is in night mode. */
        @JavascriptInterface
        public boolean isDark() {
            return systemDark();
        }

        /** Keep the window chrome and the WebView canvas in step with the page's theme. */
        @JavascriptInterface
        public void setNight(final boolean dark) {
            runOnUiThread(new Runnable() {
                public void run() {
                    paintNight(dark);
                }
            });
        }

        @JavascriptInterface
        public void openUrl(String url) {
            if (!trusted(url)) return;
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception ignored) {
            }
        }
    }

    private boolean systemDark() {
        int mode = getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** One place that keeps the window, the status bar and the WebView canvas in one colour. */
    private void paintNight(boolean dark) {
        try {
            int bg = dark ? 0xFF100D1A : 0xFFF4F1FF;
            if (webView != null) webView.setBackgroundColor(bg);
            if (rootView != null) rootView.setBackgroundColor(bg);
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bg));
            getWindow().setStatusBarColor(bg);
            getWindow().setNavigationBarColor(bg);
            View v = getWindow().getDecorView();
            int flags = v.getSystemUiVisibility();
            if (Build.VERSION.SDK_INT >= 23) {
                if (dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            v.setSystemUiVisibility(flags);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        // The activity is not recreated on a day/night switch, so the page has to re-read it.
        if (webView != null) {
            webView.evaluateJavascript("window.__retheme&&window.__retheme();", null);
        }
    }

    public WebView getWebView() {
        return webView;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // a fresh look at the releases each time the app comes forward, so a version published
        // while the app was in the background is not missed
        Updates.check(this, webView, versionName());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null && pendingExport != null) {
                java.io.OutputStream os = null;
                try {
                    os = getContentResolver().openOutputStream(data.getData());
                    if (os != null) {
                        os.write(pendingExport.getBytes("UTF-8"));
                        toastJs("النسخة اتحفظت");
                    }
                } catch (Exception e) {
                    toastJs("مقدرتش أحفظ الملف");
                } finally {
                    if (os != null) { try { os.close(); } catch (Exception ignored) {} }
                }
            }
            pendingExport = null;
            return;
        }
        if (requestCode == REQ_IMPORT) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            InputStream in = null;
            try {
                in = getContentResolver().openInputStream(data.getData());
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                final String js = "window.__importPicked&&window.__importPicked("
                        + org.json.JSONObject.quote(bo.toString("UTF-8")) + ")";
                if (webView != null) webView.post(new Runnable() {
                    @Override
                    public void run() {
                        webView.evaluateJavascript(js, null);
                    }
                });
            } catch (Exception e) {
                toastJs("مقدرتش أقرا الملف");
            } finally {
                if (in != null) { try { in.close(); } catch (Exception ignored) {} }
            }
            return;
        }
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        InputStream in = null;
        try {
            in = getContentResolver().openInputStream(data.getData());
            Bitmap bmp = BitmapFactory.decodeStream(in);
            if (bmp == null) return;
            int longest = Math.max(bmp.getWidth(), bmp.getHeight());
            float scale = longest > 256 ? 256f / longest : 1f;
            Bitmap small = Bitmap.createScaledBitmap(bmp,
                    Math.max(1, Math.round(bmp.getWidth() * scale)),
                    Math.max(1, Math.round(bmp.getHeight() * scale)), true);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            small.compress(Bitmap.CompressFormat.JPEG, 82, out);
            String b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
            final String js = "window.__photoPicked&&window.__photoPicked('data:image/jpeg;base64," + b64 + "')";
            if (webView != null) webView.post(new Runnable() {
                @Override
                public void run() {
                    webView.evaluateJavascript(js, null);
                }
            });
        } catch (Exception ignored) {
        } finally {
            if (in != null) { try { in.close(); } catch (Exception ignored) {} }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // The page pushes a history entry when a sheet opens, so Back closes the sheet first.
        if (keyCode == KeyEvent.KEYCODE_BACK && webView != null && webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}

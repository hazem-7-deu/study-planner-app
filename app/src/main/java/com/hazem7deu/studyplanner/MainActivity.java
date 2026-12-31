package com.hazem7deu.studyplanner;

import android.app.Activity;
import android.content.Intent;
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

    private WebView webView;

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
        webView.setBackgroundColor(0xFFF4F1FF);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setWebViewClient(new WebViewClientCompat() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }
        });

        if (!SignCheck.ok(this)) {
            showTamperScreen();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFFF4F1FF);
        root.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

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

    public class AppBridge {
        @JavascriptInterface
        public boolean pingEnabled() {
            return InstallPing.allowed(MainActivity.this);
        }

        @JavascriptInterface
        public boolean setPing(boolean on) {
            InstallPing.setAllowed(MainActivity.this, on);
            return InstallPing.allowed(MainActivity.this);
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

    public WebView getWebView() {
        return webView;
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

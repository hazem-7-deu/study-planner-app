package com.hazem7deu.studyplanner;

import android.app.Activity;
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
        webView.setBackgroundColor(0xFFF4F1FF);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setWebViewClient(new WebViewClientCompat() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }
        });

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
    }

    /**
     * Durable copy of the planner state in the app's private files directory.
     *
     * localStorage alone is flushed to disk by Chromium on its own schedule, which can lose the
     * last thing the student typed if the app is killed. Every save also lands here, synchronously,
     * written to a temp file and renamed so a half-written file can never replace a good one.
     */
    public class Store {
        private File file() {
            return new File(getFilesDir(), STORE_FILE);
        }

        @JavascriptInterface
        public String load() {
            File f = file();
            if (!f.exists()) return "";
            FileInputStream in = null;
            try {
                in = new FileInputStream(f);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return new String(out.toByteArray(), "UTF-8");
            } catch (IOException e) {
                return "";
            } finally {
                if (in != null) { try { in.close(); } catch (IOException ignored) {} }
            }
        }

        /**
         * Optional question bank.
         *
         * Nothing ships with questions: the page's built-in bank is empty, so a fresh install has
         * nothing to solve. A questions file dropped into the app's private files directory (used
         * by the instrumented test, and the way a bank can be updated without a new build) takes
         * over when it is there.
         */
        @JavascriptInterface
        public String loadBank() {
            File f = new File(getFilesDir(), BANK_FILE);
            if (!f.exists()) return "";
            FileInputStream in = null;
            try {
                in = new FileInputStream(f);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return new String(out.toByteArray(), "UTF-8");
            } catch (IOException e) {
                return "";
            } finally {
                if (in != null) { try { in.close(); } catch (IOException ignored) {} }
            }
        }

        @JavascriptInterface
        public void save(String json) {
            if (json == null) return;
            File tmp = new File(getFilesDir(), STORE_FILE + ".tmp");
            FileOutputStream out = null;
            try {
                out = new FileOutputStream(tmp);
                out.write(json.getBytes("UTF-8"));
                out.flush();
                out.getFD().sync();
                out.close();
                out = null;
                File dest = file();
                if (!tmp.renameTo(dest)) {
                    if (dest.exists() && !dest.delete()) return;
                    tmp.renameTo(dest);
                }
            } catch (IOException e) {
                // nothing to do: localStorage still holds the state for this session
            } finally {
                if (out != null) { try { out.close(); } catch (IOException ignored) {} }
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

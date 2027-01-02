package com.hazem7deu.studyplanner;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

/**
 * In-app gateway to the lesson platform (مذاكرة).
 *
 * The student signs in once inside this web view; the cookies stay in the app's own web storage, so
 * the session survives closing the app. Nothing is downloaded, copied or captured: the platform's
 * own player runs here exactly as it runs in a browser.
 *
 * Two things make protected playback work in a web view: granting RESOURCE_PROTECTED_MEDIA_ID in
 * onPermissionRequest (Widevine), and allowing third-party cookies for the player's iframe.
 */
public class EdnuvaActivity extends Activity {

    public static final String EXTRA_URL = "url";
    /** the lesson page itself, with its video list: he picks the video, nothing plays on its own */
    public static final String HOME_URL =
            "https://ednuva.com/dashboard/learning-hub/lectures/chapter-3-lecture-4-2027";

    private FrameLayout root;
    private WebView webView;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    /** the height he last picked, 0 until he picks one; the picker offers the rest */
    private int chosenHeight = 0;

    /** the page reports the height he tapped, so the choice survives moving between lectures */
    public class QualityBridge {
        @android.webkit.JavascriptInterface
        public void set(int height) {
            chosenHeight = height;
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);

        root = new FrameLayout(this);
        webView = new WebView(this);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        // The stock web-view user agent is refused by some players; present as the browser it is.
        String ua = s.getUserAgentString();
        if (ua != null) s.setUserAgentString(ua.replace("; wv", ""));

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) cookies.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new QualityBridge(), "AndroidQuality");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                if (Build.VERSION.SDK_INT >= 21) {
                    for (String r : request.getResources()) {
                        if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)) {
                            request.grant(new String[]{PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID});
                            return;
                        }
                    }
                }
                request.deny();
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                // a popup stays in this web view; nothing is handed to another window or app
                return false;
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customCallback = callback;
                root.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                webView.setVisibility(View.GONE);
            }

            @Override
            public void onHideCustomView() {
                hideCustom();
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return keepInside(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                // older devices call this one; same rule
                return keepInside(url == null ? null : Uri.parse(url));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                showQualityPicker(view);
            }
        });

        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        String url = HOME_URL;
        if (getIntent() != null && getIntent().getStringExtra(EXTRA_URL) != null) {
            url = getIntent().getStringExtra(EXTRA_URL);
        }
        if (saved != null) {
            webView.restoreState(saved);
        } else {
            webView.loadUrl(url);
        }
    }

    /**
     * Puts a small quality control over the lecture, built from the player's own renditions.
     *
     * The platform's player picks quality by measured bandwidth and offers no picker of its own, so
     * the list comes from getVideoQualities() and the tap calls setVideoQuality(id) on the live
     * player. It defaults to the best rendition available and remembers the height he chose for the
     * next lecture.
     */
    private void showQualityPicker(WebView view) {
        final String js = "(function(){"
                + "var WANT=" + Math.max(0, chosenHeight) + ";"
                + "var tries=0;"
                + "function api(){try{if(!window.VdoPlayer)return null;var f=document.querySelector('iframe');"
                + "if(!f)return null;var p=VdoPlayer.getInstance(f);return (p&&p.api)?p.api:null;}catch(e){return null;}}"
                + "function norm(qs){var o=[];for(var i=0;i<qs.length;i++){var q=qs[i]||{};"
                + "var h=q.height||q.h||0;var id=(q.id!==undefined)?q.id:i;if(h)o.push({id:id,height:h});}"
                + "o.sort(function(x,y){return x.height-y.height;});return o;}"
                + "function active(){var a=api();if(!a)return 0;try{var q=a.getVideoQuality?a.getVideoQuality():null;"
                + "if(q&&q.height)return q.height;}catch(e){}return 0;}"
                + "function base(on){return 'font:600 12px system-ui,sans-serif;padding:6px 9px;border:0;border-radius:9px;'"
                + "+'color:'+(on?'#1b1233':'#e9e4ff')+';background:'+(on?'#b9a6ff':'rgba(255,255,255,.10)');}"
                + "function mount(a,qs){"
                + "var list=norm(qs);if(!list.length)return;"
                + "var box=document.getElementById('sp-q');"
                + "if(!box){box=document.createElement('div');box.id='sp-q';document.body.appendChild(box);}"
                + "box.setAttribute('style','position:fixed;bottom:14px;left:14px;z-index:2147483647;display:flex;'"
                + "+'gap:6px;align-items:center;background:rgba(20,16,40,.86);padding:6px 8px;border-radius:12px;'"
                + "+'direction:rtl;font-family:system-ui,sans-serif;box-shadow:0 6px 18px rgba(0,0,0,.35)');"
                + "box.innerHTML='';"
                + "var t=document.createElement('span');t.textContent='الجودة';"
                + "t.setAttribute('style','color:#cfc6ff;font-size:12px');box.appendChild(t);"
                + "var paint=function(){var cur=active();var bs=box.querySelectorAll('button');"
                + "for(var i=0;i<bs.length;i++){bs[i].setAttribute('style',base((+bs[i].getAttribute('data-h'))===cur));}};"
                + "var pick=function(q){try{a.setVideoQuality(q.id);}catch(e){}"
                + "try{if(window.AndroidQuality)AndroidQuality.set(q.height);}catch(e){}"
                + "setTimeout(paint,300);};"
                + "for(var i=0;i<list.length;i++){(function(q){var b=document.createElement('button');b.type='button';"
                + "b.textContent=q.height+'p';b.setAttribute('data-h',q.height);b.setAttribute('style',base(false));"
                + "b.onclick=function(){pick(q);};box.appendChild(b);})(list[i]);}"
                + "var want=list[list.length-1];"
                + "if(WANT){for(var j=0;j<list.length;j++){if(list[j].height===WANT){want=list[j];break;}}}"
                + "pick(want);setTimeout(paint,1200);}"
                + "var t=setInterval(function(){tries++;var a=api();"
                + "if(a&&a.getVideoQualities){var qs=null;try{qs=a.getVideoQualities();}catch(e){}"
                + "if(qs&&qs.length){clearInterval(t);mount(a,qs);return;}}"
                + "if(tries>240)clearInterval(t);},500);})();";
        try {
            view.evaluateJavascript(js, null);
        } catch (Exception ignored) {
        }
    }

    /**
     * Every navigation ends up in this web view.
     *
     * The platform's pages carry app links (ednuva://, intent:// pointing at the Ednuva Android app),
     * and Android would otherwise pass those to the installed app and take the student out of here.
     * http and https load normally; an intent:// is translated back into the web URL it wraps;
     * anything else is swallowed.
     */
    private boolean keepInside(Uri u) {
        if (u == null) return true;
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        if ("http".equals(scheme) || "https".equals(scheme)) return false;
        if ("intent".equals(scheme)) openIntentUri(u);
        return true;
    }

    /** intent://host/path#Intent;scheme=https;package=com.ednuva...;S.browser_fallback_url=...;end */
    private void openIntentUri(Uri data) {
        if (webView == null || data == null) return;
        String raw = data.toString();
        String scheme = param(raw, "scheme");
        String fallback = param(raw, "S.browser_fallback_url");
        if (fallback != null) {
            try {
                fallback = Uri.decode(fallback);
            } catch (Exception ignored) {
            }
        }
        if (fallback != null && fallback.startsWith("http")) {
            webView.loadUrl(fallback);
            return;
        }
        if ("http".equals(scheme) || "https".equals(scheme)) {
            String host = data.getHost() == null ? "" : data.getHost();
            String path = data.getPath() == null ? "" : data.getPath();
            webView.loadUrl(scheme + "://" + host + path);
        }
    }

    private static String param(String raw, String key) {
        int at = raw.indexOf(key + "=");
        if (at < 0) return null;
        String rest = raw.substring(at + key.length() + 1);
        int end = rest.indexOf(';');
        return end < 0 ? rest : rest.substring(0, end);
    }

    /**
     * Last line of defence: whatever tries to leave this activity — a player hand-off, an app link
     * Android resolves for us — is turned back into a page load here instead of opening another app.
     */
    @Override
    public void startActivity(Intent intent) {
        if (!stayInside(intent)) super.startActivity(intent);
    }

    @Override
    public void startActivityForResult(Intent intent, int requestCode) {
        if (!stayInside(intent)) super.startActivityForResult(intent, requestCode);
    }

    private boolean stayInside(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) {
            return false;
        }
        Uri data = intent.getData();
        String scheme = data.getScheme() == null ? "" : data.getScheme().toLowerCase();
        if (scheme.startsWith("http")) {
            if (webView != null) webView.loadUrl(data.toString());
        } else if ("intent".equals(scheme)) {
            openIntentUri(data);
        }
        return true;
    }

    private void hideCustom() {
        if (customView != null) {
            root.removeView(customView);
            customView = null;
        }
        webView.setVisibility(View.VISIBLE);
        if (customCallback != null) {
            customCallback.onCustomViewHidden();
            customCallback = null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (webView != null) webView.saveState(out);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (customView != null) {
                hideCustom();
                return true;
            }
            if (webView != null && webView.canGoBack()) {
                webView.goBack();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) webView.onPause();
        // write the session cookies to disk so the sign-in survives the app being killed
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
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

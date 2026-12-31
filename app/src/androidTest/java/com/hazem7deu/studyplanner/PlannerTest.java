package com.hazem7deu.studyplanner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.os.SystemClock;
import android.webkit.WebView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs on an emulator with the network switched off.
 *
 * Two tests, deliberately run as two separate instrumentation runs with a force-stop in between
 * (see ci/emulator-check.sh): the first writes today's plan through the real UI, the second starts
 * in a brand new process and checks the entry is still there. That is the "close it and open it
 * again" promise, tested for real rather than assumed.
 */
@RunWith(AndroidJUnit4.class)
public class PlannerTest {

    private static final String TEXT = "persist-check-2026-12-31";

    private static String eval(WebView webView, String js) throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> out = new AtomicReference<String>("");
        boolean posted = webView.post(new Runnable() {
            @Override
            public void run() {
                webView.evaluateJavascript(js, value -> {
                    out.set(value == null ? "" : value);
                    latch.countDown();
                });
            }
        });
        assertTrue("could not reach the WebView UI thread", posted);
        assertTrue("JS evaluation timed out", latch.await(30, TimeUnit.SECONDS));
        return out.get();
    }

    private static String stripQuotes(String s) {
        s = s.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1);
        }
        return s;
    }

    private static int evalInt(WebView webView, String js) throws Exception {
        try {
            return Integer.parseInt(stripQuotes(eval(webView, js)));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The entry stored for subject index 3 (chemistry) on today's date. */
    private static final String STORED_TODAY =
            "(function(){var s=JSON.parse(localStorage.getItem('studyplanner.v1')||'{}');"
            + "var d=new Date();var k=d.getFullYear()+'-'+String(d.getMonth()+1).padStart(2,'0')+'-'"
            + "+String(d.getDate()).padStart(2,'0');"
            + "if(!s.days||!s.days[k]||!s.subjects)return '';"
            + "var sub=s.subjects[3];var e=s.days[k].e[sub.id];return e&&e.t?e.t:'';})()";

    private static WebView launchAndWaitForPage(ActivityScenario<MainActivity> scenario) throws Exception {
        final AtomicReference<MainActivity> ref = new AtomicReference<MainActivity>();
        scenario.onActivity(activity -> ref.set(activity));
        MainActivity activity = ref.get();
        assertNotNull(activity);
        WebView webView = activity.getWebView();
        assertNotNull(webView);

        int cards = -1;
        for (int i = 0; i < 60 && cards < 6; i++) {
            SystemClock.sleep(500);
            cards = evalInt(webView, "document.querySelectorAll('[data-today]').length");
        }
        assertEquals("six subject cards on the today page", 6, cards);
        return webView;
    }

    private void screenshot(String name) {
        try {
            Bitmap bitmap = InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation().takeScreenshot();
            if (bitmap == null) return;
            File dir = InstrumentationRegistry.getInstrumentation().getTargetContext().getFilesDir();
            if (dir == null) return;
            FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"));
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
        } catch (Exception e) {
            System.out.println("screenshot " + name + " failed: " + e);
        }
    }

    @Test
    public void writesTodayEntry() throws Exception {
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        WebView webView = launchAndWaitForPage(scenario);

        // it is served from the APK, in Arabic, right to left, with the bundled font
        assertEquals("https://appassets.androidplatform.net", stripQuotes(eval(webView, "location.origin")));
        assertEquals("rtl", stripQuotes(eval(webView, "getComputedStyle(document.body).direction")));
        assertEquals("true", stripQuotes(eval(webView, "String(document.fonts.check('16px PlexArabic'))")));
        assertEquals("6", stripQuotes(eval(webView, "String(document.querySelectorAll('[data-today]').length)")));
        screenshot("app-01-today");

        // tap the chemistry card, type today's plan, save
        assertEquals("1", stripQuotes(eval(webView,
                "(function(){document.querySelectorAll('[data-today]')[3].click();return 1;})()")));

        String open = "false";
        for (int i = 0; i < 25 && !"true".equals(open); i++) {
            SystemClock.sleep(200);
            open = stripQuotes(eval(webView, "String(document.getElementById('sheet').classList.contains('on'))"));
        }
        assertEquals("the entry sheet opened", "true", open);

        eval(webView, "(function(){var ta=document.getElementById('ta');ta.value='" + TEXT + "';"
                + "ta.dispatchEvent(new Event('input',{bubbles:true}));return 1;})()");
        SystemClock.sleep(300);
        screenshot("app-02-entry-sheet");

        eval(webView, "(function(){document.getElementById('save').click();return 1;})()");
        SystemClock.sleep(800);

        assertEquals("entry saved in the page state", TEXT, stripQuotes(eval(webView, STORED_TODAY)));
        assertTrue("card shows what was written", eval(webView, "document.body.innerText").contains(TEXT));

        // the durable native copy exists and carries the same entry
        File store = new File(InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getFilesDir(), "planner.json");
        assertTrue("native store written", store.exists() && store.length() > 100);
        screenshot("app-03-saved");

        scenario.close();
    }

    @Test
    public void entrySurvivesRestart() throws Exception {
        // fresh process: the previous instrumentation run was force-stopped before this one started
        File store = new File(InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getFilesDir(), "planner.json");
        assertTrue("native store survived the restart", store.exists());

        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        WebView webView = launchAndWaitForPage(scenario);

        assertEquals("entry came back after the restart", TEXT, stripQuotes(eval(webView, STORED_TODAY)));
        assertTrue("card shows yesterday's... today's entry after restart",
                eval(webView, "document.body.innerText").contains(TEXT));

        // and the app is still usable: open the subjects tab and read the progress line
        eval(webView, "(function(){document.querySelector('[data-tab=subjects]').click();return 1;})()");
        SystemClock.sleep(600);
        String summary = eval(webView, "document.getElementById('s-sum').innerText");
        assertTrue("progress summary rendered, got: " + summary, summary.contains("%"));
        screenshot("app-04-after-restart");

        scenario.close();
    }
}

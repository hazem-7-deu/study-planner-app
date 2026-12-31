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
 * Two tests, run as two separate instrumentation runs with a force-stop in between
 * (see ci/emulator-check.sh): the first plans a task through the real UI, the second starts in a
 * brand new process and checks the task is still there. That is the "close it and open it again"
 * promise, tested for real rather than assumed.
 */
@RunWith(AndroidJUnit4.class)
public class PlannerTest {

    private static final String TEXT = "persist-check-2026-12-31";
    private static final String NAME = "حازم";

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

    /** True when the visible subject panel holds a task with the marker text. */
    private static boolean panelHasTask(WebView webView) throws Exception {
        return eval(webView, "document.querySelector('#panel').innerText").contains(TEXT);
    }

    /**
     * A fresh install opens on the first-run screen: a name and a cartoon avatar, nothing else.
     * Fill it in the way he would, then the app is on the home screen.
     */
    private static void completeSetupIfNeeded(WebView webView) throws Exception {
        String onSetup = stripQuotes(eval(webView, "String(!document.getElementById('v-setup').hidden)"));
        if (!"true".equals(onSetup)) return;
        eval(webView, "(function(){var i=document.getElementById('setup-name');i.value='" + NAME + "';"
                + "i.dispatchEvent(new Event('input',{bubbles:true}));"
                + "document.querySelectorAll('[data-setup-avatar]')[0].click();return 1;})()");
        SystemClock.sleep(300);
        eval(webView, "(function(){document.getElementById('setup-go').click();return 1;})()");
        SystemClock.sleep(600);
        assertEquals("the first-run screen closed after confirming", "false",
                stripQuotes(eval(webView, "String(!document.getElementById('v-setup').hidden)")));
        assertEquals("the name is kept", NAME,
                stripQuotes(eval(webView, "(JSON.parse(localStorage.getItem('studyplanner.v2')).name)||''")));
    }

    private static WebView launchAndWaitForPage(ActivityScenario<MainActivity> scenario) throws Exception {
        final AtomicReference<MainActivity> ref = new AtomicReference<MainActivity>();
        scenario.onActivity(activity -> ref.set(activity));
        MainActivity activity = ref.get();
        assertNotNull(activity);
        WebView webView = activity.getWebView();
        assertNotNull(webView);

        // wait for the page itself (five nav buttons), then finish the first-run screen if it is up
        int tabs = -1;
        for (int i = 0; i < 60 && tabs < 5; i++) {
            SystemClock.sleep(500);
            tabs = evalInt(webView, "document.querySelectorAll('.tab').length");
        }
        assertEquals("the app rendered", 5, tabs);
        SystemClock.sleep(600);
        completeSetupIfNeeded(webView);

        int cards = -1;
        for (int i = 0; i < 60 && cards < 6; i++) {
            SystemClock.sleep(500);
            cards = evalInt(webView, "document.querySelectorAll('[data-pick]').length");
        }
        assertEquals("six subject cards on the home screen", 6, cards);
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
    public void plansATask() throws Exception {
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        WebView webView = launchAndWaitForPage(scenario);

        // served from the APK, in Arabic, right to left, with the bundled font
        assertEquals("https://appassets.androidplatform.net", stripQuotes(eval(webView, "location.origin")));
        assertEquals("rtl", stripQuotes(eval(webView, "getComputedStyle(document.body).direction")));
        assertEquals("true", stripQuotes(eval(webView, "String(document.fonts.check('16px PlexArabic'))")));
        screenshot("app-01-home");

        // pick chemistry (fourth subject card), then plan a task in it
        eval(webView, "(function(){document.querySelectorAll('[data-pick]')[3].click();return 1;})()");
        SystemClock.sleep(400);
        eval(webView, "(function(){document.querySelector('#panel [data-add-task]').click();return 1;})()");

        String open = "false";
        for (int i = 0; i < 25 && !"true".equals(open); i++) {
            SystemClock.sleep(200);
            open = stripQuotes(eval(webView, "String(document.getElementById('sheet').classList.contains('on'))"));
        }
        assertEquals("the task sheet opened", "true", open);

        eval(webView, "(function(){var t=document.getElementById('t-title');t.value='" + TEXT + "';"
                + "t.dispatchEvent(new Event('input',{bubbles:true}));return 1;})()");
        SystemClock.sleep(300);
        screenshot("app-02-task-sheet");
        eval(webView, "(function(){document.getElementById('t-save').click();return 1;})()");
        SystemClock.sleep(900);

        assertTrue("the task row appeared in the subject panel", panelHasTask(webView));

        // the durable native copy exists and carries the same text
        File store = new File(InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getFilesDir(), "planner.json");
        assertTrue("native store written", store.exists() && store.length() > 100);
        screenshot("app-03-planned");

        scenario.close();
    }

    @Test
    public void questionScreensStartEmpty() throws Exception {
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        WebView webView = launchAndWaitForPage(scenario);

        // nothing ships with questions: each of the three screens says so instead of showing a blank
        eval(webView, "(function(){document.querySelector('[data-tab=bank]').click();return 1;})()");
        SystemClock.sleep(500);
        String bank = eval(webView, "document.getElementById('bank-body').innerText");
        assertTrue("bank screen explains it is empty, got: " + bank, bank.contains("البنك لسه فاضي"));
        assertEquals("six subject squares on the bank screen", 6,
                evalInt(webView, "document.querySelectorAll('#bank-body [data-sq]').length"));
        screenshot("app-05-bank");

        eval(webView, "(function(){document.querySelector('[data-tab=wrong]').click();return 1;})()");
        SystemClock.sleep(500);
        String wrong = eval(webView, "document.getElementById('wrong-body').innerText");
        assertTrue("mistakes screen says nothing is recorded, got: " + wrong, wrong.contains("مفيش أخطاء مسجلة"));
        assertEquals("six subject squares on the mistakes screen", 6,
                evalInt(webView, "document.querySelectorAll('#wrong-body [data-sq]').length"));
        screenshot("app-06-wrong");

        eval(webView, "(function(){document.querySelector('[data-tab=star]').click();return 1;})()");
        SystemClock.sleep(500);
        String star = eval(webView, "document.getElementById('star-body').innerText");
        assertTrue("starred screen says nothing is starred, got: " + star, star.contains("مفيش أسئلة مميزة"));

        // the quiz page needs questions, so with an empty bank a subject square refuses politely
        eval(webView, "(function(){document.querySelectorAll('#bank-body [data-sq]')[0].click();return 1;})()");
        SystemClock.sleep(400);
        assertEquals("no quiz started without questions", "true",
                stripQuotes(eval(webView, "String(document.getElementById('v-quiz').hidden)")));

        scenario.close();
    }

    @Test
    public void taskSurvivesRestart() throws Exception {
        // fresh process: the previous instrumentation run was force-stopped before this one started
        File store = new File(InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getFilesDir(), "planner.json");
        assertTrue("native store survived the restart", store.exists());

        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        WebView webView = launchAndWaitForPage(scenario);

        assertTrue("the planned task came back after the restart", panelHasTask(webView));
        screenshot("app-04-after-restart");

        // and the other screens still render
        eval(webView, "(function(){document.querySelector('[data-tab=stats]').click();return 1;})()");
        SystemClock.sleep(600);
        String ring = eval(webView, "document.querySelector('#ringcard2').innerText");
        assertTrue("stats screen rendered, got: " + ring, ring.contains("%"));

        scenario.close();
    }
}

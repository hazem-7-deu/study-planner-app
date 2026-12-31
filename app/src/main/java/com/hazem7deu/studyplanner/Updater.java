package com.hazem7deu.studyplanner;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.webkit.WebView;

import androidx.core.content.FileProvider;

import java.io.File;

/**
 * The in-app update: download the release APK inside the app, then hand it to the system
 * installer through a FileProvider.
 *
 * Installing a package needs the one-time "allow this app to install apps" grant on Android 8 and
 * above. When it is missing the app sends the student to that system screen and the page explains
 * in Arabic what it is for. If anything fails, the page falls back to the plain release link, so he
 * is never stuck.
 */
final class Updater {

    private static final String TAG_PREFIX = "study-planner-update-";
    private static long downloadId = -1L;
    /** The file we asked DownloadManager to write, kept so the installer gets a real path. */
    private static File destFile;
    private static BroadcastReceiver receiver;
    private static WebView target;
    private static Handler poller;
    private static Runnable pollRun;

    private Updater() {}

    static boolean canInstall(Activity a) {
        if (Build.VERSION.SDK_INT >= 26) return a.getPackageManager().canRequestPackageInstalls();
        return true;
    }

    static void askPermission(Activity a) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
            } catch (Exception ignored) {
            }
        }
    }

    static void start(final Activity a, final WebView web, String url) {
        if (url == null || !url.startsWith("https://github.com/hazem-7-deu/study-planner-app/releases/")) {
            fail(web);
            return;
        }
        target = web;
        try {
            File base = a.getExternalFilesDir(null);
            if (base == null) base = a.getFilesDir();
            File updates = new File(base, "updates");
            if (!updates.exists()) updates.mkdirs();

            DownloadManager dm = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) { fail(web); return; }

            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            req.setTitle("مذاكرتي");
            req.setDescription("تنزيل التحديث");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            final String name = "updates/" + TAG_PREFIX + System.currentTimeMillis() + ".apk";
            req.setDestinationInExternalFilesDir(a, null, name);
            destFile = new File(updates, name.substring("updates/".length()));
            req.setMimeType("application/vnd.android.package-archive");
            downloadId = dm.enqueue(req);

            registerDone(a);
            startProgress(a, web, dm);
        } catch (Exception e) {
            fail(web);
        }
    }

    private static void startProgress(final Activity a, final WebView web, final DownloadManager dm) {
        stopProgress();
        poller = new Handler(Looper.getMainLooper());
        pollRun = new Runnable() {
            @Override
            public void run() {
                try {
                    DownloadManager.Query q = new DownloadManager.Query().setFilterById(downloadId);
                    android.database.Cursor c = dm.query(q);
                    if (c != null && c.moveToFirst()) {
                        int total = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                        int done = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        int pct = (total > 0) ? (int) (done * 100L / total) : 0;
                        if (web != null) {
                            try {
                                web.evaluateJavascript("window.__updateProgress&&window.__updateProgress(" + pct + ")", null);
                            } catch (Exception ignored) {
                            }
                        }
                    }
                    if (c != null) c.close();
                } catch (Exception ignored) {
                }
                if (poller != null) poller.postDelayed(this, 700);
            }
        };
        poller.postDelayed(pollRun, 400);
    }

    private static void stopProgress() {
        if (poller != null && pollRun != null) poller.removeCallbacks(pollRun);
        poller = null;
        pollRun = null;
    }

    private static void registerDone(final Activity a) {
        unregister(a);
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (id != downloadId) return;
                stopProgress();
                unregister(a);
                install(a, id);
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                a.registerReceiver(receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED);
            } else {
                a.registerReceiver(receiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
            }
        } catch (Exception ignored) {
        }
    }

    private static void unregister(Context c) {
        if (receiver != null) {
            try {
                c.unregisterReceiver(receiver);
            } catch (Exception ignored) {
            }
            receiver = null;
        }
    }

    private static void install(Activity a, long id) {
        try {
            File file = destFile;
            if (file == null || !file.exists()) file = downloadedFile(a, id);
            if (file == null || !file.exists()) { fail(target); return; }

            Uri share = FileProvider.getUriForFile(a, a.getPackageName() + ".files", file);

            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(share, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            handedOff();
        } catch (Exception e) {
            fail(target);
        }
    }

    /** Ask DownloadManager where the file really landed. */
    private static File downloadedFile(Activity a, long id) {
        try {
            DownloadManager dm = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) return null;
            android.database.Cursor c = dm.query(new DownloadManager.Query().setFilterById(id));
            if (c == null) return null;
            String local = null;
            try {
                if (c.moveToFirst()) {
                    int idx = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
                    if (idx >= 0) local = c.getString(idx);
                }
            } finally {
                c.close();
            }
            if (local == null || local.length() == 0) return null;
            Uri u = Uri.parse(local);
            if ("file".equals(u.getScheme())) return new File(u.getPath());
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void handedOff() {
        if (target == null) return;
        try {
            target.evaluateJavascript("window.__updateHandedOff&&window.__updateHandedOff()", null);
        } catch (Exception ignored) {
        }
    }

    private static void fail(WebView web) {
        stopProgress();
        if (web != null) {
            try {
                web.evaluateJavascript("window.__updateFailed&&window.__updateFailed()", null);
            } catch (Exception ignored) {
            }
        }
    }
}

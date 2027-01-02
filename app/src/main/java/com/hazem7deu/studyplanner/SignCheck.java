package com.hazem7deu.studyplanner;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;

/**
 * Refuses to run when the installed package was signed by a different key than the build shipped.
 *
 * The build writes the SHA-256 of its own signing certificate into assets/app/signer.txt (see
 * build.sh), so a copy of the app re-signed by someone else fails the comparison and stops at a
 * warning screen instead of asking the student for their plan.
 */
final class SignCheck {

    private SignCheck() {}

    static String expected(Context c) {
        InputStream in = null;
        try {
            in = c.getAssets().open("app/signer.txt");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8").trim().toLowerCase();
        } catch (Exception e) {
            return "";
        } finally {
            if (in != null) { try { in.close(); } catch (Exception ignored) {} }
        }
    }

    static String actual(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            PackageInfo info;
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= 28) {
                info = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                sigs = info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
            } else {
                info = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES);
                sigs = info.signatures;
            }
            if (sigs == null || sigs.length == 0) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < d.length; i++) {
                String h = Integer.toHexString(d[i] & 0xFF);
                if (h.length() == 1) sb.append('0');
                sb.append(h);
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** True when the build carries no pinned certificate (local and test builds) or it matches. */
    static boolean ok(Context c) {
        String want = expected(c);
        if (want.length() == 0) return true;
        return want.equals(actual(c));
    }
}

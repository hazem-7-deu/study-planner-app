package com.hazem7deu.studyplanner;

import android.content.Context;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The planner's files on disk, encrypted at rest.
 *
 * The key never leaves the Android Keystore: it is generated on the device, tied to this app's
 * signature and never written to a file, so copying planner.json off the phone (adb, a file
 * manager, a stolen backup) yields ciphertext that cannot be opened anywhere else.
 *
 * File layout: [1 byte format][12 byte IV][AES-GCM ciphertext]. On Android 5.x, where the Keystore
 * has no AES support, the file is written as plain UTF-8 with a zero format byte so the app still
 * works on those devices.
 */
final class StoreFile {

    private static final String ALIAS = "planner-store-v1";
    private static final byte FMT_PLAIN = 0;
    private static final byte FMT_AES = 1;
    private static final int IV_LEN = 12;

    private StoreFile() {}

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return kg.generateKey();
    }

    static boolean encryptionAvailable() {
        return Build.VERSION.SDK_INT >= 23;
    }

    static String read(Context c, String name) {
        File f = new File(c.getFilesDir(), name);
        if (!f.exists()) return "";
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            byte[] all = out.toByteArray();
            if (all.length == 0) return "";
            if (all[0] == FMT_PLAIN) return new String(all, 1, all.length - 1, "UTF-8");
            if (all[0] != FMT_AES || !encryptionAvailable()) return "";
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 1, IV_LEN));
            return new String(ci.doFinal(all, 1 + IV_LEN, all.length - 1 - IV_LEN), "UTF-8");
        } catch (Exception e) {
            return "";
        } finally {
            if (in != null) { try { in.close(); } catch (Exception ignored) {} }
        }
    }

    static boolean write(Context c, String name, String text) {
        byte[] payload;
        try {
            byte[] plain = text.getBytes("UTF-8");
            if (encryptionAvailable()) {
                Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
                ci.init(Cipher.ENCRYPT_MODE, key());
                byte[] iv = ci.getIV();
                byte[] body = ci.doFinal(plain);
                payload = new byte[1 + iv.length + body.length];
                payload[0] = FMT_AES;
                System.arraycopy(iv, 0, payload, 1, iv.length);
                System.arraycopy(body, 0, payload, 1 + iv.length, body.length);
            } else {
                payload = new byte[1 + plain.length];
                payload[0] = FMT_PLAIN;
                System.arraycopy(plain, 0, payload, 1, plain.length);
            }
        } catch (Exception e) {
            return false;
        }
        File tmp = new File(c.getFilesDir(), name + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(payload);
            out.flush();
            out.getFD().sync();
            out.close();
            out = null;
            File dest = new File(c.getFilesDir(), name);
            if (!tmp.renameTo(dest)) {
                if (dest.exists() && !dest.delete()) return false;
                tmp.renameTo(dest);
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (out != null) { try { out.close(); } catch (Exception ignored) {} }
        }
    }
}

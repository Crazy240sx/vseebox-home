package io.github.crazy240sx.vseeboxhome;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Reads public files from the project's GitHub repository. No account or token is involved. */
final class Web {
    private static final String REPO = "Crazy240sx/vseebox-home";
    private static final String FRESH = "https://api.github.com/repos/" + REPO + "/contents/";
    private static final String CACHED = "https://raw.githubusercontent.com/" + REPO + "/main/";
    private static final String APK_PREFIX = "https://github.com/" + REPO + "/releases/download/";
    private static final int MAX_TEXT = 256 * 1024;
    private static final int MAX_APK = 50 * 1024 * 1024;

    private Web() {}

    /**
     * The raw address can be several minutes old, so ask the API first. The API allows a limited
     * number of requests per hour for each internet connection; the raw address covers the rest.
     */
    static String file(String name) throws IOException {
        try {
            return text(FRESH + name);
        } catch (IOException e) {
            return text(CACHED + name);
        }
    }

    private static String text(String url) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out, MAX_TEXT, null);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    /** Downloads the APK, checks its hash, and hands it to Android, which checks the signature. */
    static void install(Context ctx, JSONObject version) throws Exception {
        String url = version.getString("apk");
        String expected = version.getString("sha256");
        if (!url.startsWith(APK_PREFIX) || url.contains("..")) {
            throw new IOException("Unexpected download address");
        }
        File apk = new File(ctx.getCacheDir(), "update.apk");
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            HttpURLConnection c = open(url);
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                copy(in, out, MAX_APK, sha);
            } finally {
                c.disconnect();
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : sha.digest()) hex.append(String.format("%02x", b));
            if (!hex.toString().equalsIgnoreCase(expected)) {
                throw new IOException("The download did not match its checksum");
            }
            commit(ctx, apk);
        } finally {
            apk.delete();
        }
    }

    private static void commit(Context ctx, File apk) throws IOException {
        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(ctx.getPackageName());
        // From Android 12 an app may update itself without a second confirmation. Android can still
        // decide to ask, and InstallReceiver handles that.
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(
                    PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = installer.createSession(params);
        boolean done = false;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk);
                 OutputStream out = session.openWrite("base.apk", 0, apk.length())) {
                copy(in, out, MAX_APK, null);
                session.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            // The installer has to add its status extras; the intent is explicit, so this is safe.
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent result = PendingIntent.getBroadcast(
                    ctx, id, new Intent(ctx, InstallReceiver.class), flags);
            session.commit(result.getIntentSender());
            done = true;
        } finally {
            if (!done) installer.abandonSession(id);
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        if (url.startsWith(FRESH)) {
            c.setRequestProperty("Accept", "application/vnd.github.raw+json");
        }
        if (c.getResponseCode() != 200) {
            int code = c.getResponseCode();
            c.disconnect();
            throw new IOException("Server answered " + code);
        }
        return c;
    }

    private static void copy(InputStream in, OutputStream out, int max, MessageDigest sha)
            throws IOException {
        byte[] buf = new byte[16384];
        int total = 0;
        for (int n; (n = in.read(buf)) > 0; ) {
            total += n;
            if (total > max) throw new IOException("File is too large");
            out.write(buf, 0, n);
            if (sha != null) sha.update(buf, 0, n);
        }
    }
}

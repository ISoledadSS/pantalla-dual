// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.content.Context;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * The official scrcpy server binary (Apache 2.0, Genymobile). It is downloaded once from the
 * project's GitHub release and accepted only if its SHA-256 matches the value published in
 * scrcpy's own install_release.sh for v5.0.1.
 */
public final class ServerFile {

    public static final String VERSION = "5.0.1";
    static final String URL = "https://github.com/Genymobile/scrcpy/releases/download/v5.0.1/scrcpy-server-v5.0.1";
    static final String SHA256 = "764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536";
    private static final int MAX_SIZE = 4 * 1024 * 1024;

    public interface Progress {
        void onProgress(int bytes);
    }

    private ServerFile() {
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "scrcpy-server-v" + VERSION);
    }

    /** The verified server bytes, or null if missing or corrupted. */
    public static byte[] load(Context c) {
        File f = file(c);
        if (!f.isFile() || f.length() > MAX_SIZE) {
            return null;
        }
        try {
            byte[] data = readAll(new FileInputStream(f), null);
            if (SHA256.equals(sha256(data))) {
                return data;
            }
        } catch (IOException ignored) {
            // treated as missing
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        return null;
    }

    public static boolean isReady(Context c) {
        return load(c) != null;
    }

    public static void download(Context c, Progress progress) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(URL).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("GitHub respondió " + code);
            }
            save(c, readAll(conn.getInputStream(), progress));
        } finally {
            conn.disconnect();
        }
    }

    public static void importFrom(Context c, Uri uri) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new IOException("No se pudo leer el archivo");
        }
        save(c, readAll(in, null));
    }

    private static void save(Context c, byte[] data) throws IOException {
        String digest = sha256(data);
        if (!SHA256.equals(digest)) {
            throw new IOException("El archivo no coincide con el servidor oficial de scrcpy " + VERSION
                    + " (SHA-256 distinto). No se usará.");
        }
        File target = file(c);
        File tmp = new File(target.getPath() + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        try {
            out.write(data);
            out.getFD().sync();
        } finally {
            out.close();
        }
        if (!tmp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("No se pudo guardar el servidor");
        }
    }

    private static byte[] readAll(InputStream in, Progress progress) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int n;
            while ((n = in.read(buffer)) >= 0) {
                out.write(buffer, 0, n);
                if (out.size() > MAX_SIZE) {
                    throw new IOException("Archivo demasiado grande");
                }
                if (progress != null) {
                    progress.onProgress(out.size());
                }
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

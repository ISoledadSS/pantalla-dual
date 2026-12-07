// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.os.Build;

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
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import io.github.isoledadss.dualscreen.update.UpdateInfo;

/**
 * Updates from the project's GitHub releases. Every six hours at most, when the first page opens,
 * it reads actualizacion.txt from the newest release; if that version is newer, the page offers it. The APK is
 * accepted only with the size and SHA-256 the file announces, for this package, with the
 * announced versionCode and signed with the same key as the installed app (Android checks the
 * key again when installing). Android always asks before installing: an app installed from a
 * file cannot update itself without the user's confirmation.
 */
final class Updater {

    /** The result of an install, sent by the system through a PendingIntent of this app. */
    static final String ACTION_INSTALL_STATUS = "io.github.isoledadss.dualscreen.ESTADO_INSTALACION";
    /**
     * Signature permission of this app: only a broadcast sent by this app (or by its
     * PendingIntent, which the system sends on its behalf) reaches the install receiver.
     */
    static final String PERMISSION_INSTALL_STATUS = "io.github.isoledadss.dualscreen.permission.ESTADO_INSTALACION";

    static final String PREF_ENABLED = "buscar_actualizaciones";
    private static final String PREF_MANIFEST = "actualizacion";
    private static final String PREF_CHECKED_AT = "actualizacion_revisada";
    private static final String PREF_NOTES_SEEN = "novedades_vistas";
    private static final long CHECK_EVERY_MS = 6L * 60 * 60 * 1000;

    interface Progress {
        void onProgress(long bytes, long total);
    }

    private final Context context;
    private final SharedPreferences prefs;

    Updater(Context context, SharedPreferences prefs) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
    }

    boolean isEnabled() {
        return prefs.getBoolean(PREF_ENABLED, true);
    }

    /** Time for another look (also when the clock went back). */
    boolean isDue() {
        long last = prefs.getLong(PREF_CHECKED_AT, 0);
        long now = System.currentTimeMillis();
        return isEnabled() && (now - last >= CHECK_EVERY_MS || now < last);
    }

    /** The update found by the last look, if it is still newer than this app and fits this phone. */
    UpdateInfo cached() {
        String text = prefs.getString(PREF_MANIFEST, null);
        if (text == null || !isEnabled()) {
            return null;
        }
        try {
            return offer(UpdateInfo.parse(text));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Blocking. The newest release, if it is newer than this app and fits this phone; else null. */
    UpdateInfo check() throws IOException {
        prefs.edit().putLong(PREF_CHECKED_AT, System.currentTimeMillis()).apply();
        byte[] data = get(UpdateInfo.MANIFEST_URL, UpdateInfo.MAX_MANIFEST_BYTES);
        String text = new String(data, StandardCharsets.UTF_8);
        UpdateInfo info;
        try {
            info = UpdateInfo.parse(text);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage());
        }
        prefs.edit().putString(PREF_MANIFEST, text).apply();
        return offer(info);
    }

    private UpdateInfo offer(UpdateInfo info) {
        return info.isNewerThan(installedCode(context)) && info.fits(Build.VERSION.SDK_INT) ? info : null;
    }

    /** Blocking. The APK, checked against its size and SHA-256. */
    File download(UpdateInfo info, Progress progress) throws IOException {
        File dir = new File(context.getCacheDir(), "actualizacion");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("No pude preparar la descarga");
        }
        File target = new File(dir, "PantallaDual.apk");
        File part = new File(dir, "PantallaDual.apk.part");
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        HttpURLConnection conn = open(info.apkUrl());
        long received = 0;
        try {
            InputStream in = conn.getInputStream();
            FileOutputStream out = new FileOutputStream(part);
            try {
                byte[] buffer = new byte[32 * 1024];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    received += n;
                    if (received > info.size) {
                        throw new IOException("El APK es más grande de lo anunciado");
                    }
                    sha.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                    if (progress != null) {
                        progress.onProgress(received, info.size);
                    }
                }
                out.getFD().sync();
            } finally {
                out.close();
                in.close();
            }
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw e;
        } finally {
            conn.disconnect();
        }
        if (received != info.size || !info.sha256.equals(hex(sha.digest()))) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new IOException("El APK no coincide con su SHA-256: no se instala");
        }
        if (!part.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new IOException("No pude guardar el APK");
        }
        return target;
    }

    /** Null if the APK can replace this app; else why not. */
    String verify(File apk, UpdateInfo info) {
        PackageManager pm = context.getPackageManager();
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNATURES);
        if (archive == null) {
            return "El archivo descargado no es un APK válido.";
        }
        if (!context.getPackageName().equals(archive.packageName)) {
            return "El APK es de otra app.";
        }
        if (archive.versionCode != info.code || archive.versionCode <= installedCode(context)) {
            return "La versión del APK no es la anunciada.";
        }
        try {
            PackageInfo mine = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
            if (archive.signatures != null && archive.signatures.length > 0
                    && !sameSigners(mine.signatures, archive.signatures)) {
                return "Esta copia de Pantalla Dual se firmó con otra llave (es una versión de prueba). "
                        + "Desinstálala e instala la publicada en GitHub.";
            }
        } catch (PackageManager.NameNotFoundException e) {
            return "No encuentro la app instalada.";
        }
        return null; // Android compares the keys again; this only gives a clearer message first.
    }

    private static boolean sameSigners(Signature[] a, Signature[] b) {
        if (a == null || b == null) {
            return false;
        }
        Set<String> x = new HashSet<String>();
        for (Signature s : a) {
            x.add(s.toCharsString());
        }
        Set<String> y = new HashSet<String>();
        for (Signature s : b) {
            y.add(s.toCharsString());
        }
        return x.equals(y);
    }

    /** Blocking: writes the APK into a new install session and returns its id. */
    int prepare(File apk) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        params.setSize(apk.length());
        int id = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(id);
        boolean written = false;
        try {
            OutputStream out = session.openWrite("PantallaDual.apk", 0, apk.length());
            InputStream in = new FileInputStream(apk);
            try {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    out.write(buffer, 0, n);
                }
                session.fsync(out);
            } finally {
                in.close();
                out.close();
            }
            written = true;
        } finally {
            if (!written) {
                session.abandon();
            }
            session.close();
        }
        return id;
    }

    /**
     * Hands the session to the system. It answers on ACTION_INSTALL_STATUS, first with
     * STATUS_PENDING_USER_ACTION and the screen to confirm; the caller must already know the
     * session id by then.
     */
    void commit(int id) throws IOException {
        PackageInstaller.Session session = context.getPackageManager().getPackageInstaller().openSession(id);
        try {
            Intent result = new Intent(ACTION_INSTALL_STATUS).setPackage(context.getPackageName());
            // Mutable, as every PendingIntent with targetSdkVersion 28: the system adds the result
            // to it. With targetSdkVersion 31 or newer it would need PendingIntent.FLAG_MUTABLE.
            PendingIntent pending = PendingIntent.getBroadcast(context, id, result, PendingIntent.FLAG_UPDATE_CURRENT);
            session.commit(pending.getIntentSender());
        } finally {
            session.close();
        }
    }

    void abandon(int id) {
        try {
            context.getPackageManager().getPackageInstaller().abandonSession(id);
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    /**
     * The screen the system wants shown to confirm the install, if it really is one: the session
     * must be the one this app started and the screen must belong to a system app. The receiver
     * is already closed to other apps by a signature permission; this is a second lock.
     */
    Intent confirmation(Intent status, int expectedSession) {
        if (expectedSession < 0
                || status.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != expectedSession
                || context.getPackageManager().getPackageInstaller().getSessionInfo(expectedSession) == null) {
            return null;
        }
        Intent confirm = status.getParcelableExtra(Intent.EXTRA_INTENT);
        if (confirm == null) {
            return null;
        }
        confirm.setFlags(confirm.getFlags() & ~(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION));
        ResolveInfo target = context.getPackageManager().resolveActivity(confirm, 0);
        if (target == null || target.activityInfo == null
                || (target.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
            return null;
        }
        return confirm;
    }

    /** What went wrong, from an install result. */
    static String failure(Intent status) {
        switch (status.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                return "Instalación cancelada.";
            case PackageInstaller.STATUS_FAILURE_BLOCKED:
                return "Android bloqueó la instalación.";
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                return "Choca con la versión instalada: puede estar firmada con otra llave.";
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                return "Esta versión no es compatible con este teléfono.";
            case PackageInstaller.STATUS_FAILURE_INVALID:
                return "El APK no es válido.";
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                return "No hay espacio suficiente.";
            default:
                String message = status.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                return message == null || message.isEmpty() ? "No se pudo instalar." : "No se pudo instalar: " + message;
        }
    }

    /** Android 8 and newer ask, once, to allow this app to install apps. */
    boolean canInstall() {
        if (Build.VERSION.SDK_INT < 26) {
            return true; // Android 7 asks for "unknown sources" on the confirmation screen itself
        }
        try {
            Object allowed = PackageManager.class.getMethod("canRequestPackageInstalls")
                    .invoke(context.getPackageManager());
            return Boolean.TRUE.equals(allowed);
        } catch (ReflectiveOperationException e) {
            return true; // the confirmation screen will ask
        }
    }

    /** The settings page where this app is allowed to install apps (Android 8 and newer). */
    Intent installPermissionSettings() {
        return new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                android.net.Uri.parse("package:" + context.getPackageName()));
    }

    /** Leftovers of an earlier attempt: the downloaded APK and unfinished sessions. */
    void cleanUp() {
        File dir = new File(context.getCacheDir(), "actualizacion");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo s : installer.getMySessions()) {
            try {
                installer.abandonSession(s.getSessionId());
            } catch (SecurityException ignored) {
                // not ours after all
            }
        }
    }

    /** The notes of this version, inside the APK (assets/novedades.md), or null. */
    String bundledNotes() {
        try {
            InputStream in = context.getAssets().open("novedades.md");
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8 * 1024];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    out.write(buffer, 0, n);
                }
                String text = new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
                return text.isEmpty() ? null : text;
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * True the first time this version runs after an update (from this page or any other way):
     * then its notes are shown, once. After a fresh install there is nothing new to tell.
     */
    boolean shouldShowNotes() {
        int code = installedCode(context);
        if (prefs.getInt(PREF_NOTES_SEEN, 0) >= code) {
            return false;
        }
        boolean updated;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            updated = info.lastUpdateTime > info.firstInstallTime;
        } catch (PackageManager.NameNotFoundException e) {
            updated = false;
        }
        if (!updated || bundledNotes() == null) {
            markNotesSeen();
            return false;
        }
        return true;
    }

    void markNotesSeen() {
        prefs.edit().putInt(PREF_NOTES_SEEN, installedCode(context)).apply();
    }

    static int installedCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return Integer.MAX_VALUE; // never offer anything if this cannot be known
        }
    }

    // ------------------------------------------------------------------ network

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(true); // to GitHub's download host, https all the way
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setUseCaches(false);
        // Android's default names the phone model; GitHub does not need it.
        conn.setRequestProperty("User-Agent", "PantallaDual");
        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            conn.disconnect();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                throw new IOException("GitHub no tiene ese archivo (respondió 404)");
            }
            throw new IOException("GitHub respondió " + code);
        }
        if (!"https".equals(conn.getURL().getProtocol())) {
            conn.disconnect();
            throw new IOException("La descarga dejó de ir cifrada");
        }
        return conn;
    }

    private static byte[] get(String url, int max) throws IOException {
        HttpURLConnection conn = open(url);
        try {
            InputStream in = conn.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8 * 1024];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    out.write(buffer, 0, n);
                    if (out.size() > max) {
                        throw new IOException("Respuesta demasiado grande");
                    }
                }
                return out.toByteArray();
            } finally {
                in.close();
            }
        } finally {
            conn.disconnect();
        }
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }

    /** "1.2 de 2.6 MB". */
    static String megabytes(long bytes, long total) {
        return String.format(Locale.ROOT, "%.1f de %.1f MB", bytes / 1e6, total / 1e6);
    }
}

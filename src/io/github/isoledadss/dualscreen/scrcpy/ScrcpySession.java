// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.scrcpy;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;

import io.github.isoledadss.dualscreen.adb.AdbConnection;
import io.github.isoledadss.dualscreen.adb.AdbStream;
import io.github.isoledadss.dualscreen.adb.AdbSync;
import io.github.isoledadss.dualscreen.adb.RoundTripMeter;

/**
 * Runs the official scrcpy server on the main phone with a new virtual display and connects to its
 * video and control sockets through ADB (forward tunnel, no audio).
 */
public final class ScrcpySession implements Closeable {

    public static final String SERVER_VERSION = "5.0.1";
    static final String REMOTE_PATH = "/data/local/tmp/pantalla-dual-server.jar";
    static final String REMOTE_PATH_APPS = "/data/local/tmp/pantalla-dual-apps.jar";
    /** Separate copy: each server's cleanup process deletes its own jar as soon as it starts. */
    static final String REMOTE_PATH_PAD = "/data/local/tmp/pantalla-dual-pad.jar";

    private static final int LOG_LIMIT = 8 * 1024;

    public static final class Config {
        public int width;
        public int height;
        public int dpi;
        /** Launcher, IME, etc. on the virtual display. Off for the emulator mode. */
        public boolean systemDecorations = true;
        /** Show the main phone's keyboard on the virtual display itself. */
        public boolean imeLocal = true;
        public int bitRate = 8000000;
        public int maxFps = 60;
    }

    private final AdbStream shell;
    private final AdbStream video;
    private final AdbStream control;
    private final String deviceName;
    private final StringBuffer serverLog;

    private ScrcpySession(AdbStream shell, AdbStream video, AdbStream control, String deviceName,
                          StringBuffer serverLog) {
        this.shell = shell;
        this.video = video;
        this.control = control;
        this.deviceName = deviceName;
        this.serverLog = serverLog;
    }

    public static String buildCommand(String jarPath, int scid, Config c) {
        StringBuilder sb = new StringBuilder();
        sb.append("CLASSPATH=").append(jarPath)
                .append(" app_process / com.genymobile.scrcpy.Server ").append(SERVER_VERSION)
                .append(" scid=").append(hex8(scid))
                .append(" log_level=info")
                .append(" tunnel_forward=true")
                .append(" audio=false")
                .append(" control=true")
                .append(" video_codec=h264")
                .append(" video_bit_rate=").append(c.bitRate)
                .append(" max_fps=").append(c.maxFps)
                .append(" new_display=").append(c.width).append('x').append(c.height).append('/').append(c.dpi)
                .append(" vd_system_decorations=").append(c.systemDecorations)
                .append(" keep_active=true")
                .append(" clipboard_autosync=false");
        if (c.imeLocal) {
            sb.append(" display_ime_policy=local");
        }
        return sb.toString();
    }

    public static ScrcpySession start(AdbConnection adb, byte[] serverJar, Config config) throws IOException {
        AdbSync.push(adb, serverJar, REMOTE_PATH, AdbSync.MODE_FILE_0644);

        int scid = new SecureRandom().nextInt() & 0x7fffffff;
        StringBuffer log = new StringBuffer();
        AdbStream shell = adb.open("shell:" + buildCommand(REMOTE_PATH, scid, config), 10000);
        if (shell == null) {
            throw new IOException("El teléfono principal no pudo ejecutar el servidor");
        }
        startLogPump(shell, log);

        String socket = "localabstract:scrcpy_" + hex8(scid);
        AdbStream video = null;
        AdbStream control = null;
        try {
            video = openWithRetry(adb, socket, shell, log);
            DataInputStream videoIn = new DataInputStream(video.getInputStream());
            int dummy = videoIn.read();
            if (dummy != 0) {
                throw new IOException("Respuesta inesperada del servidor. " + tail(log));
            }
            control = openWithRetry(adb, socket, shell, log);

            byte[] name = new byte[64];
            videoIn.readFully(name);
            int codec = videoIn.readInt();
            if (codec == 0 || codec == 1) {
                throw new IOException("El teléfono principal no pudo iniciar el video. " + tail(log));
            }
            if (codec != VideoPacketReader.CODEC_H264) {
                throw new IOException("Códec de video inesperado (" + codec + ")");
            }
            return new ScrcpySession(shell, video, control, cString(name), log);
        } catch (IOException e) {
            closeQuietly(control);
            closeQuietly(video);
            closeQuietly(shell);
            if (log.length() > 0 && e.getMessage() != null && !e.getMessage().contains("[server]")) {
                throw new IOException(e.getMessage() + " " + tail(log), e);
            }
            throw e;
        }
    }

    /**
     * Command for a server with only a control socket, bound to the main display (display_id
     * defaults to 0). On Android 15+, scrcpy ties the HID devices it creates to the display it
     * serves; for the virtual display that would send the gamepad's buttons to the bottom-screen
     * window, which cannot take focus, and Android would drop them. On display 0 there is no
     * such tie, so the buttons reach the focused app: the emulator on the main phone.
     */
    public static String buildControlOnlyCommand(String jarPath, int scid) {
        return "CLASSPATH=" + jarPath
                + " app_process / com.genymobile.scrcpy.Server " + SERVER_VERSION
                + " scid=" + hex8(scid)
                + " log_level=info"
                + " tunnel_forward=true"
                + " video=false"
                + " audio=false"
                + " control=true"
                + " power_on=false"
                + " clipboard_autosync=false";
    }

    /** Starts the control-only server used for the virtual gamepad. */
    public static ScrcpySession startControlOnly(AdbConnection adb, byte[] serverJar) throws IOException {
        AdbSync.push(adb, serverJar, REMOTE_PATH_PAD, AdbSync.MODE_FILE_0644);

        int scid = new SecureRandom().nextInt() & 0x7fffffff;
        StringBuffer log = new StringBuffer();
        AdbStream shell = adb.open("shell:" + buildControlOnlyCommand(REMOTE_PATH_PAD, scid), 10000);
        if (shell == null) {
            throw new IOException("El teléfono principal no pudo ejecutar el servidor de los controles");
        }
        startLogPump(shell, log);

        AdbStream control = null;
        try {
            control = openWithRetry(adb, "localabstract:scrcpy_" + hex8(scid), shell, log);
            DataInputStream in = new DataInputStream(control.getInputStream());
            int dummy = in.read();
            if (dummy != 0) {
                throw new IOException("Respuesta inesperada del servidor de los controles. " + tail(log));
            }
            byte[] name = new byte[64];
            in.readFully(name); // device meta goes to the first (here, only) socket
            return new ScrcpySession(shell, null, control, cString(name), log);
        } catch (IOException e) {
            closeQuietly(control);
            closeQuietly(shell);
            if (log.length() > 0 && e.getMessage() != null && !e.getMessage().contains("[server]")) {
                throw new IOException(e.getMessage() + " " + tail(log), e);
            }
            throw e;
        }
    }

    private static AdbStream openWithRetry(AdbConnection adb, String socket, AdbStream shell, StringBuffer log)
            throws IOException {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            AdbStream s = adb.open(socket, 3000);
            if (s != null) {
                return s;
            }
            if (shell.isRemoteClosed()) {
                throw new IOException("El servidor se detuvo al arrancar. " + tail(log));
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrumpido");
            }
        }
        throw new IOException("El servidor no respondió a tiempo. " + tail(log));
    }

    /** Lists the main phone's launchable apps (separate, short-lived server process). */
    public static List<AppListParser.App> listApps(AdbConnection adb, byte[] serverJar) throws IOException {
        AdbSync.push(adb, serverJar, REMOTE_PATH_APPS, AdbSync.MODE_FILE_0644);
        AdbStream s = adb.open("shell:CLASSPATH=" + REMOTE_PATH_APPS
                + " app_process / com.genymobile.scrcpy.Server " + SERVER_VERSION
                + " list_apps=true cleanup=false log_level=info", 10000);
        if (s == null) {
            throw new IOException("No se pudo pedir la lista de apps");
        }
        String output;
        try {
            output = AdbSync.readAll(s.getInputStream(), 2 * 1024 * 1024);
        } finally {
            s.close();
        }
        AdbStream rm = adb.open("shell:rm -f " + REMOTE_PATH_APPS, 5000);
        if (rm != null) {
            try {
                AdbSync.readAll(rm.getInputStream(), 64 * 1024);
            } finally {
                rm.close();
            }
        }
        return AppListParser.parse(output);
    }

    private static void startLogPump(final AdbStream shell, final StringBuffer log) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buffer = new byte[2048];
                InputStream in = shell.getInputStream();
                try {
                    int n;
                    while ((n = in.read(buffer, 0, buffer.length)) >= 0) {
                        log.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
                        if (log.length() > LOG_LIMIT) {
                            log.delete(0, log.length() - LOG_LIMIT);
                        }
                    }
                } catch (IOException ignored) {
                    // the server stopped
                }
            }
        }, "server-log");
        t.setDaemon(true);
        t.start();
    }

    /** Null for the control-only server. */
    public InputStream getVideoInput() {
        return video != null ? video.getInputStream() : null;
    }

    public OutputStream getControlOutput() {
        return control.getOutputStream();
    }

    public InputStream getControlInput() {
        return control.getInputStream();
    }

    /** How long the main phone takes to acknowledge each control message, network included. */
    public RoundTripMeter controlRoundTrips() {
        return control.roundTrips();
    }

    public String getDeviceName() {
        return deviceName;
    }

    public boolean isServerRunning() {
        return !shell.isRemoteClosed();
    }

    public String getServerLogTail() {
        return tail(serverLog);
    }

    @Override
    public void close() {
        closeQuietly(control);
        closeQuietly(video);
        closeQuietly(shell); // ends the server process, which removes the virtual display
    }

    private static void closeQuietly(AdbStream s) {
        if (s != null) {
            s.close();
        }
    }

    static String hex8(int value) {
        String h = Integer.toHexString(value);
        StringBuilder sb = new StringBuilder(8);
        for (int i = h.length(); i < 8; i++) {
            sb.append('0');
        }
        return sb.append(h).toString();
    }

    private static String cString(byte[] b) {
        int n = 0;
        while (n < b.length && b[n] != 0) {
            n++;
        }
        return new String(b, 0, n, StandardCharsets.UTF_8);
    }

    static String tail(StringBuffer log) {
        String s = log.toString().trim();
        if (s.isEmpty()) {
            return "";
        }
        // Keep the last few lines: usually the error the server printed.
        String[] lines = s.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, lines.length - 4); i < lines.length; i++) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(lines[i].trim());
        }
        return sb.toString();
    }
}

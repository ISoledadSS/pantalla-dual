// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** adbd services other than shell and sync: the ones behind "adb tcpip" and "adb usb". */
public final class AdbServices {

    private AdbServices() {
    }

    /**
     * Restarts adbd so that it also listens on {@code port} over the network, until the phone
     * reboots. The USB link drops right after, while adbd restarts. Returns adbd's answer
     * ("restarting in TCP mode port: 5555"), or whatever arrived before the link dropped.
     */
    public static String tcpip(AdbConnection adb, int port) throws IOException {
        return request(adb, "tcpip:" + port);
    }

    /** Restarts adbd listening on USB only again; the network link drops right after. */
    public static String usb(AdbConnection adb) throws IOException {
        return request(adb, "usb:");
    }

    /** Runs a shell command and returns its output (at most {@code maxBytes}). */
    public static String shell(AdbConnection adb, String command, int maxBytes) throws IOException {
        AdbStream s = adb.open("shell:" + command, 5000);
        if (s == null) {
            throw new IOException("El teléfono principal no aceptó el comando");
        }
        try {
            return AdbSync.readAll(s.getInputStream(), maxBytes);
        } finally {
            s.close();
        }
    }

    /** True if adbd confirmed the restart (the text changes little between Android versions). */
    public static boolean confirmedRestart(String answer) {
        return answer != null && answer.toLowerCase(java.util.Locale.ROOT).contains("restarting");
    }

    private static String request(AdbConnection adb, String service) throws IOException {
        AdbStream s = adb.open(service, 5000);
        if (s == null) {
            throw new IOException("El teléfono principal no aceptó «" + service + "»");
        }
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        try {
            InputStream in = s.getInputStream();
            byte[] buffer = new byte[256];
            int n;
            while (text.size() < 1024 && (n = in.read(buffer, 0, buffer.length)) >= 0) {
                text.write(buffer, 0, n);
            }
        } catch (IOException e) {
            // adbd restarts right after answering, so the link may drop before the stream closes.
        } finally {
            s.close();
        }
        return new String(text.toByteArray(), StandardCharsets.UTF_8).trim();
    }
}

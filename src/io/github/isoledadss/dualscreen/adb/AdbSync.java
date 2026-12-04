// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** "sync:" service, enough to copy one file to the device (what "adb push" does). */
public final class AdbSync {

    /** Regular file, rw-r--r-- (0100644), sent in decimal like the adb host does. */
    public static final int MODE_FILE_0644 = 33188;

    private static final int MAX_DATA_CHUNK = 64 * 1024;

    private AdbSync() {
    }

    public static void push(AdbConnection connection, byte[] data, String remotePath, int mode) throws IOException {
        AdbStream stream = connection.open("sync:", 10000);
        if (stream == null) {
            throw new IOException("El teléfono principal no abrió el canal de archivos");
        }
        try {
            OutputStream out = stream.getOutputStream();
            DataInputStream in = new DataInputStream(stream.getInputStream());

            byte[] spec = (remotePath + "," + mode).getBytes(StandardCharsets.UTF_8);
            out.write(request("SEND", spec.length, spec, 0, spec.length));
            int offset = 0;
            while (offset < data.length) {
                int n = Math.min(MAX_DATA_CHUNK, data.length - offset);
                out.write(request("DATA", n, data, offset, n));
                offset += n;
            }
            out.write(request("DONE", (int) (System.currentTimeMillis() / 1000L), null, 0, 0));

            byte[] response = new byte[8];
            in.readFully(response);
            String id = new String(response, 0, 4, StandardCharsets.US_ASCII);
            int length = ByteBuffer.wrap(response, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (!"OKAY".equals(id)) {
                String message = "";
                if ("FAIL".equals(id) && length > 0 && length < 65536) {
                    byte[] text = new byte[length];
                    in.readFully(text);
                    message = new String(text, StandardCharsets.UTF_8);
                }
                throw new IOException("No se pudo copiar el servidor al teléfono principal: " + id + " " + message);
            }
            out.write(request("QUIT", 0, null, 0, 0));
        } finally {
            stream.close();
        }
    }

    static byte[] request(String id, int value, byte[] data, int offset, int length) {
        ByteBuffer b = ByteBuffer.allocate(8 + length).order(ByteOrder.LITTLE_ENDIAN);
        b.put(id.getBytes(StandardCharsets.US_ASCII));
        b.putInt(value);
        if (length > 0) {
            b.put(data, offset, length);
        }
        return b.array();
    }

    /** Reads a whole stream (bounded), for short shell commands. */
    public static String readAll(InputStream in, int maxBytes) throws IOException {
        byte[] buffer = new byte[8192];
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int n;
        while ((n = in.read(buffer, 0, buffer.length)) >= 0) {
            if (out.size() + n > maxBytes) {
                throw new IOException("Respuesta demasiado grande");
            }
            out.write(buffer, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}

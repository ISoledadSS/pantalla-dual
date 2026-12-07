// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.test;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

import org.conscrypt.Conscrypt;

import io.github.isoledadss.dualscreen.adb.PairingAuth;

/**
 * adbd's pairing server, as AOSP's pairing_connection does it, written again for the tests:
 * TLS accepting any client certificate, exporter + code into SPAKE2, then PeerInfo both ways.
 */
final class FakePairingServer {

    private final ServerSocket server = new ServerSocket(0);
    private final String code;
    private final String guid;
    volatile String receivedKey;
    volatile String error;

    FakePairingServer(String code, String guid) throws IOException {
        this.code = code;
        this.guid = guid;
    }

    int port() {
        return server.getLocalPort();
    }

    Thread serveOnce() throws Exception {
        final SSLContext ctx = TestTls.server(new TestIdentity("adbd"), null);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try (Socket raw = server.accept(); SSLSocket tls = TestTls.accept(ctx, raw)) {
                    byte[] exported = Conscrypt.exportKeyingMaterial(tls, "adb-label\0", null, 64);
                    byte[] c = code.getBytes(StandardCharsets.US_ASCII);
                    byte[] password = new byte[c.length + exported.length];
                    System.arraycopy(c, 0, password, 0, c.length);
                    System.arraycopy(exported, 0, password, c.length, exported.length);
                    PairingAuth auth = PairingAuth.server(password);
                    DataInputStream in = new DataInputStream(tls.getInputStream());
                    OutputStream out = tls.getOutputStream();
                    write(out, 0, auth.message());
                    auth.initCipher(read(in, 0));
                    byte[] info = new byte[8192];
                    info[0] = 1;
                    byte[] g = guid.getBytes(StandardCharsets.US_ASCII);
                    System.arraycopy(g, 0, info, 1, g.length);
                    write(out, 1, auth.encrypt(info));
                    byte[] theirs = auth.decrypt(read(in, 1));
                    int end = 1;
                    while (theirs[end] != 0) {
                        end++;
                    }
                    if (theirs[0] != 0) {
                        throw new IllegalStateException("se esperaba ADB_RSA_PUB_KEY");
                    }
                    receivedKey = new String(theirs, 1, end - 1, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    error = e.toString();
                }
            }
        }, "fake-pairing");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static void write(OutputStream out, int type, byte[] payload) throws IOException {
        byte[] h = {1, (byte) type, (byte) (payload.length >>> 24), (byte) (payload.length >>> 16),
                (byte) (payload.length >>> 8), (byte) payload.length};
        out.write(h);
        out.write(payload);
        out.flush();
    }

    private static byte[] read(DataInputStream in, int type) throws IOException {
        int version = in.readUnsignedByte();
        int t = in.readUnsignedByte();
        int n = in.readInt();
        if (version != 1 || t != type || n <= 0 || n > 16384) {
            throw new IOException("paquete inválido");
        }
        byte[] b = new byte[n];
        in.readFully(b);
        return b;
    }
}

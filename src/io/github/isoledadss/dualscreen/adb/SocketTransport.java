// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * ADB over TCP. After "adb tcpip" adbd speaks plain ADB on the socket (only for a trusted network:
 * nothing is encrypted, though adbd still asks for an authorized key). With wireless debugging
 * (Android 11+) adbd asks for TLS right after CNXN, and {@link #startTls} switches to it.
 */
public final class SocketTransport implements AdbTransport {

    public static final int DEFAULT_PORT = 5555;

    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private final Object writeLock = new Object();

    public SocketTransport(Socket socket) throws IOException {
        this.socket = socket;
        this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 64 * 1024));
        this.out = new BufferedOutputStream(socket.getOutputStream(), 64 * 1024);
    }

    /** Opens the socket; fails within {@code timeoutMs} if nobody answers at that address. */
    public static SocketTransport connect(String host, int port, int timeoutMs) throws IOException {
        return connect(new Socket(), host, port, timeoutMs);
    }

    /**
     * Same, on a socket that is not connected yet (one already bound to a network, so that it goes
     * out by the wifi even when mobile data is the default). Closes it if the connection fails.
     */
    public static SocketTransport connect(Socket s, String host, int port, int timeoutMs) throws IOException {
        try {
            s.setTcpNoDelay(true); // small control messages (touches, buttons) must not wait for more
            s.setKeepAlive(true);
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            return new SocketTransport(s);
        } catch (IOException e) {
            s.close();
            throw e;
        }
    }

    @Override
    public void readFully(byte[] buffer, int offset, int length) throws IOException {
        try {
            in.readFully(buffer, offset, length);
        } catch (EOFException e) {
            throw new IOException("Se perdió la conexión por red con el teléfono principal", e);
        }
    }

    @Override
    public void write(byte[] header, byte[] payload, int offset, int length) throws IOException {
        synchronized (writeLock) {
            out.write(header);
            if (length > 0) {
                out.write(payload, offset, length);
            }
            out.flush();
        }
    }

    /**
     * The same link inside TLS, handshake done. Only right after adbd's STLS: nothing must be
     * waiting in our buffer, and adbd sends nothing more until our TLS hello.
     */
    public SocketTransport startTls(AdbTlsIdentity identity) throws IOException {
        return new SocketTransport(AdbTls.client(socket, identity));
    }

    public String remoteAddress() {
        return socket.getInetAddress() != null ? socket.getInetAddress().getHostAddress() : "";
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}

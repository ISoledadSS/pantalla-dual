// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.Closeable;
import java.io.IOException;
import javax.net.ssl.SSLException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Host side of the ADB protocol over a byte transport: USB, a socket to adbd after "adb tcpip",
 * or wireless debugging, where adbd switches the socket to TLS right after CNXN.
 */
public final class AdbConnection implements Closeable {

    public interface AuthListener {
        /** The device does not know our key yet and is showing "Allow USB debugging?". */
        void onAuthorizationRequested();
    }

    public interface DisconnectListener {
        void onDisconnected(IOException cause);
    }

    /** Replaced once if adbd asks for TLS; the watchdog closes whichever is current. */
    private volatile AdbTransport transport;
    private final ConcurrentHashMap<Integer, AdbStream> streams = new ConcurrentHashMap<Integer, AdbStream>();
    private final AtomicInteger nextLocalId = new AtomicInteger(1);
    private final Object writeLock = new Object();

    private volatile boolean closed;
    private volatile int maxPayloadOut = AdbProtocol.MAX_PAYLOAD_OUT;
    private volatile String deviceBanner = "";
    private volatile DisconnectListener disconnectListener;
    private volatile IOException failure;

    private AdbConnection(AdbTransport transport) {
        this.transport = transport;
    }

    /**
     * Performs the CNXN/AUTH handshake. The transport is closed (and an exception thrown)
     * if the device does not accept us within {@code timeoutMs}, for example because nobody
     * tapped "Allow" on the main phone.
     */
    public static AdbConnection connect(AdbTransport transport, AdbSigner signer, AuthListener listener,
                                        long timeoutMs) throws IOException {
        return connect(transport, signer, null, listener, timeoutMs);
    }

    /**
     * Same, accepting TLS if adbd asks for it (wireless debugging): {@code tls} is the identity
     * that pairing registered.
     */
    public static AdbConnection connect(AdbTransport transport, AdbSigner signer, AdbTlsIdentity tls,
                                        AuthListener listener, long timeoutMs) throws IOException {
        final AdbConnection c = new AdbConnection(transport);
        final boolean[] state = new boolean[2]; // [0] = finished, [1] = timed out
        final long deadline = System.currentTimeMillis() + timeoutMs;
        Thread watchdog = new Thread(new Runnable() {
            @Override
            public void run() {
                while (true) {
                    synchronized (state) {
                        if (state[0]) {
                            return;
                        }
                        long left = deadline - System.currentTimeMillis();
                        if (left <= 0) {
                            state[1] = true;
                            break;
                        }
                        try {
                            state.wait(Math.min(left, 500));
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }
                try {
                    c.transport.close();
                } catch (IOException ignored) {
                    // nothing else to do
                }
            }
        }, "adb-handshake-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            c.handshake(signer, tls, listener);
        } catch (IOException e) {
            boolean timedOut;
            synchronized (state) {
                timedOut = state[1];
            }
            c.close();
            if (timedOut) {
                throw new IOException("Tiempo agotado: el teléfono principal no aceptó la depuración USB", e);
            }
            throw e;
        } finally {
            synchronized (state) {
                state[0] = true;
                state.notifyAll();
            }
        }
        c.startReader();
        return c;
    }

    private void handshake(AdbSigner signer, AdbTlsIdentity tls, AuthListener listener) throws IOException {
        byte[] banner = "host::\0".getBytes(StandardCharsets.UTF_8);
        sendMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, AdbProtocol.MAX_PAYLOAD_IN, banner, 0, banner.length);
        boolean signatureSent = false;
        boolean keySent = false;
        boolean inTls = false;
        while (true) {
            Message m;
            try {
                m = readMessage();
            } catch (SSLException e) {
                // In TLS 1.3 the client finishes its handshake before adbd checks our certificate;
                // a rejection only shows up here, as an alert on the first read.
                if (inTls) {
                    throw new IOException(NOT_PAIRED, e);
                }
                throw e;
            }
            if (m.command == AdbProtocol.A_CNXN) {
                int deviceMax = m.arg1;
                maxPayloadOut = Math.max(1024, Math.min(deviceMax, AdbProtocol.MAX_PAYLOAD_OUT));
                deviceBanner = new String(m.payload, StandardCharsets.UTF_8);
                return;
            }
            if (m.command == AdbProtocol.A_STLS) {
                if (inTls || tls == null || !(transport instanceof SocketTransport)) {
                    throw new IOException("El teléfono principal pidió una conexión cifrada: empareja este teléfono "
                            + "con el código de la depuración inalámbrica");
                }
                sendMessage(AdbProtocol.A_STLS, AdbProtocol.A_STLS_VERSION, 0, null, 0, 0);
                try {
                    transport = ((SocketTransport) transport).startTls(tls);
                } catch (SSLException e) {
                    throw new IOException(NOT_PAIRED, e);
                }
                inTls = true;
                continue;
            }
            if (m.command != AdbProtocol.A_AUTH || m.arg0 != AdbProtocol.AUTH_TOKEN) {
                continue;
            }
            try {
                if (!signatureSent) {
                    byte[] signature = signer.signToken(m.payload);
                    sendMessage(AdbProtocol.A_AUTH, AdbProtocol.AUTH_SIGNATURE, 0, signature, 0, signature.length);
                    signatureSent = true;
                } else if (!keySent) {
                    byte[] key = signer.publicKeyPayload();
                    sendMessage(AdbProtocol.A_AUTH, AdbProtocol.AUTH_RSAPUBLICKEY, 0, key, 0, key.length);
                    keySent = true;
                    if (listener != null) {
                        listener.onAuthorizationRequested();
                    }
                } else {
                    throw new IOException("El teléfono principal rechazó la autorización de depuración USB");
                }
            } catch (GeneralSecurityException e) {
                throw new IOException("Error con la llave de depuración: " + e.getMessage(), e);
            }
        }
    }

    public static final String NOT_PAIRED = "El teléfono principal no reconoce a este. Empareja otra vez con el "
            + "código de la depuración inalámbrica.";

    private void startReader() {
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                readLoop();
            }
        }, "adb-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void readLoop() {
        try {
            while (!closed) {
                Message m = readMessage();
                AdbStream s;
                switch (m.command) {
                    case AdbProtocol.A_OKAY:
                        s = streams.get(m.arg1);
                        if (s != null) {
                            s.onOkay(m.arg0);
                        } else {
                            // A stream we gave up on (OPEN timed out): tell the device to close it.
                            sendMessage(AdbProtocol.A_CLSE, m.arg1, m.arg0, null, 0, 0);
                        }
                        break;
                    case AdbProtocol.A_WRTE:
                        s = streams.get(m.arg1);
                        if (s != null) {
                            s.onData(m.payload);
                            sendMessage(AdbProtocol.A_OKAY, m.arg1, m.arg0, null, 0, 0);
                        } else {
                            sendMessage(AdbProtocol.A_CLSE, m.arg1, m.arg0, null, 0, 0);
                        }
                        break;
                    case AdbProtocol.A_CLSE:
                        s = streams.remove(m.arg1);
                        if (s != null) {
                            s.onRemoteClose();
                        }
                        break;
                    default:
                        break;
                }
            }
        } catch (IOException e) {
            if (!closed) {
                failure = e;
            }
        } finally {
            closed = true;
            closeStreams();
            try {
                transport.close();
            } catch (IOException ignored) {
                // already gone
            }
            DisconnectListener l = disconnectListener;
            if (l != null) {
                l.onDisconnected(failure);
            }
        }
    }

    private Message readMessage() throws IOException {
        AdbTransport t = transport;
        byte[] header = new byte[AdbProtocol.HEADER_SIZE];
        t.readFully(header, 0, header.length);
        AdbProtocol.Header h = AdbProtocol.decodeHeader(header);
        byte[] payload = new byte[h.length];
        if (h.length > 0) {
            t.readFully(payload, 0, h.length);
        }
        return new Message(h.command, h.arg0, h.arg1, payload);
    }

    void sendMessage(int command, int arg0, int arg1, byte[] payload, int offset, int length) throws IOException {
        if (closed) {
            throw new IOException("Conexión ADB cerrada");
        }
        byte[] header = AdbProtocol.encodeHeader(command, arg0, arg1, payload, offset, length);
        synchronized (writeLock) {
            transport.write(header, payload, offset, length);
        }
    }

    /**
     * Opens a service on the device ("shell:...", "sync:", "localabstract:..."). Returns null
     * if the device refuses it (for a local socket: nobody listening yet) or does not answer.
     */
    public AdbStream open(String destination, long timeoutMs) throws IOException {
        if (closed) {
            throw new IOException("Conexión ADB cerrada");
        }
        int localId = nextLocalId.getAndIncrement();
        AdbStream s = new AdbStream(this, localId);
        streams.put(localId, s);
        byte[] d = (destination + "\0").getBytes(StandardCharsets.UTF_8);
        sendMessage(AdbProtocol.A_OPEN, localId, 0, d, 0, d.length);
        if (!s.awaitOpen(timeoutMs)) {
            streams.remove(localId);
            s.abandon();
            if (closed) {
                throw new IOException("Conexión ADB cerrada");
            }
            return null;
        }
        return s;
    }

    void forget(int localId) {
        streams.remove(localId);
    }

    int getMaxPayloadOut() {
        return maxPayloadOut;
    }

    public String getDeviceBanner() {
        return deviceBanner;
    }

    public boolean isClosed() {
        return closed;
    }

    public void setDisconnectListener(DisconnectListener listener) {
        disconnectListener = listener;
        if (closed && listener != null) {
            listener.onDisconnected(failure);
        }
    }

    private void closeStreams() {
        List<AdbStream> all = new ArrayList<AdbStream>(streams.values());
        streams.clear();
        for (AdbStream s : all) {
            s.onRemoteClose();
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            transport.close();
        } catch (IOException ignored) {
            // nothing else to do
        }
        closeStreams();
    }

    private static final class Message {
        final int command;
        final int arg0;
        final int arg1;
        final byte[] payload;

        Message(int command, int arg0, int arg1, byte[] payload) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.payload = payload;
        }
    }
}

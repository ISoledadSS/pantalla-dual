// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * One ADB stream (a service on the device: shell, sync, a local socket...).
 * Writes follow ADB flow control: one WRTE in flight until the device answers OKAY.
 */
public final class AdbStream implements Closeable {

    private static final byte[] EOF = new byte[0];

    private final AdbConnection connection;
    final int localId;
    private volatile int remoteId;

    private final LinkedBlockingQueue<byte[]> incoming = new LinkedBlockingQueue<byte[]>();
    private final Semaphore writePermits = new Semaphore(0);
    private final CountDownLatch openLatch = new CountDownLatch(1);
    private final RoundTripMeter roundTrips = new RoundTripMeter();
    /** System.nanoTime() when the WRTE that waits for its OKAY went out; 0 if none does. */
    private volatile long writeSentAt;

    private volatile boolean opened;
    private volatile boolean remoteClosed;
    private volatile boolean localClosed;

    private final InputStream input = new StreamInput();
    private final OutputStream output = new StreamOutput();

    AdbStream(AdbConnection connection, int localId) {
        this.connection = connection;
        this.localId = localId;
    }

    public InputStream getInputStream() {
        return input;
    }

    public OutputStream getOutputStream() {
        return output;
    }

    public boolean isRemoteClosed() {
        return remoteClosed;
    }

    public boolean isClosed() {
        return remoteClosed || localClosed;
    }

    /** Round trips of this stream's writes. */
    public RoundTripMeter roundTrips() {
        return roundTrips;
    }

    // Called by the connection's reader thread.

    void onOkay(int remote) {
        if (!opened) {
            remoteId = remote;
            opened = true;
            writePermits.release();
            openLatch.countDown();
        } else {
            long sent = writeSentAt;
            if (sent != 0) {
                writeSentAt = 0;
                roundTrips.add(System.nanoTime() - sent);
            }
            writePermits.release();
        }
    }

    void onData(byte[] data) {
        if (data.length > 0 && !localClosed) {
            incoming.offer(data);
        }
    }

    void onRemoteClose() {
        remoteClosed = true;
        incoming.offer(EOF);
        writePermits.release();
        openLatch.countDown();
    }

    /** True if the device accepted the OPEN (even if it has closed the stream since). */
    boolean awaitOpen(long timeoutMs) {
        try {
            openLatch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return opened;
    }

    void abandon() {
        localClosed = true;
        incoming.offer(EOF);
        writePermits.release();
    }

    @Override
    public void close() {
        if (localClosed) {
            return;
        }
        localClosed = true;
        incoming.offer(EOF);
        writePermits.release();
        if (opened && !connection.isClosed()) {
            try {
                connection.sendMessage(AdbProtocol.A_CLSE, localId, remoteId, null, 0, 0);
            } catch (IOException ignored) {
                // The connection is going away anyway.
            }
        }
        connection.forget(localId);
    }

    private final class StreamInput extends InputStream {
        private byte[] current;
        private int position;

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n < 0 ? -1 : (one[0] & 0xff);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            if (current == null || position >= current.length) {
                byte[] next;
                try {
                    next = incoming.take();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException();
                }
                if (next == EOF) {
                    incoming.offer(EOF); // keep reporting end of stream
                    return -1;
                }
                current = next;
                position = 0;
            }
            int n = Math.min(len, current.length - position);
            System.arraycopy(current, position, b, off, n);
            position += n;
            return n;
        }

        @Override
        public int available() {
            return current == null ? 0 : current.length - position;
        }

        @Override
        public void close() {
            AdbStream.this.close();
        }
    }

    private final class StreamOutput extends OutputStream {
        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            while (len > 0) {
                int n = Math.min(len, connection.getMaxPayloadOut());
                acquirePermit();
                writeSentAt = System.nanoTime();
                connection.sendMessage(AdbProtocol.A_WRTE, localId, remoteId, b, off, n);
                off += n;
                len -= n;
            }
        }

        private void acquirePermit() throws IOException {
            while (true) {
                if (localClosed || remoteClosed) {
                    throw new IOException("Canal ADB cerrado");
                }
                try {
                    if (writePermits.tryAcquire(250, TimeUnit.MILLISECONDS)) {
                        if (localClosed || remoteClosed) {
                            throw new IOException("Canal ADB cerrado");
                        }
                        return;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException();
                }
                if (connection.isClosed()) {
                    throw new IOException("Conexión ADB cerrada");
                }
            }
        }

        @Override
        public void close() {
            AdbStream.this.close();
        }
    }
}

// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.test;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import io.github.isoledadss.dualscreen.adb.BulkPipe;

/**
 * A USB 2.0 bulk link with real packet semantics on the device-to-host side: every device
 * transfer is cut into 512-byte packets, and a host request completes only when its buffer is
 * full or when a short or zero-length packet ends a transfer. adbd sends no zero-length
 * packets, so a transfer that ends on a packet boundary leaves an oversized request open.
 */
final class SimulatedUsb {

    static final int PACKET = 512;
    private static final byte[] CLOSED = new byte[0];

    private final LinkedBlockingQueue<byte[]> toHost = new LinkedBlockingQueue<byte[]>();
    private final LinkedBlockingQueue<byte[]> toDevice = new LinkedBlockingQueue<byte[]>();
    private final long stallTimeoutMs;
    private volatile boolean closed;
    volatile int zeroLengthPacketsFromHost;

    // Host-side state of a device transfer that has been partly consumed.
    private byte[] current;
    private int position;

    SimulatedUsb(long stallTimeoutMs) {
        this.stallTimeoutMs = stallTimeoutMs;
    }

    /** Device side: one IN transfer, as adbd queues it on functionfs. */
    void deviceTransfer(byte[] data) {
        toHost.offer(data.clone());
    }

    /** Device side: the bytes the host wrote, as one stream (adbd reassembles them). */
    InputStream deviceInput() {
        return new InputStream() {
            private byte[] chunk;
            private int at;

            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                if (chunk == null || at >= chunk.length) {
                    try {
                        chunk = toDevice.take();
                    } catch (InterruptedException e) {
                        throw new IOException(e);
                    }
                    at = 0;
                    if (chunk == CLOSED) {
                        toDevice.offer(CLOSED);
                        return -1;
                    }
                }
                int n = Math.min(len, chunk.length - at);
                System.arraycopy(chunk, at, b, off, n);
                at += n;
                return n;
            }
        };
    }

    BulkPipe hostPipe() {
        return new BulkPipe() {
            @Override
            public int readTransfer(byte[] buffer, int offset, int length) throws IOException {
                int got = 0;
                while (true) {
                    if (current == null) {
                        byte[] next;
                        try {
                            next = toHost.poll(stallTimeoutMs, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException e) {
                            throw new IOException(e);
                        }
                        if (closed) {
                            throw new IOException("USB cerrado");
                        }
                        if (next == null) {
                            throw new IOException("STALL: petición de " + length + " bytes abierta con "
                                    + got + " bytes dentro");
                        }
                        if (next.length == 0) {
                            return got; // zero-length packet ends the request
                        }
                        current = next;
                        position = 0;
                    }
                    int packet = Math.min(PACKET, current.length - position);
                    if (packet > length - got) {
                        throw new IOException("OVERFLOW: paquete de " + packet + " bytes, espacio para "
                                + (length - got));
                    }
                    System.arraycopy(current, position, buffer, offset + got, packet);
                    position += packet;
                    got += packet;
                    if (position == current.length) {
                        current = null;
                    }
                    if (packet < PACKET || got == length) {
                        return got; // short packet, or request full
                    }
                    // A full packet that may have ended the transfer: the request stays open.
                }
            }

            @Override
            public void writeTransfer(byte[] buffer, int offset, int length) throws IOException {
                if (closed) {
                    throw new IOException("USB cerrado");
                }
                if (length == 0) {
                    zeroLengthPacketsFromHost++;
                    return;
                }
                byte[] copy = new byte[length];
                System.arraycopy(buffer, offset, copy, 0, length);
                toDevice.offer(copy);
            }

            @Override
            public int maxPacketSize() {
                return PACKET;
            }

            @Override
            public void close() {
                closed = true;
                toHost.offer(CLOSED);
                toDevice.offer(CLOSED);
            }
        };
    }
}

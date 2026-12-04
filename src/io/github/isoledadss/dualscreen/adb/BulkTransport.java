// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.IOException;

/**
 * ADB over USB bulk endpoints, framed the way the official adb host does it.
 *
 * Reads ask for exactly what is left of the current message (24-byte header, then the
 * payload). adbd does not send zero-length packets, so a larger request would stay open
 * whenever a payload ends exactly on a packet boundary (for example 1024 bytes on a 512-byte
 * endpoint): the data would sit in the pending request until some other message arrived.
 *
 * Writes add a zero-length packet after any transfer whose size is a multiple of the packet
 * size, so that adbd's larger read requests complete.
 */
public final class BulkTransport implements AdbTransport {

    /** Before Android 9 one USB transfer could not exceed 16 KiB. */
    public static final int MAX_TRANSFER = 16 * 1024;

    private static final byte[] EMPTY = new byte[0];

    private final BulkPipe pipe;
    private final Object readLock = new Object();
    private final Object writeLock = new Object();

    public BulkTransport(BulkPipe pipe) {
        this.pipe = pipe;
    }

    @Override
    public void readFully(byte[] buffer, int offset, int length) throws IOException {
        synchronized (readLock) {
            while (length > 0) {
                int want = Math.min(length, MAX_TRANSFER);
                int n = pipe.readTransfer(buffer, offset, want);
                if (n < 0 || n > want) {
                    throw new IOException("Se perdió la conexión USB con el teléfono principal");
                }
                // n == 0 is a zero-length packet: ask again.
                offset += n;
                length -= n;
            }
        }
    }

    @Override
    public void write(byte[] header, byte[] payload, int offset, int length) throws IOException {
        synchronized (writeLock) {
            send(header, 0, header.length);
            if (length > 0) {
                send(payload, offset, length);
            }
        }
    }

    private void send(byte[] data, int offset, int length) throws IOException {
        int total = length;
        while (length > 0) {
            int n = Math.min(length, MAX_TRANSFER);
            pipe.writeTransfer(data, offset, n);
            offset += n;
            length -= n;
        }
        int packet = pipe.maxPacketSize();
        if (packet > 0 && total % packet == 0) {
            pipe.writeTransfer(EMPTY, 0, 0);
        }
    }

    @Override
    public void close() {
        pipe.close();
    }
}

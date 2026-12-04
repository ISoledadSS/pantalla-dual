// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbRequest;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import io.github.isoledadss.dualscreen.adb.AdbTransport;
import io.github.isoledadss.dualscreen.adb.BulkPipe;
import io.github.isoledadss.dualscreen.adb.BulkTransport;

/**
 * The main phone's USB debugging interface (class 0xff, subclass 0x42, protocol 1) as a {@link BulkPipe}.
 * Reads use an asynchronous UsbRequest so that close() can cancel a pending read cleanly
 * (a blocking bulkTransfer cannot be interrupted). Framing lives in {@link BulkTransport}.
 */
public final class UsbAdbTransport implements BulkPipe {

    private static final int ADB_CLASS = 0xff;
    private static final int ADB_SUBCLASS = 0x42;
    private static final int ADB_PROTOCOL = 1;
    private static final int WRITE_TIMEOUT_MS = 5000;

    private final UsbDeviceConnection connection;
    private final UsbInterface usbInterface;
    private final UsbEndpoint out;
    private final UsbRequest inRequest;
    private final ByteBuffer inBuffer = ByteBuffer.allocateDirect(BulkTransport.MAX_TRANSFER);
    private final byte[] writeBuffer = new byte[BulkTransport.MAX_TRANSFER];

    private final ReentrantLock readLock = new ReentrantLock();
    private final ReentrantLock writeLock = new ReentrantLock();
    private volatile boolean closed;

    private UsbAdbTransport(UsbDeviceConnection connection, UsbInterface usbInterface, UsbEndpoint in,
                            UsbEndpoint out) throws IOException {
        this.connection = connection;
        this.usbInterface = usbInterface;
        this.out = out;
        this.inRequest = new UsbRequest();
        if (!inRequest.initialize(connection, in)) {
            throw new IOException("No se pudo preparar la lectura USB");
        }
    }

    public static UsbInterface findAdbInterface(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface itf = device.getInterface(i);
            if (itf.getInterfaceClass() == ADB_CLASS && itf.getInterfaceSubclass() == ADB_SUBCLASS
                    && itf.getInterfaceProtocol() == ADB_PROTOCOL) {
                return itf;
            }
        }
        return null;
    }

    public static AdbTransport open(UsbManager manager, UsbDevice device) throws IOException {
        UsbInterface itf = findAdbInterface(device);
        if (itf == null) {
            throw new IOException("El teléfono principal no tiene activada la depuración USB (Opciones de desarrollador).");
        }
        UsbEndpoint in = null;
        UsbEndpoint out = null;
        for (int i = 0; i < itf.getEndpointCount(); i++) {
            UsbEndpoint e = itf.getEndpoint(i);
            if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) {
                continue;
            }
            if (e.getDirection() == UsbConstants.USB_DIR_IN) {
                in = e;
            } else {
                out = e;
            }
        }
        if (in == null || out == null) {
            throw new IOException("Interfaz USB de depuración incompleta");
        }
        UsbDeviceConnection connection = manager.openDevice(device);
        if (connection == null) {
            throw new IOException("No se pudo abrir el USB (falta el permiso)");
        }
        if (!connection.claimInterface(itf, true)) {
            connection.close();
            throw new IOException("Otra app está usando la depuración USB del teléfono principal. Ciérrala e intenta de nuevo.");
        }
        try {
            return new BulkTransport(new UsbAdbTransport(connection, itf, in, out));
        } catch (IOException e) {
            connection.releaseInterface(itf);
            connection.close();
            throw e;
        }
    }

    @SuppressWarnings("deprecation") // queue(ByteBuffer, int) reports the length in position()
    @Override
    public int readTransfer(byte[] buffer, int offset, int length) throws IOException {
        readLock.lock();
        try {
            if (closed) {
                throw new IOException("USB cerrado");
            }
            inBuffer.clear();
            if (!inRequest.queue(inBuffer, length)) {
                throw new IOException("Se perdió la conexión USB con el teléfono principal");
            }
            UsbRequest done = connection.requestWait();
            if (closed) {
                throw new IOException("USB cerrado");
            }
            if (done != inRequest) {
                throw new IOException("Se perdió la conexión USB con el teléfono principal");
            }
            int n = Math.min(inBuffer.position(), length);
            inBuffer.flip();
            inBuffer.get(buffer, offset, n);
            return n;
        } finally {
            readLock.unlock();
        }
    }

    @Override
    public void writeTransfer(byte[] data, int offset, int length) throws IOException {
        writeLock.lock();
        try {
            if (closed) {
                throw new IOException("USB cerrado");
            }
            byte[] source;
            if (offset == 0) {
                source = data;
            } else {
                System.arraycopy(data, offset, writeBuffer, 0, length);
                source = writeBuffer;
            }
            int n = connection.bulkTransfer(out, source, length, WRITE_TIMEOUT_MS);
            if (n != length) {
                throw new IOException("No se pudo escribir por USB");
            }
        } finally {
            writeLock.unlock();
        }
    }

    @Override
    public int maxPacketSize() {
        return out.getMaxPacketSize();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        boolean reader = false;
        for (int attempt = 0; attempt < 4 && !reader; attempt++) {
            try {
                inRequest.cancel(); // wakes up a reader blocked in requestWait()
            } catch (RuntimeException ignored) {
                // nothing pending
            }
            reader = tryLock(readLock);
        }
        boolean writer = tryLock(writeLock);
        try {
            if (reader && writer) {
                try {
                    connection.releaseInterface(usbInterface);
                } catch (RuntimeException ignored) {
                    // device already gone
                }
                connection.close();
            }
            // Otherwise a native call is still running; unplugging the cable ends it.
        } finally {
            if (writer) {
                writeLock.unlock();
            }
            if (reader) {
                readLock.unlock();
            }
        }
    }

    private static boolean tryLock(ReentrantLock lock) {
        try {
            return lock.tryLock(300, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

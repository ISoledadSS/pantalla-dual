// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.scrcpy;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Sends control messages from a background thread (never from the UI thread: each ADB write
 * waits for the device's acknowledgement) and drains whatever the server sends back.
 */
public final class Controller implements Closeable {

    private static final byte[] STOP = new byte[0];
    private static final int MAX_BATCH = 16 * 1024;

    private final OutputStream out;
    private final InputStream in;
    private final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<byte[]>();
    private volatile boolean closed;
    /** A write is on its way (or waiting for the device's acknowledgement). */
    private volatile boolean writing;

    public Controller(OutputStream out, InputStream in) {
        this.out = out;
        this.in = in;
        Thread sender = new Thread(new Runnable() {
            @Override
            public void run() {
                sendLoop();
            }
        }, "control-sender");
        sender.setDaemon(true);
        sender.start();
        Thread drainer = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buffer = new byte[4096];
                try {
                    while (Controller.this.in.read(buffer, 0, buffer.length) >= 0) {
                        // Device messages (clipboard, acks) are not used.
                    }
                } catch (IOException ignored) {
                    // stream closed
                }
            }
        }, "control-drain");
        drainer.setDaemon(true);
        drainer.start();
    }

    private void sendLoop() {
        ByteArrayOutputStream batch = new ByteArrayOutputStream();
        try {
            while (!closed) {
                byte[] first = queue.take();
                if (first == STOP) {
                    return;
                }
                writing = true;
                batch.reset();
                batch.write(first, 0, first.length);
                byte[] next;
                while (batch.size() < MAX_BATCH && (next = queue.peek()) != null && next != STOP) {
                    queue.poll();
                    batch.write(next, 0, next.length);
                }
                out.write(batch.toByteArray());
                writing = false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            closed = true;
        }
    }

    public void send(byte[] message) {
        if (!closed) {
            queue.offer(message);
        }
    }

    /** Something is still queued or on its way to the main phone. */
    public boolean isBusy() {
        return writing || !queue.isEmpty();
    }

    public boolean isClosed() {
        return closed;
    }

    public void touch(int action, long pointerId, int x, int y, int width, int height, float pressure) {
        send(ControlMessages.touch(action, pointerId, x, y, width, height, pressure));
    }

    public void pressKey(int keycode) {
        send(ControlMessages.keycode(ControlMessages.ACTION_DOWN, keycode, 0, 0));
        send(ControlMessages.keycode(ControlMessages.ACTION_UP, keycode, 0, 0));
    }

    public void startApp(String packageName) {
        send(ControlMessages.startApp(packageName));
    }

    public void resetVideo() {
        send(ControlMessages.resetVideo());
    }

    @Override
    public void close() {
        closed = true;
        queue.offer(STOP);
    }
}

// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.scrcpy;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Client-to-server control messages of scrcpy 5.x (big-endian, as read by ControlMessageReader). */
public final class ControlMessages {

    public static final int TYPE_INJECT_KEYCODE = 0;
    public static final int TYPE_INJECT_TOUCH_EVENT = 2;
    public static final int TYPE_UHID_CREATE = 12;
    public static final int TYPE_UHID_INPUT = 13;
    public static final int TYPE_UHID_DESTROY = 14;
    public static final int TYPE_START_APP = 16;
    public static final int TYPE_RESET_VIDEO = 17;

    /** android.view.MotionEvent / KeyEvent action values. */
    public static final int ACTION_DOWN = 0;
    public static final int ACTION_UP = 1;
    public static final int ACTION_MOVE = 2;

    public static final int KEYCODE_HOME = 3;
    public static final int KEYCODE_BACK = 4;

    public static final int TOUCH_MESSAGE_SIZE = 32;

    private ControlMessages() {
    }

    public static byte[] touch(int action, long pointerId, int x, int y, int screenWidth, int screenHeight,
                               float pressure) {
        ByteBuffer b = ByteBuffer.allocate(TOUCH_MESSAGE_SIZE);
        b.put((byte) TYPE_INJECT_TOUCH_EVENT);
        b.put((byte) action);
        b.putLong(pointerId);
        b.putInt(x);
        b.putInt(y);
        b.putShort((short) screenWidth);
        b.putShort((short) screenHeight);
        b.putShort(toU16FixedPoint(pressure));
        b.putInt(0); // action button
        b.putInt(0); // buttons
        return b.array();
    }

    public static byte[] keycode(int action, int keycode, int repeat, int metaState) {
        ByteBuffer b = ByteBuffer.allocate(14);
        b.put((byte) TYPE_INJECT_KEYCODE);
        b.put((byte) action);
        b.putInt(keycode);
        b.putInt(repeat);
        b.putInt(metaState);
        return b.array();
    }

    /** Starts an app on the target display (our virtual display). Name is a package name. */
    public static byte[] startApp(String name) {
        byte[] raw = name.getBytes(StandardCharsets.UTF_8);
        int length = Math.min(raw.length, 255);
        byte[] out = new byte[2 + length];
        out[0] = (byte) TYPE_START_APP;
        out[1] = (byte) length;
        System.arraycopy(raw, 0, out, 2, length);
        return out;
    }

    /** Asks the server to restart encoding: new session header, config and key frame. */
    public static byte[] resetVideo() {
        return new byte[]{(byte) TYPE_RESET_VIDEO};
    }

    /**
     * Creates a HID device on the main phone through /dev/uhid:
     * [12][id u16][vendor u16][product u16][name: u8 length + UTF-8][descriptor: u16 length + bytes].
     */
    public static byte[] uhidCreate(int id, int vendorId, int productId, String name, byte[] reportDescriptor) {
        byte[] rawName = name.getBytes(StandardCharsets.UTF_8);
        int nameLength = Math.min(rawName.length, 127); // the server keeps at most 127 bytes
        if (reportDescriptor.length > 0xffff) {
            throw new IllegalArgumentException("Descriptor HID demasiado grande");
        }
        ByteBuffer b = ByteBuffer.allocate(1 + 2 + 2 + 2 + 1 + nameLength + 2 + reportDescriptor.length);
        b.put((byte) TYPE_UHID_CREATE);
        b.putShort((short) id);
        b.putShort((short) vendorId);
        b.putShort((short) productId);
        b.put((byte) nameLength);
        b.put(rawName, 0, nameLength);
        b.putShort((short) reportDescriptor.length);
        b.put(reportDescriptor);
        return b.array();
    }

    /** One input report for the HID device: [13][id u16][data: u16 length + bytes]. */
    public static byte[] uhidInput(int id, byte[] report) {
        ByteBuffer b = ByteBuffer.allocate(1 + 2 + 2 + report.length);
        b.put((byte) TYPE_UHID_INPUT);
        b.putShort((short) id);
        b.putShort((short) report.length);
        b.put(report);
        return b.array();
    }

    /** Removes the HID device: [14][id u16]. */
    public static byte[] uhidDestroy(int id) {
        ByteBuffer b = ByteBuffer.allocate(3);
        b.put((byte) TYPE_UHID_DESTROY);
        b.putShort((short) id);
        return b.array();
    }

    static short toU16FixedPoint(float value) {
        if (!(value > 0f)) {
            return 0;
        }
        if (value >= 1f) {
            return (short) 0xffff;
        }
        int u = (int) (value * 65536f);
        if (u > 0xffff) {
            u = 0xffff;
        }
        return (short) u;
    }
}

// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.pad;

/**
 * The virtual gamepad as the main phone sees it: a HID device created through scrcpy's UHID messages.
 *
 * Without vendor/product ids Android uses Generic.kl, where HID
 * buttons 1..16 (Linux BTN_GAMEPAD..) map to BUTTON_A, BUTTON_B, BUTTON_C, BUTTON_X, BUTTON_Y,
 * BUTTON_Z, BUTTON_L1, BUTTON_R1, BUTTON_L2, BUTTON_R2, BUTTON_SELECT, BUTTON_START, ...; X/Y and
 * Z/Rz map to AXIS_X/AXIS_Y and AXIS_Z/AXIS_RZ; the hat switch maps to AXIS_HAT_X/AXIS_HAT_Y.
 * That is exactly what Azahar's "Auto-Map Controller" expects for a Nintendo-style layout.
 */
public final class HidGamepad {

    /**
     * No vendor/product id: 1209:0001 (pid.codes' test id, used up to 0.3) may not be shipped
     * in something distributed. With 0000:0000 Android still falls back to Generic.kl (it only
     * looks up Vendor_XXXX_Product_YYYY.kl for non-zero ids) and names the device's descriptor
     * after its name, which stays stable. Emulators map keycodes, not ids, so mappings survive.
     */
    public static final int VENDOR_ID = 0x0000;
    public static final int PRODUCT_ID = 0x0000;
    public static final String NAME = "Pantalla Dual control virtual";
    /** Id of the device inside the scrcpy server; one device per server process. */
    public static final int HID_ID = 1;

    /** 4 axes x 16 bits, 16 buttons, 4-bit hat + 4 bits of padding. */
    public static final int REPORT_SIZE = 11;

    /**
     * Over Bluetooth the same report goes with report id 1: Android's HID Device stack puts the id
     * byte in front of it, and the host reads the same 11 bytes after it.
     */
    public static final int BLUETOOTH_REPORT_ID = 1;

    public static final int BUTTON_A = 1;           // HID button 1  -> BTN_SOUTH  -> KEYCODE_BUTTON_A
    public static final int BUTTON_B = 1 << 1;      // HID button 2  -> BTN_EAST   -> KEYCODE_BUTTON_B
    public static final int BUTTON_X = 1 << 3;      // HID button 4  -> BTN_NORTH  -> KEYCODE_BUTTON_X
    public static final int BUTTON_Y = 1 << 4;      // HID button 5  -> BTN_WEST   -> KEYCODE_BUTTON_Y
    public static final int BUTTON_L1 = 1 << 6;     // HID button 7  -> BTN_TL     -> KEYCODE_BUTTON_L1
    public static final int BUTTON_R1 = 1 << 7;     // HID button 8  -> BTN_TR     -> KEYCODE_BUTTON_R1
    public static final int BUTTON_L2 = 1 << 8;     // HID button 9  -> BTN_TL2    -> KEYCODE_BUTTON_L2
    public static final int BUTTON_R2 = 1 << 9;     // HID button 10 -> BTN_TR2    -> KEYCODE_BUTTON_R2
    public static final int BUTTON_SELECT = 1 << 10; // HID button 11 -> BTN_SELECT -> KEYCODE_BUTTON_SELECT
    public static final int BUTTON_START = 1 << 11;  // HID button 12 -> BTN_START  -> KEYCODE_BUTTON_START
    public static final int BUTTON_MODE = 1 << 12;   // HID button 13 -> BTN_MODE   -> KEYCODE_BUTTON_MODE
    public static final int BUTTON_THUMBL = 1 << 13; // HID button 14 -> BTN_THUMBL -> KEYCODE_BUTTON_THUMBL
    public static final int BUTTON_THUMBR = 1 << 14; // HID button 15 -> BTN_THUMBR -> KEYCODE_BUTTON_THUMBR

    /** Hat switch values: 0 is the null state (centered), then clockwise from up. */
    public static final int HAT_CENTER = 0;
    public static final int HAT_UP = 1;
    public static final int HAT_UP_RIGHT = 2;
    public static final int HAT_RIGHT = 3;
    public static final int HAT_DOWN_RIGHT = 4;
    public static final int HAT_DOWN = 5;
    public static final int HAT_DOWN_LEFT = 6;
    public static final int HAT_LEFT = 7;
    public static final int HAT_UP_LEFT = 8;

    private static final byte[] REPORT_DESCRIPTOR = bytes(
            0x05, 0x01,             // Usage Page (Generic Desktop)
            0x09, 0x05,             // Usage (Game Pad)
            0xA1, 0x01,             // Collection (Application)
            0xA1, 0x00,             //   Collection (Physical)
            0x05, 0x01,             //     Usage Page (Generic Desktop)
            0x09, 0x30,             //     Usage (X)   circle pad
            0x09, 0x31,             //     Usage (Y)
            0x09, 0x32,             //     Usage (Z)   C-stick
            0x09, 0x35,             //     Usage (Rz)
            0x15, 0x00,             //     Logical Minimum (0)
            0x27, 0xFF, 0xFF, 0x00, 0x00, // Logical Maximum (65535), 4 bytes so it is not read as -1
            0x75, 0x10,             //     Report Size (16)
            0x95, 0x04,             //     Report Count (4)
            0x81, 0x02,             //     Input (Data, Variable, Absolute)
            0x05, 0x09,             //     Usage Page (Button)
            0x19, 0x01,             //     Usage Minimum (1)
            0x29, 0x10,             //     Usage Maximum (16)
            0x15, 0x00,             //     Logical Minimum (0)
            0x25, 0x01,             //     Logical Maximum (1)
            0x75, 0x01,             //     Report Size (1)
            0x95, 0x10,             //     Report Count (16)
            0x81, 0x02,             //     Input (Data, Variable, Absolute)
            0x05, 0x01,             //     Usage Page (Generic Desktop)
            0x09, 0x39,             //     Usage (Hat switch)
            0x15, 0x01,             //     Logical Minimum (1)
            0x25, 0x08,             //     Logical Maximum (8)
            0x35, 0x00,             //     Physical Minimum (0)
            0x46, 0x3B, 0x01,       //     Physical Maximum (315): 1 is up (0 degrees), 3 right (90)...
            0x65, 0x14,             //     Unit (degrees): Windows turns the hat into a POV with these;
                                    //     Linux, and so Android, reads only the logical range
            0x75, 0x04,             //     Report Size (4)
            0x95, 0x01,             //     Report Count (1)
            0x81, 0x42,             //     Input (Data, Variable, Absolute, Null State)
            0x65, 0x00,             //     Unit (none)
            0x75, 0x04,             //     Report Size (4)
            0x95, 0x01,             //     Report Count (1)
            0x81, 0x03,             //     Input (Constant): padding to a whole byte
            0xC0,                   //   End Collection
            0xC0                    // End Collection
    );

    private HidGamepad() {
    }

    public static byte[] reportDescriptor() {
        return REPORT_DESCRIPTOR.clone();
    }

    /**
     * The same gamepad for the Bluetooth mode: Report ID 1 right after the application collection
     * opens, so it covers every input item. Buttons, axes and the hat map exactly as over UHID.
     * A PC takes it as a generic gamepad too: in Windows' DirectInput, buttons 1 to 16 in this
     * order, X/Y and Z/Rz for the sticks and the hat as a POV.
     */
    public static byte[] bluetoothDescriptor() {
        byte[] d = new byte[REPORT_DESCRIPTOR.length + 2];
        int open = 6; // Usage Page, Usage (Game Pad), Collection (Application): 2 bytes each
        System.arraycopy(REPORT_DESCRIPTOR, 0, d, 0, open);
        d[open] = (byte) 0x85; // Report ID
        d[open + 1] = (byte) BLUETOOTH_REPORT_ID;
        System.arraycopy(REPORT_DESCRIPTOR, open, d, open + 2, REPORT_DESCRIPTOR.length - open);
        return d;
    }

    /**
     * Input report. Axes go from -1 (left/up) to 1 (right/down), as Android reports them.
     */
    public static byte[] report(int buttons, int hat, float lx, float ly, float rx, float ry) {
        byte[] r = new byte[REPORT_SIZE];
        put16(r, 0, axis(lx));
        put16(r, 2, axis(ly));
        put16(r, 4, axis(rx));
        put16(r, 6, axis(ry));
        put16(r, 8, buttons & 0xffff);
        r[10] = (byte) (hat >= HAT_UP && hat <= HAT_UP_LEFT ? hat : HAT_CENTER);
        return r;
    }

    public static byte[] neutralReport() {
        return report(0, HAT_CENTER, 0f, 0f, 0f, 0f);
    }

    /**
     * One report from two sources, the on-screen controls and a physical gamepad: buttons pressed on
     * either, the physical d-pad when it is pressed, and for each axis whichever is further from center.
     */
    public static byte[] merge(byte[] screen, byte[] physical) {
        byte[] r = screen.clone();
        for (int offset = 0; offset < 8; offset += 2) {
            int a = get16(screen, offset);
            int b = get16(physical, offset);
            if (Math.abs(b - 32768) > Math.abs(a - 32768)) {
                put16(r, offset, b);
            }
        }
        put16(r, 8, get16(screen, 8) | get16(physical, 8));
        int hat = physical[10] & 0x0f;
        r[10] = (byte) (hat != HAT_CENTER ? hat : screen[10] & 0x0f);
        return r;
    }

    static int get16(byte[] b, int offset) {
        return (b[offset] & 0xff) | (b[offset + 1] & 0xff) << 8;
    }

    /** -1..1 to 0..65535 with 0 at 32768. */
    static int axis(float value) {
        if (Float.isNaN(value)) {
            value = 0f;
        }
        if (value < -1f) {
            value = -1f;
        } else if (value > 1f) {
            value = 1f;
        }
        int raw = Math.round((value + 1f) * 32767.5f);
        return Math.max(0, Math.min(65535, raw));
    }

    private static void put16(byte[] b, int offset, int value) {
        b[offset] = (byte) value;
        b[offset + 1] = (byte) (value >>> 8);
    }

    private static byte[] bytes(int... values) {
        byte[] b = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            b[i] = (byte) values[i];
        }
        return b;
    }
}

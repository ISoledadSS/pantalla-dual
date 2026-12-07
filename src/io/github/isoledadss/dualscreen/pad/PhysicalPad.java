// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.pad;

/**
 * The state of a gamepad connected to this phone (the Moto Gamepad, or any other), turned into the
 * virtual gamepad's report. Buttons keep their names: A on the physical pad is A on the main phone.
 * Key codes and axes are Android's (android.view.KeyEvent, MotionEvent), copied here so this class
 * also runs in the tests.
 */
public final class PhysicalPad {

    public static final int KEYCODE_DPAD_UP = 19;
    public static final int KEYCODE_DPAD_DOWN = 20;
    public static final int KEYCODE_DPAD_LEFT = 21;
    public static final int KEYCODE_DPAD_RIGHT = 22;
    public static final int KEYCODE_BUTTON_A = 96;
    public static final int KEYCODE_BUTTON_B = 97;
    public static final int KEYCODE_BUTTON_X = 99;
    public static final int KEYCODE_BUTTON_Y = 100;
    public static final int KEYCODE_BUTTON_L1 = 102;
    public static final int KEYCODE_BUTTON_R1 = 103;
    public static final int KEYCODE_BUTTON_L2 = 104;
    public static final int KEYCODE_BUTTON_R2 = 105;
    public static final int KEYCODE_BUTTON_THUMBL = 106;
    public static final int KEYCODE_BUTTON_THUMBR = 107;
    public static final int KEYCODE_BUTTON_START = 108;
    public static final int KEYCODE_BUTTON_SELECT = 109;
    /**
     * The pad's Home or Mode button. In emulator mode it opens this app's menu instead of going to
     * the main phone (the caller checks {@link #isMenuKey} first); in controller mode it is HOME.
     */
    public static final int KEYCODE_BUTTON_MODE = 110;

    /** Analog triggers count as pressed past this point. */
    static final float TRIGGER_PRESSED = 0.5f;

    private int keyButtons;
    private boolean up;
    private boolean down;
    private boolean left;
    private boolean right;
    private float hatX;
    private float hatY;
    private float lx;
    private float ly;
    private float rx;
    private float ry;
    private boolean l2Axis;
    private boolean r2Axis;

    /** True if the key belongs to the gamepad and was taken; false for anything else. */
    public boolean key(int keyCode, boolean pressed) {
        int bit = buttonFor(keyCode);
        if (bit != 0) {
            keyButtons = pressed ? keyButtons | bit : keyButtons & ~bit;
            return true;
        }
        switch (keyCode) {
            case KEYCODE_DPAD_UP:
                up = pressed;
                return true;
            case KEYCODE_DPAD_DOWN:
                down = pressed;
                return true;
            case KEYCODE_DPAD_LEFT:
                left = pressed;
                return true;
            case KEYCODE_DPAD_RIGHT:
                right = pressed;
                return true;
            default:
                return false;
        }
    }

    /**
     * Sticks already centered (dead zone applied by the caller with each axis' own flat range),
     * d-pad as -1/0/1 axes when the pad reports it that way, and analog triggers 0..1.
     */
    public void axes(float leftX, float leftY, float rightX, float rightY, float dpadX, float dpadY,
                     float leftTrigger, float rightTrigger) {
        lx = leftX;
        ly = leftY;
        rx = rightX;
        ry = rightY;
        hatX = dpadX;
        hatY = dpadY;
        l2Axis = leftTrigger > TRIGGER_PRESSED;
        r2Axis = rightTrigger > TRIGGER_PRESSED;
    }

    public static boolean isMenuKey(int keyCode) {
        return keyCode == KEYCODE_BUTTON_MODE;
    }

    public void reset() {
        keyButtons = 0;
        up = down = left = right = false;
        hatX = hatY = lx = ly = rx = ry = 0f;
        l2Axis = r2Axis = false;
    }

    public int buttons() {
        int b = keyButtons;
        if (l2Axis) {
            b |= HidGamepad.BUTTON_L2;
        }
        if (r2Axis) {
            b |= HidGamepad.BUTTON_R2;
        }
        return b;
    }

    public int hat() {
        boolean u = up || hatY < -0.5f;
        boolean d = down || hatY > 0.5f;
        boolean l = left || hatX < -0.5f;
        boolean r = right || hatX > 0.5f;
        if (u && d) {
            u = d = false;
        }
        if (l && r) {
            l = r = false;
        }
        if (u) {
            return r ? HidGamepad.HAT_UP_RIGHT : l ? HidGamepad.HAT_UP_LEFT : HidGamepad.HAT_UP;
        }
        if (d) {
            return r ? HidGamepad.HAT_DOWN_RIGHT : l ? HidGamepad.HAT_DOWN_LEFT : HidGamepad.HAT_DOWN;
        }
        return r ? HidGamepad.HAT_RIGHT : l ? HidGamepad.HAT_LEFT : HidGamepad.HAT_CENTER;
    }

    public byte[] report() {
        return HidGamepad.report(buttons(), hat(), lx, ly, rx, ry);
    }

    public float leftX() {
        return lx;
    }

    public float leftY() {
        return ly;
    }

    public float rightX() {
        return rx;
    }

    public float rightY() {
        return ry;
    }

    static int buttonFor(int keyCode) {
        switch (keyCode) {
            case KEYCODE_BUTTON_A:
                return HidGamepad.BUTTON_A;
            case KEYCODE_BUTTON_B:
                return HidGamepad.BUTTON_B;
            case KEYCODE_BUTTON_X:
                return HidGamepad.BUTTON_X;
            case KEYCODE_BUTTON_Y:
                return HidGamepad.BUTTON_Y;
            case KEYCODE_BUTTON_L1:
                return HidGamepad.BUTTON_L1;
            case KEYCODE_BUTTON_R1:
                return HidGamepad.BUTTON_R1;
            case KEYCODE_BUTTON_L2:
                return HidGamepad.BUTTON_L2;
            case KEYCODE_BUTTON_R2:
                return HidGamepad.BUTTON_R2;
            case KEYCODE_BUTTON_THUMBL:
                return HidGamepad.BUTTON_THUMBL;
            case KEYCODE_BUTTON_THUMBR:
                return HidGamepad.BUTTON_THUMBR;
            case KEYCODE_BUTTON_START:
                return HidGamepad.BUTTON_START;
            case KEYCODE_BUTTON_SELECT:
                return HidGamepad.BUTTON_SELECT;
            case KEYCODE_BUTTON_MODE:
                return HidGamepad.BUTTON_MODE;
            default:
                return 0;
        }
    }
}

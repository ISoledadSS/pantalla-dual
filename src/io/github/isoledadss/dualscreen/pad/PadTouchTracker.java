// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.pad;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns touches on the secondary phone into gamepad state and bottom-screen touches.
 *
 * Each finger belongs to the zone where it went down for as long as it stays on the glass: a
 * finger that starts on the D-pad keeps steering the D-pad even if it drifts onto the screen,
 * and a finger that starts on the screen keeps touching the 3DS screen. Inside a zone the
 * finger can slide (D-pad directions, ABXY, L to ZL, ...). Two face buttons can be pressed with
 * one thumb by touching between them.
 *
 * A control drawn under the finger wins, even over the bottom screen (the user may have moved
 * one there); then the bottom screen; then the control whose catch area reaches the finger.
 */
public final class PadTouchTracker {

    /** Same values as android.view.MotionEvent and scrcpy. */
    public static final int ACTION_DOWN = 0;
    public static final int ACTION_UP = 1;
    public static final int ACTION_MOVE = 2;

    public interface Sink {
        /** A touch for the bottom screen, in pixels of the video stream. */
        void videoTouch(int action, int pointerId, int x, int y);

        void menuTapped();
    }

    static final int ZONE_NONE = 0;
    static final int ZONE_VIDEO = 1;
    static final int ZONE_STICK = 2;
    static final int ZONE_CSTICK = 3;
    static final int ZONE_DPAD = 4;
    static final int ZONE_FACE = 5;
    static final int ZONE_BUTTON = 6;
    static final int ZONE_MENU = 7;

    /** How far outside its drawing a control still catches a finger that goes down. */
    private static final float STICK_REACH = 1.45f;
    private static final float DPAD_REACH = 1.45f;
    private static final float CSTICK_REACH = 1.6f;
    /** Below this fraction of the radius the sticks read zero. */
    private static final float STICK_DEAD_ZONE = 0.06f;
    private static final float DPAD_DEAD_ZONE = 0.22f;

    private static final class Pointer {
        int id;
        int zone;
        float x;
        float y;
        long order;
        boolean forwarded;
    }

    private final Sink sink;
    private final List<Pointer> pointers = new ArrayList<Pointer>();
    private PadLayout layout;
    private int streamWidth;
    private int streamHeight;
    private long counter;

    private int buttons;
    /** Buttons plus the C buttons' bits (PadLayout.RIGHT_*), to draw them pressed. */
    private int pressed;
    private int hat;
    private float lx;
    private float ly;
    private float rx;
    private float ry;

    public PadTouchTracker(Sink sink) {
        this.sink = sink;
    }

    /** A new layout (size change) releases everything first. */
    public void setLayout(PadLayout layout) {
        cancel();
        this.layout = layout;
    }

    public PadLayout getLayout() {
        return layout;
    }

    /** Size of the decoded video, needed to address bottom-screen touches. */
    public void setStreamSize(int width, int height) {
        streamWidth = width;
        streamHeight = height;
    }

    public void down(int id, float x, float y) {
        if (layout == null) {
            return;
        }
        Pointer old = find(id);
        if (old != null) {
            up(id, old.x, old.y);
        }
        Pointer p = new Pointer();
        p.id = id;
        p.x = x;
        p.y = y;
        p.order = ++counter;
        p.zone = zoneAt(x, y);
        pointers.add(p);
        if (p.zone == ZONE_VIDEO && streamWidth > 0 && streamHeight > 0) {
            p.forwarded = true;
            sink.videoTouch(ACTION_DOWN, id, videoX(x), videoY(y));
        }
        recompute();
    }

    public void move(int id, float x, float y) {
        Pointer p = find(id);
        if (p == null || (p.x == x && p.y == y)) {
            return;
        }
        p.x = x;
        p.y = y;
        if (p.forwarded) {
            sink.videoTouch(ACTION_MOVE, id, videoX(x), videoY(y));
        }
        recompute();
    }

    public void up(int id, float x, float y) {
        Pointer p = find(id);
        if (p == null) {
            return;
        }
        pointers.remove(p);
        p.x = x;
        p.y = y;
        if (p.forwarded) {
            sink.videoTouch(ACTION_UP, id, videoX(x), videoY(y));
        }
        if (p.zone == ZONE_MENU && layout != null && layout.menu.contains(x, y, margin(layout.menu))) {
            sink.menuTapped();
        }
        recompute();
    }

    /** Lifts every finger: gesture cancelled, focus lost or layout change. */
    public void cancel() {
        List<Pointer> copy = new ArrayList<Pointer>(pointers);
        pointers.clear();
        for (Pointer p : copy) {
            if (p.forwarded) {
                sink.videoTouch(ACTION_UP, p.id, videoX(p.x), videoY(p.y));
            }
        }
        recompute();
    }

    /** The HID buttons (16 bits). */
    public int getButtons() {
        return buttons;
    }

    /** The buttons and the N64's C buttons (PadLayout.RIGHT_*), for drawing. */
    public int getPressed() {
        return pressed;
    }

    public int getHat() {
        return hat;
    }

    public float getLeftX() {
        return lx;
    }

    public float getLeftY() {
        return ly;
    }

    public float getRightX() {
        return rx;
    }

    public float getRightY() {
        return ry;
    }

    public boolean isStickActive() {
        return latest(ZONE_STICK) != null;
    }

    public boolean isCStickActive() {
        return latest(ZONE_CSTICK) != null;
    }

    public boolean isMenuPressed() {
        if (layout == null) {
            return false;
        }
        for (Pointer p : pointers) {
            if (p.zone == ZONE_MENU && layout.menu.contains(p.x, p.y, margin(layout.menu))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ internals

    private Pointer find(int id) {
        for (Pointer p : pointers) {
            if (p.id == id) {
                return p;
            }
        }
        return null;
    }

    private Pointer latest(int zone) {
        Pointer best = null;
        for (Pointer p : pointers) {
            if (p.zone == zone && (best == null || p.order > best.order)) {
                best = p;
            }
        }
        return best;
    }

    int zoneAt(float x, float y) {
        PadLayout l = layout;
        int drawn = drawnZoneAt(l, x, y);
        if (drawn != ZONE_NONE) {
            return drawn;
        }
        if (l.inVideo(x, y)) {
            return ZONE_VIDEO;
        }
        for (PadLayout.Box b : l.buttons) {
            if (b.contains(x, y, margin(b))) {
                return ZONE_BUTTON;
            }
        }
        if (l.menu.contains(x, y, margin(l.menu))) {
            return ZONE_MENU;
        }
        int zone = ZONE_NONE;
        float best = Float.MAX_VALUE;
        float d;
        if (l.hasStick) {
            d = distance(x, y, l.stickX, l.stickY) / (STICK_REACH * l.stickR);
            if (d <= 1f && d < best) {
                best = d;
                zone = ZONE_STICK;
            }
        }
        d = distance(x, y, l.dpadX, l.dpadY) / (DPAD_REACH * l.dpadR);
        if (d <= 1f && d < best) {
            best = d;
            zone = ZONE_DPAD;
        }
        if (l.hasCStick) {
            // The 3DS's small C-Stick catches from further out; a controller's right stick is full size.
            float reach = PadLayout.hasSmallCStick(l.style) ? CSTICK_REACH : STICK_REACH;
            d = distance(x, y, l.cStickX, l.cStickY) / (reach * l.cStickR);
            if (d <= 1f && d < best) {
                best = d;
                zone = ZONE_CSTICK;
            }
        }
        if (l.hasFace) {
            d = distance(x, y, l.faceX, l.faceY) / faceReach(l);
            if (d <= 1f && d < best) {
                zone = ZONE_FACE;
            }
        }
        return zone;
    }

    /** The control drawn under the finger, if any: a button, the menu, or the nearest circle. */
    private static int drawnZoneAt(PadLayout l, float x, float y) {
        for (PadLayout.Box b : l.buttons) {
            if (b.contains(x, y, 0f)) {
                return ZONE_BUTTON;
            }
        }
        if (l.menu.contains(x, y, 0f)) {
            return ZONE_MENU;
        }
        int zone = ZONE_NONE;
        float best = Float.MAX_VALUE;
        float d;
        if (l.hasStick && (d = distance(x, y, l.stickX, l.stickY) / l.stickR) <= 1f && d < best) {
            best = d;
            zone = ZONE_STICK;
        }
        if (l.hasCStick && (d = distance(x, y, l.cStickX, l.cStickY) / l.cStickR) <= 1f && d < best) {
            best = d;
            zone = ZONE_CSTICK;
        }
        if ((d = distance(x, y, l.dpadX, l.dpadY) / l.dpadR) <= 1f && d < best) {
            best = d;
            zone = ZONE_DPAD;
        }
        for (int i = 0; l.hasFace && i < 4; i++) {
            if ((d = distance(x, y, l.faceCx[i], l.faceCy[i]) / l.faceR) <= 1f && d < best) {
                best = d;
                zone = ZONE_FACE;
            }
        }
        return zone;
    }

    private static float faceReach(PadLayout l) {
        return l.faceSpacing + 1.6f * l.faceR;
    }

    private static float margin(PadLayout.Box b) {
        return 0.25f * b.height();
    }

    private void recompute() {
        int newButtons = 0;
        PadLayout l = layout;
        if (l != null) {
            for (Pointer p : pointers) {
                if (p.zone == ZONE_FACE) {
                    newButtons |= faceButtons(l, p.x, p.y);
                } else if (p.zone == ZONE_BUTTON) {
                    for (PadLayout.Box b : l.buttons) {
                        if (b.contains(p.x, p.y, margin(b))) {
                            newButtons |= b.mask;
                            break;
                        }
                    }
                }
            }
        }
        pressed = newButtons;
        buttons = newButtons & 0xffff;

        Pointer dpad = latest(ZONE_DPAD);
        hat = dpad == null || l == null ? HidGamepad.HAT_CENTER : hatAt(l, dpad.x, dpad.y);

        Pointer stick = latest(ZONE_STICK);
        float[] v = stick == null || l == null ? null : stickValue(l.stickX, l.stickY, l.stickR, stick.x, stick.y);
        lx = v == null ? 0f : v[0];
        ly = v == null ? 0f : v[1];

        Pointer c = latest(ZONE_CSTICK);
        v = c == null || l == null ? null : stickValue(l.cStickX, l.cStickY, l.cStickR, c.x, c.y);
        rx = v == null ? 0f : v[0];
        ry = v == null ? 0f : v[1];
        if (v == null && (newButtons & ~0xffff) != 0) {
            // The N64's C buttons: the right stick all the way, both ways if two are pressed.
            rx = ((newButtons & PadLayout.RIGHT_RIGHT) != 0 ? 1f : 0f) - ((newButtons & PadLayout.RIGHT_LEFT) != 0 ? 1f : 0f);
            ry = ((newButtons & PadLayout.RIGHT_DOWN) != 0 ? 1f : 0f) - ((newButtons & PadLayout.RIGHT_UP) != 0 ? 1f : 0f);
        }
    }

    /** Buttons within reach of the finger; the nearest one if the finger is between them all. */
    static int faceButtons(PadLayout l, float x, float y) {
        float hit = 0.78f * l.faceSpacing;
        int mask = 0;
        int nearest = -1;
        float nearestD = Float.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            float d = distance(x, y, l.faceCx[i], l.faceCy[i]);
            if (d <= hit) {
                mask |= l.faceMasks[i];
            }
            if (d < nearestD) {
                nearestD = d;
                nearest = i;
            }
        }
        if (mask == 0 && distance(x, y, l.faceX, l.faceY) <= faceReach(l) * 1.25f) {
            mask = l.faceMasks[nearest];
        }
        return mask;
    }

    /** Eight directions; the diagonals take 30 degrees each so straight lines are easy. */
    static int hatAt(PadLayout l, float x, float y) {
        float dx = x - l.dpadX;
        float dy = y - l.dpadY;
        if (Math.hypot(dx, dy) < DPAD_DEAD_ZONE * l.dpadR) {
            return HidGamepad.HAT_CENTER;
        }
        double a = Math.toDegrees(Math.atan2(dy, dx)); // 0 right, 90 down
        if (a < 0) {
            a += 360;
        }
        if (a < 30 || a >= 330) {
            return HidGamepad.HAT_RIGHT;
        } else if (a < 60) {
            return HidGamepad.HAT_DOWN_RIGHT;
        } else if (a < 120) {
            return HidGamepad.HAT_DOWN;
        } else if (a < 150) {
            return HidGamepad.HAT_DOWN_LEFT;
        } else if (a < 210) {
            return HidGamepad.HAT_LEFT;
        } else if (a < 240) {
            return HidGamepad.HAT_UP_LEFT;
        } else if (a < 300) {
            return HidGamepad.HAT_UP;
        }
        return HidGamepad.HAT_UP_RIGHT;
    }

    /** Absolute stick: the finger's offset from the center, clamped to the unit circle. */
    static float[] stickValue(float cx, float cy, float r, float x, float y) {
        float vx = (x - cx) / r;
        float vy = (y - cy) / r;
        float mag = (float) Math.hypot(vx, vy);
        if (mag < STICK_DEAD_ZONE) {
            return new float[]{0f, 0f};
        }
        float scaled = Math.min(1f, (mag - STICK_DEAD_ZONE) / (1f - STICK_DEAD_ZONE));
        return new float[]{vx / mag * scaled, vy / mag * scaled};
    }

    private int videoX(float x) {
        PadLayout l = layout;
        float v = (x - l.videoLeft) * streamWidth / (float) l.videoWidth;
        return (int) Math.max(0f, Math.min(v, streamWidth - 1));
    }

    private int videoY(float y) {
        PadLayout l = layout;
        float v = (y - l.videoTop) * streamHeight / (float) l.videoHeight;
        return (int) Math.max(0f, Math.min(v, streamHeight - 1));
    }

    private static float distance(float x1, float y1, float x2, float y2) {
        return (float) Math.hypot(x1 - x2, y1 - y2);
    }
}

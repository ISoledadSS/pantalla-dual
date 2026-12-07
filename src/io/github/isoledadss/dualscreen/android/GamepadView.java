// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.View;

import java.util.Arrays;

import io.github.isoledadss.dualscreen.pad.HidGamepad;
import io.github.isoledadss.dualscreen.pad.PadLayout;
import io.github.isoledadss.dualscreen.pad.PadTouchTracker;

/**
 * Covers the whole screen in emulator mode: draws the controls around the bottom screen (which
 * is a SurfaceView underneath, visible through this transparent view), turns touches on the
 * controls into HID reports and passes touches on the bottom screen to the main phone. In
 * controller mode there is no video: the whole screen is the gamepad.
 */
final class GamepadView extends View implements PadTouchTracker.Sink {

    interface Listener {
        /** The bottom screen's rectangle may have moved: place the video there. */
        void onLayoutChanged(PadLayout layout);

        void onPadReport(byte[] report);

        /** Touch for the bottom screen, already in pixels of the video stream. */
        void onVideoTouch(int action, int pointerId, int x, int y);

        void onMenu();
    }

    private static final int LABEL = Color.argb(230, 255, 255, 255);
    private static final int[] FACE_COLORS = {
            Color.rgb(98, 146, 255),  // X
            Color.rgb(255, 96, 100),  // A
            Color.rgb(255, 205, 70),  // B
            Color.rgb(70, 214, 130)}; // Y
    private static final long VIBRATION_MS = 15;

    private final Listener listener;
    private final PadTouchTracker tracker = new PadTouchTracker(this);
    private final Vibrator vibrator;
    private final boolean vibrate;
    private final int style;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressed = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private Path dpadPath;

    private byte[] lastReport;
    private int lastButtons;
    private int lastHat;

    /** What a gamepad on this phone is doing, only to draw it (it reaches the main phone on its own). */
    private int physicalButtons;
    private int physicalHat;
    private float physicalLx;
    private float physicalLy;
    private float physicalRx;
    private float physicalRy;

    GamepadView(Context context, Listener listener, boolean vibrate, int style) {
        super(context);
        this.listener = listener;
        this.vibrate = vibrate;
        this.style = style;
        this.vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        fill.setColor(Color.argb(38, 255, 255, 255));
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(Color.argb(120, 255, 255, 255));
        pressed.setColor(Color.argb(215, 138, 181, 255)); // the accent of the dark theme
        knob.setColor(Color.argb(105, 255, 255, 255));
        text.setColor(LABEL);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Fonts.semibold(context));
        arrow.setColor(Color.argb(170, 255, 255, 255));
        setHapticFeedbackEnabled(false);
    }

    PadLayout getLayout() {
        return tracker.getLayout();
    }

    void setStreamSize(int width, int height) {
        tracker.setStreamSize(width, height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) {
            return;
        }
        // Portrait only happens for a moment while the activity turns to landscape.
        PadLayout layout = w >= h ? PadLayout.compute(w, h, style) : null;
        tracker.setLayout(layout); // lifts any finger still down
        stroke.setStrokeWidth(Math.max(2f, 0.004f * h));
        dpadPath = layout != null ? buildDpadPath(layout) : null;
        publish();
        listener.onLayoutChanged(layout);
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int i;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                requestUnbufferedDispatch(e); // no waiting for the next frame: lower latency
                tracker.down(e.getPointerId(0), e.getX(0), e.getY(0));
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                i = e.getActionIndex();
                tracker.down(e.getPointerId(i), e.getX(i), e.getY(i));
                break;
            case MotionEvent.ACTION_MOVE:
                for (i = 0; i < e.getPointerCount(); i++) {
                    tracker.move(e.getPointerId(i), e.getX(i), e.getY(i));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                i = e.getActionIndex();
                tracker.up(e.getPointerId(i), e.getX(i), e.getY(i));
                break;
            case MotionEvent.ACTION_CANCEL:
                tracker.cancel();
                break;
            default:
                return true;
        }
        publish();
        invalidate();
        return true;
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) {
            // Notification shade, dialogs...: never leave a button held down on the main phone.
            tracker.cancel();
            publish();
            invalidate();
        }
    }

    /** Sends a report when the state changed; a short buzz for every new press. */
    void publish() {
        int buttons = tracker.getButtons();
        int hat = tracker.getHat();
        byte[] report = HidGamepad.report(buttons, hat, tracker.getLeftX(), tracker.getLeftY(),
                tracker.getRightX(), tracker.getRightY());
        if (lastReport != null && Arrays.equals(report, lastReport)) {
            return;
        }
        boolean newPress = (buttons & ~lastButtons) != 0 || (hat != HidGamepad.HAT_CENTER && hat != lastHat);
        lastReport = report;
        lastButtons = buttons;
        lastHat = hat;
        listener.onPadReport(report);
        if (newPress) {
            buzz();
        }
    }

    /** Lights up what the physical gamepad presses, as if it were pressed on the screen. */
    void setPhysicalState(int buttons, int hat, float lx, float ly, float rx, float ry) {
        if (buttons == physicalButtons && hat == physicalHat && lx == physicalLx && ly == physicalLy
                && rx == physicalRx && ry == physicalRy) {
            return;
        }
        physicalButtons = buttons;
        physicalHat = hat;
        physicalLx = lx;
        physicalLy = ly;
        physicalRx = rx;
        physicalRy = ry;
        invalidate();
    }

    /** The current state again, for when the main phone side becomes ready. */
    byte[] currentReport() {
        return HidGamepad.report(tracker.getButtons(), tracker.getHat(), tracker.getLeftX(), tracker.getLeftY(),
                tracker.getRightX(), tracker.getRightY());
    }

    @Override
    public void videoTouch(int action, int pointerId, int x, int y) {
        listener.onVideoTouch(action, pointerId, x, y);
    }

    @Override
    public void menuTapped() {
        buzz();
        listener.onMenu();
    }

    private void buzz() {
        if (!vibrate || vibrator == null) {
            return;
        }
        try {
            vibrator.vibrate(VIBRATION_MS);
        } catch (RuntimeException ignored) {
            // no vibrator or not allowed: the controls work anyway
        }
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        PadLayout l = tracker.getLayout();
        if (l == null) {
            return;
        }
        int buttons = tracker.getButtons() | physicalButtons;
        for (PadLayout.Box b : l.buttons) {
            drawBox(c, b, (buttons & b.mask) != 0);
        }
        drawBox(c, l.menu, tracker.isMenuPressed());
        drawDpad(c, l, tracker.getHat() != HidGamepad.HAT_CENTER ? tracker.getHat() : physicalHat);
        if (l.hasStick) {
            boolean touched = tracker.isStickActive();
            drawStick(c, l.stickX, l.stickY, l.stickR, touched ? tracker.getLeftX() : physicalLx,
                    touched ? tracker.getLeftY() : physicalLy, touched || physicalLx != 0f || physicalLy != 0f, null);
        }
        if (l.hasCStick) {
            boolean touched = tracker.isCStickActive();
            drawStick(c, l.cStickX, l.cStickY, l.cStickR, touched ? tracker.getRightX() : physicalRx,
                    touched ? tracker.getRightY() : physicalRy, touched || physicalRx != 0f || physicalRy != 0f,
                    l.style == PadLayout.STYLE_CONTROLLER ? null : "C");
        }
        for (int i = 0; i < 4; i++) {
            boolean on = (buttons & PadLayout.FACE_MASKS[i]) != 0;
            c.drawCircle(l.faceCx[i], l.faceCy[i], l.faceR, on ? pressed : fill);
            c.drawCircle(l.faceCx[i], l.faceCy[i], l.faceR, stroke);
            text.setColor(on ? Color.WHITE : FACE_COLORS[i]);
            text.setTextSize(0.95f * l.faceR);
            drawCentered(c, PadLayout.FACE_LABELS[i], l.faceCx[i], l.faceCy[i]);
        }
        text.setColor(LABEL);
    }

    private void drawBox(Canvas c, PadLayout.Box b, boolean on) {
        rect.set(b.left, b.top, b.right, b.bottom);
        float r = 0.35f * b.height();
        c.drawRoundRect(rect, r, r, on ? pressed : fill);
        c.drawRoundRect(rect, r, r, stroke);
        text.setColor(LABEL);
        float byHeight = 0.42f * b.height();
        float byWidth = b.width() / (0.68f * Math.max(2, b.label.length()));
        text.setTextSize(Math.min(byHeight, byWidth));
        drawCentered(c, b.label, b.centerX(), b.centerY());
    }

    private void drawStick(Canvas c, float cx, float cy, float r, float vx, float vy, boolean active, String label) {
        c.drawCircle(cx, cy, r, fill);
        c.drawCircle(cx, cy, r, stroke);
        float kr = 0.46f * r;
        float travel = r - 0.5f * kr;
        float kx = cx + vx * travel;
        float ky = cy + vy * travel;
        c.drawCircle(kx, ky, kr, active ? pressed : knob);
        c.drawCircle(kx, ky, kr, stroke);
        if (label != null) {
            text.setColor(LABEL);
            text.setTextSize(0.85f * kr);
            drawCentered(c, label, kx, ky);
        }
    }

    private void drawDpad(Canvas c, PadLayout l, int hat) {
        if (dpadPath == null) {
            return;
        }
        c.drawPath(dpadPath, fill);
        float a = l.dpadR;
        float t = 0.34f * a;
        float r = 0.12f * a;
        float x = l.dpadX;
        float y = l.dpadY;
        boolean up = hat == HidGamepad.HAT_UP || hat == HidGamepad.HAT_UP_LEFT || hat == HidGamepad.HAT_UP_RIGHT;
        boolean down = hat == HidGamepad.HAT_DOWN || hat == HidGamepad.HAT_DOWN_LEFT
                || hat == HidGamepad.HAT_DOWN_RIGHT;
        boolean left = hat == HidGamepad.HAT_LEFT || hat == HidGamepad.HAT_UP_LEFT
                || hat == HidGamepad.HAT_DOWN_LEFT;
        boolean right = hat == HidGamepad.HAT_RIGHT || hat == HidGamepad.HAT_UP_RIGHT
                || hat == HidGamepad.HAT_DOWN_RIGHT;
        if (up) {
            rect.set(x - t, y - a, x + t, y - 0.3f * t);
            c.drawRoundRect(rect, r, r, pressed);
        }
        if (down) {
            rect.set(x - t, y + 0.3f * t, x + t, y + a);
            c.drawRoundRect(rect, r, r, pressed);
        }
        if (left) {
            rect.set(x - a, y - t, x - 0.3f * t, y + t);
            c.drawRoundRect(rect, r, r, pressed);
        }
        if (right) {
            rect.set(x + 0.3f * t, y - t, x + a, y + t);
            c.drawRoundRect(rect, r, r, pressed);
        }
        c.drawPath(dpadPath, stroke);
        float s = 0.17f * a;
        float o = 0.66f * a;
        drawArrow(c, x, y - o, 0, s);
        drawArrow(c, x + o, y, 1, s);
        drawArrow(c, x, y + o, 2, s);
        drawArrow(c, x - o, y, 3, s);
    }

    /** Small triangle pointing up (0), right (1), down (2) or left (3). */
    private void drawArrow(Canvas c, float cx, float cy, int direction, float s) {
        path.reset();
        switch (direction) {
            case 0:
                path.moveTo(cx, cy - s);
                path.lineTo(cx + s, cy + 0.6f * s);
                path.lineTo(cx - s, cy + 0.6f * s);
                break;
            case 1:
                path.moveTo(cx + s, cy);
                path.lineTo(cx - 0.6f * s, cy + s);
                path.lineTo(cx - 0.6f * s, cy - s);
                break;
            case 2:
                path.moveTo(cx, cy + s);
                path.lineTo(cx - s, cy - 0.6f * s);
                path.lineTo(cx + s, cy - 0.6f * s);
                break;
            default:
                path.moveTo(cx - s, cy);
                path.lineTo(cx + 0.6f * s, cy - s);
                path.lineTo(cx + 0.6f * s, cy + s);
                break;
        }
        path.close();
        c.drawPath(path, arrow);
    }

    private void drawCentered(Canvas c, String s, float x, float y) {
        c.drawText(s, x, y - (text.descent() + text.ascent()) / 2f, text);
    }

    private static Path buildDpadPath(PadLayout l) {
        float a = l.dpadR;
        float t = 0.34f * a;
        float r = 0.12f * a;
        Path horizontal = new Path();
        horizontal.addRoundRect(new RectF(l.dpadX - a, l.dpadY - t, l.dpadX + a, l.dpadY + t), r, r,
                Path.Direction.CW);
        Path vertical = new Path();
        vertical.addRoundRect(new RectF(l.dpadX - t, l.dpadY - a, l.dpadX + t, l.dpadY + a), r, r,
                Path.Direction.CW);
        horizontal.op(vertical, Path.Op.UNION); // one outline, no darker center
        return horizontal;
    }
}

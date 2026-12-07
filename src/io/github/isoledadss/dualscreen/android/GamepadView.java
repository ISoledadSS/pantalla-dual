// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.View;

import java.util.Arrays;

import io.github.isoledadss.dualscreen.pad.HidGamepad;
import io.github.isoledadss.dualscreen.pad.PadCustom;
import io.github.isoledadss.dualscreen.pad.PadLayout;
import io.github.isoledadss.dualscreen.pad.PadTouchTracker;

/**
 * Covers the whole screen in emulator mode: draws the controls around the bottom screen (which
 * is a SurfaceView underneath, visible through this transparent view), turns touches on the
 * controls into HID reports and passes touches on the bottom screen to the main phone. In
 * controller mode there is no video: the whole screen is the gamepad.
 *
 * While editing, touches move and resize the controls instead: one finger drags a control, a
 * second finger pinches it bigger or smaller. Nothing reaches the main phone meanwhile.
 */
final class GamepadView extends View implements PadTouchTracker.Sink {

    interface Listener {
        /** The bottom screen's rectangle may have moved: place the video there. */
        void onLayoutChanged(PadLayout layout);

        void onPadReport(byte[] report);

        /** Touch for the bottom screen, already in pixels of the video stream. */
        void onVideoTouch(int action, int pointerId, int x, int y);

        void onMenu();

        /** While editing: a control was let go where the user wants it (save it). */
        void onEdited(int style, PadCustom custom);

        /** While editing: the control the bar's size buttons act on, or null. */
        void onSelected(String partId);
    }

    private static final int LABEL = Color.argb(230, 255, 255, 255);
    /** X, A, B, Y as on the 3DS (and the SNES). */
    private static final int[] FACE_COLORS = {
            Color.rgb(98, 146, 255),
            Color.rgb(255, 96, 100),
            Color.rgb(255, 205, 70),
            Color.rgb(70, 214, 130)};
    private static final int C_YELLOW = Color.rgb(255, 211, 77);
    private static final int TONE_BLUE = Color.rgb(110, 155, 255);
    private static final int TONE_GREEN = Color.rgb(94, 209, 143);
    private static final int EDIT = Color.rgb(138, 181, 255); // the accent of the dark theme
    private static final long VIBRATION_MS = 15;

    private final Listener listener;
    private final PadTouchTracker tracker = new PadTouchTracker(this);
    private final Vibrator vibrator;
    private final boolean vibrate;
    private final int style;
    private PadCustom custom;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressed = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint videoArea = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dashes = new DashPathEffect(new float[]{12f, 10f}, 0f);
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

    // Editing
    private boolean editing;
    /** Shows where the bottom screen goes, when there is no video behind (editing from the first page). */
    private boolean showVideoArea;
    private String selected;
    private int dragId = -1;
    private float grabDx;
    private float grabDy;
    private int pinchId = -1;
    private float pinchStart;
    private float scaleStart;

    GamepadView(Context context, Listener listener, boolean vibrate, int style, PadCustom custom) {
        super(context);
        this.listener = listener;
        this.vibrate = vibrate;
        this.style = PadLayout.validStyle(style);
        this.custom = custom == null ? PadCustom.NONE : custom;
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
        glyph.setStyle(Paint.Style.STROKE);
        glyph.setStrokeCap(Paint.Cap.ROUND);
        glyph.setStrokeJoin(Paint.Join.ROUND);
        outline.setStyle(Paint.Style.STROKE);
        videoArea.setColor(Color.argb(26, 255, 255, 255));
        setHapticFeedbackEnabled(false);
    }

    int getStyle() {
        return style;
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
        PadLayout layout = w >= h ? PadLayout.compute(w, h, style, custom) : null;
        setPadLayout(layout);
        publish();
        listener.onLayoutChanged(layout);
    }

    private void setPadLayout(PadLayout layout) {
        tracker.setLayout(layout); // lifts any finger still down
        if (layout != null) {
            stroke.setStrokeWidth(Math.max(2f, 0.004f * layout.height));
            outline.setStrokeWidth(Math.max(2f, 0.005f * layout.height));
        }
        dpadPath = layout != null ? buildDpadPath(layout) : null;
        invalidate();
    }

    // ------------------------------------------------------------------ editing

    /** Edit mode: touches move and resize; the main phone gets a released gamepad. */
    void setEditing(boolean on, boolean showVideoArea) {
        editing = on;
        this.showVideoArea = on && showVideoArea;
        selected = null;
        dragId = -1;
        pinchId = -1;
        tracker.cancel();
        publish();
        listener.onSelected(null);
        invalidate();
    }

    boolean isEditing() {
        return editing;
    }

    PadCustom getCustom() {
        return custom;
    }

    /** Places changed elsewhere (the editor): lay the controls out again. */
    void setCustom(PadCustom custom) {
        this.custom = custom == null ? PadCustom.NONE : custom;
        tracker.cancel();
        relayout();
        publish();
    }

    /** Lets go of everything, as if every finger lifted. */
    void releaseAll() {
        tracker.cancel();
        publish();
        invalidate();
    }

    /** Back to every control's default place and size. */
    void resetLayout() {
        custom = PadCustom.NONE;
        selected = null;
        relayout();
        listener.onSelected(null);
        listener.onEdited(style, custom);
    }

    /** The selected control, {@code factor} times bigger (within the allowed range). */
    void scaleSelected(float factor) {
        PadLayout l = tracker.getLayout();
        PadLayout.Part part = l == null || selected == null ? null : l.part(selected);
        if (part == null) {
            return;
        }
        place(part.id, part.cx, part.cy, currentScale(part.id) * factor);
        listener.onEdited(style, custom);
    }

    private float currentScale(String id) {
        PadCustom.Place p = custom.get(id);
        return p == null ? 1f : p.scale;
    }

    private void place(String id, float cx, float cy, float scale) {
        PadLayout l = tracker.getLayout();
        if (l == null) {
            return;
        }
        custom = custom.with(id, l.placeFor(cx, cy, scale));
        relayout();
    }

    private void relayout() {
        PadLayout l = tracker.getLayout();
        if (l != null) {
            setPadLayout(PadLayout.compute(l.width, l.height, style, custom));
        }
    }

    private boolean onEditTouch(MotionEvent e) {
        PadLayout l = tracker.getLayout();
        if (l == null) {
            return true;
        }
        int i = e.getActionIndex();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                PadLayout.Part part = l.partAt(e.getX(0), e.getY(0), 0.05f * l.height);
                selected = part == null ? null : part.id;
                if (part != null) {
                    dragId = e.getPointerId(0);
                    grabDx = e.getX(0) - part.cx;
                    grabDy = e.getY(0) - part.cy;
                    buzz();
                }
                listener.onSelected(selected);
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (dragId != -1 && pinchId == -1 && selected != null) {
                    pinchId = e.getPointerId(i);
                    pinchStart = fingerDistance(e);
                    scaleStart = currentScale(selected);
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                int di = e.findPointerIndex(dragId);
                PadLayout.Part part = selected == null ? null : l.part(selected);
                if (di < 0 || part == null) {
                    break;
                }
                if (pinchId != -1 && e.findPointerIndex(pinchId) >= 0 && pinchStart > 0f) {
                    place(part.id, part.cx, part.cy, scaleStart * fingerDistance(e) / pinchStart);
                } else {
                    place(part.id, e.getX(di) - grabDx, e.getY(di) - grabDy, currentScale(part.id));
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int id = e.getPointerId(i);
                if (id == pinchId) {
                    pinchId = -1;
                } else if (id == dragId) {
                    dragId = pinchId;
                    pinchId = -1;
                }
                regrab(e, i);
                listener.onEdited(style, custom);
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragId != -1) {
                    listener.onEdited(style, custom);
                }
                dragId = -1;
                pinchId = -1;
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    /** After a finger lifts, the one still dragging keeps the control where it is under it. */
    private void regrab(MotionEvent e, int liftedIndex) {
        PadLayout l = tracker.getLayout();
        PadLayout.Part part = l == null || selected == null ? null : l.part(selected);
        if (dragId == -1 || part == null) {
            return;
        }
        int di = e.findPointerIndex(dragId);
        if (di < 0 || di == liftedIndex) {
            dragId = -1;
            return;
        }
        grabDx = e.getX(di) - part.cx;
        grabDy = e.getY(di) - part.cy;
    }

    private float fingerDistance(MotionEvent e) {
        int a = e.findPointerIndex(dragId);
        int b = e.findPointerIndex(pinchId);
        if (a < 0 || b < 0) {
            return 0f;
        }
        return (float) Math.hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b));
    }

    // ------------------------------------------------------------------ playing

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (editing) {
            return onEditTouch(e);
        }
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
            dragId = -1;
            pinchId = -1;
            publish();
            invalidate();
        }
    }

    /** Sends a report when the state changed; a short buzz for every new press. */
    void publish() {
        byte[] report = currentReport();
        if (lastReport != null && Arrays.equals(report, lastReport)) {
            return;
        }
        int buttons = tracker.getPressed();
        int hat = tracker.getHat();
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
        if (showVideoArea && l.videoWidth > 0) {
            c.drawRect(l.videoLeft, l.videoTop, l.videoLeft + l.videoWidth, l.videoTop + l.videoHeight, videoArea);
        }
        int buttons = tracker.getPressed() | physicalButtons;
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
                    PadLayout.hasSmallCStick(l.style) ? "C" : null);
        }
        for (int i = 0; l.hasFace && i < 4; i++) {
            boolean on = (buttons & l.faceMasks[i]) != 0;
            c.drawCircle(l.faceCx[i], l.faceCy[i], l.faceR, on ? pressed : fill);
            c.drawCircle(l.faceCx[i], l.faceCy[i], l.faceR, stroke);
            drawFaceLabel(c, l, i, on);
        }
        text.setColor(LABEL);
        if (editing) {
            drawOutlines(c, l);
        }
    }

    private void drawFaceLabel(Canvas c, PadLayout l, int i, boolean on) {
        float x = l.faceCx[i];
        float y = l.faceCy[i];
        float r = l.faceR;
        switch (l.faceKind) {
            case PadLayout.FACE_PLAYSTATION:
                glyph.setColor(on ? Color.WHITE : LABEL);
                glyph.setStrokeWidth(Math.max(2f, 0.11f * r));
                drawShape(c, i, x, y, 0.42f * r);
                break;
            case PadLayout.FACE_N64_C:
                arrow.setColor(on ? Color.WHITE : C_YELLOW);
                drawArrow(c, x, y, i, 0.42f * r);
                arrow.setColor(Color.argb(170, 255, 255, 255));
                break;
            default:
                text.setColor(on ? Color.WHITE : FACE_COLORS[i]);
                text.setTextSize(0.95f * r);
                drawCentered(c, l.faceLabels[i], x, y);
                break;
        }
    }

    /** Triangle (top), circle (right), cross (bottom), square (left), drawn as outlines. */
    private void drawShape(Canvas c, int which, float x, float y, float s) {
        switch (which) {
            case 0:
                path.reset();
                path.moveTo(x, y - s);
                path.lineTo(x + 0.95f * s, y + 0.65f * s);
                path.lineTo(x - 0.95f * s, y + 0.65f * s);
                path.close();
                c.drawPath(path, glyph);
                break;
            case 1:
                c.drawCircle(x, y, 0.82f * s, glyph);
                break;
            case 2:
                float d = 0.72f * s;
                c.drawLine(x - d, y - d, x + d, y + d, glyph);
                c.drawLine(x - d, y + d, x + d, y - d, glyph);
                break;
            default:
                float h = 0.72f * s;
                c.drawRect(x - h, y - h, x + h, y + h, glyph);
                break;
        }
    }

    /** Each control's outline, the selected one solid. */
    private void drawOutlines(Canvas c, PadLayout l) {
        for (PadLayout.Part part : l.parts) {
            boolean on = part.id.equals(selected);
            outline.setColor(on ? EDIT : Color.argb(150, 138, 181, 255));
            outline.setPathEffect(on ? null : dashes);
            float pad = 0.012f * l.height;
            if (part.round) {
                c.drawCircle(part.cx, part.cy, part.halfWidth + pad, outline);
            } else {
                rect.set(part.cx - part.halfWidth - pad, part.cy - part.halfHeight - pad,
                        part.cx + part.halfWidth + pad, part.cy + part.halfHeight + pad);
                c.drawRoundRect(rect, 2f * pad, 2f * pad, outline);
            }
        }
        outline.setPathEffect(null);
    }

    private void drawBox(Canvas c, PadLayout.Box b, boolean on) {
        if (b.round) {
            float r = Math.min(b.width(), b.height()) / 2f;
            c.drawCircle(b.centerX(), b.centerY(), r, on ? pressed : fill);
            c.drawCircle(b.centerX(), b.centerY(), r, stroke);
            text.setColor(on ? Color.WHITE : tone(b.tone));
            text.setTextSize(0.95f * r);
            drawCentered(c, b.label, b.centerX(), b.centerY());
            return;
        }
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

    private static int tone(int tone) {
        switch (tone) {
            case PadLayout.TONE_BLUE:
                return TONE_BLUE;
            case PadLayout.TONE_GREEN:
                return TONE_GREEN;
            default:
                return LABEL;
        }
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

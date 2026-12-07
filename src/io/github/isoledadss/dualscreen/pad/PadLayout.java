// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.pad;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Geometry of the emulator screen with controls, in pixels of the secondary phone held in landscape:
 * the bottom screen (4:3) at the top center, SELECT / menu / START under it like the 3DS, and
 * two side columns. 3DS: L, ZL, circle pad and D-pad on the left; ZR, R, ABXY and C-stick on
 * the right. DS: L and a bigger D-pad on the left; R and bigger ABXY on the right.
 *
 * The controller layout (controller mode, no video) is a full gamepad laid out like a Switch Pro
 * or Xbox controller: left stick above and the D-pad further in, ABXY above and the right stick
 * further in, both pairs along the arc each thumb sweeps; L, ZL, ZR and R along the top edge,
 * SELECT, HOME and START in the middle, L3 and R3 in the bottom corners. Pure Java so the hit
 * testing can be checked off the phone.
 */
public final class PadLayout {

    /** 3DS: L, ZL, ZR, R, Circle Pad and C-Stick. DS: only L and R, bigger D-pad and ABXY. */
    public static final int STYLE_3DS = 0;
    public static final int STYLE_DS = 1;
    /** The whole screen is a gamepad: two sticks, D-pad, ABXY, four shoulders, L3/R3, HOME. */
    public static final int STYLE_CONTROLLER = 2;

    /** Width of each side column, relative to the screen height. */
    static final float SIDE = 0.37f;
    /** Minimum height of the strip under the bottom screen, relative to the screen height. */
    static final float STRIP = 0.20f;

    public static final class Box {
        public final float left;
        public final float top;
        public final float right;
        public final float bottom;
        public final int mask;
        public final String label;

        Box(float left, float top, float right, float bottom, int mask, String label) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.mask = mask;
            this.label = label;
        }

        public boolean contains(float x, float y, float margin) {
            return x >= left - margin && x <= right + margin && y >= top - margin && y <= bottom + margin;
        }

        public float centerX() {
            return (left + right) / 2f;
        }

        public float centerY() {
            return (top + bottom) / 2f;
        }

        public float width() {
            return right - left;
        }

        public float height() {
            return bottom - top;
        }
    }

    /** Face buttons in drawing order: X (top), A (right), B (bottom), Y (left), as on the 3DS. */
    public static final String[] FACE_LABELS = {"X", "A", "B", "Y"};
    public static final int[] FACE_MASKS = {
            HidGamepad.BUTTON_X, HidGamepad.BUTTON_A, HidGamepad.BUTTON_B, HidGamepad.BUTTON_Y};

    public final int width;
    public final int height;
    public final int style;
    public final boolean hasStick;
    public final boolean hasCStick;

    public final int videoLeft;
    public final int videoTop;
    public final int videoWidth;
    public final int videoHeight;

    public final float stickX;
    public final float stickY;
    public final float stickR;

    public final float cStickX;
    public final float cStickY;
    public final float cStickR;

    /** D-pad center and half extent of the cross. */
    public final float dpadX;
    public final float dpadY;
    public final float dpadR;

    /** Diamond center, distance from it to each button, and button radius. */
    public final float faceX;
    public final float faceY;
    public final float faceSpacing;
    public final float faceR;
    public final float[] faceCx = new float[4];
    public final float[] faceCy = new float[4];

    /** L, ZL, ZR, R, SELECT, START; with the controller layout also HOME, L3 and R3. */
    public final List<Box> buttons;
    public final Box menu;

    /**
     * Size of the main phone's virtual display for this screen: 4:3 like the 3DS and DS bottom
     * screens, width a multiple of 32 so both sides are multiples of 8 (friendly to encoders).
     */
    public static int[] videoSize(int screenWidth, int screenHeight) {
        int longSide = Math.max(screenWidth, screenHeight);
        int shortSide = Math.min(screenWidth, screenHeight);
        int side = Math.round(shortSide * SIDE);
        int strip = Math.round(shortSide * STRIP);
        int vw = longSide - 2 * side;
        if (vw * 3 / 4 > shortSide - strip) {
            vw = (shortSide - strip) * 4 / 3;
        }
        vw = Math.max(32, vw / 32 * 32);
        return new int[]{vw, vw * 3 / 4};
    }

    private PadLayout(int w, int h, int style) {
        width = w;
        height = h;
        this.style = style;
        if (style == STYLE_CONTROLLER) {
            hasStick = true;
            hasCStick = true;
            videoLeft = 0;
            videoTop = 0;
            videoWidth = 0;
            videoHeight = 0;
            // Sizes go by the short side, unless the screen is narrower than 16:9: then
            // everything shrinks to fit the width and sits centered vertically.
            float u = Math.min(h, w * 9f / 16f);
            float top = (h - u) / 2f;
            float edge = 0.03f * u;

            stickR = 0.18f * u;
            stickX = 0.34f * u;
            stickY = top + 0.44f * u;
            dpadR = 0.165f * u;
            dpadX = 0.66f * u;
            dpadY = top + 0.78f * u;

            faceSpacing = 0.13f * u;
            faceR = 0.62f * faceSpacing;
            faceX = w - 0.34f * u;
            faceY = top + 0.44f * u;
            cStickR = 0.15f * u;
            cStickX = w - 0.66f * u;
            cStickY = top + 0.78f * u;
            placeFace();

            List<Box> list = new ArrayList<Box>();
            float shTop = top + edge;
            float shBottom = top + 0.15f * u;
            float sw = 0.25f * u;
            float gap = 0.03f * u;
            list.add(new Box(edge, shTop, edge + sw, shBottom, HidGamepad.BUTTON_L1, "L"));
            list.add(new Box(edge + sw + gap, shTop, edge + 2 * sw + gap, shBottom, HidGamepad.BUTTON_L2, "ZL"));
            list.add(new Box(w - edge - 2 * sw - gap, shTop, w - edge - sw - gap, shBottom,
                    HidGamepad.BUTTON_R2, "ZR"));
            list.add(new Box(w - edge - sw, shTop, w - edge, shBottom, HidGamepad.BUTTON_R1, "R"));

            float cx = w / 2f;
            float rowTop = top + 0.31f * u;
            float rowBottom = top + 0.41f * u;
            list.add(new Box(cx - 0.27f * u, rowTop, cx - 0.11f * u, rowBottom, HidGamepad.BUTTON_SELECT, "SELECT"));
            list.add(new Box(cx + 0.11f * u, rowTop, cx + 0.27f * u, rowBottom, HidGamepad.BUTTON_START, "START"));
            list.add(new Box(cx - 0.07f * u, rowTop, cx + 0.07f * u, rowBottom, HidGamepad.BUTTON_MODE, "HOME"));
            float thumbTop = top + 0.84f * u;
            float thumbBottom = top + 0.95f * u;
            list.add(new Box(0.05f * u, thumbTop, 0.25f * u, thumbBottom, HidGamepad.BUTTON_THUMBL, "L3"));
            list.add(new Box(w - 0.25f * u, thumbTop, w - 0.05f * u, thumbBottom, HidGamepad.BUTTON_THUMBR, "R3"));
            buttons = Collections.unmodifiableList(list);
            menu = new Box(cx - 0.08f * u, shTop, cx + 0.08f * u, shBottom, 0, "···");
            return;
        }
        boolean ds = style == STYLE_DS;
        hasStick = !ds;
        hasCStick = !ds;
        int[] v = videoSize(w, h);
        videoWidth = v[0];
        videoHeight = v[1];
        videoLeft = (w - videoWidth) / 2;
        videoTop = 0;

        float col = videoLeft;
        float leftCx = col / 2f;
        float rightX0 = videoLeft + videoWidth;
        float rightCx = rightX0 + (w - rightX0) / 2f;
        float rightCol = w - rightX0;

        float gap = 0.05f * Math.min(col, rightCol);
        float shTop = 0.03f * h;
        float shBottom = shTop + 0.12f * h;
        List<Box> list = new ArrayList<Box>();
        if (ds) {
            list.add(new Box(gap, shTop, col - gap, shBottom, HidGamepad.BUTTON_L1, "L"));
            list.add(new Box(rightX0 + gap, shTop, w - gap, shBottom, HidGamepad.BUTTON_R1, "R"));
        } else {
            list.add(new Box(gap, shTop, col / 2f - gap / 2f, shBottom, HidGamepad.BUTTON_L1, "L"));
            list.add(new Box(col / 2f + gap / 2f, shTop, col - gap, shBottom, HidGamepad.BUTTON_L2, "ZL"));
            list.add(new Box(rightX0 + gap, shTop, rightX0 + rightCol / 2f - gap / 2f, shBottom,
                    HidGamepad.BUTTON_R2, "ZR"));
            list.add(new Box(rightX0 + rightCol / 2f + gap / 2f, shTop, w - gap, shBottom,
                    HidGamepad.BUTTON_R1, "R"));
        }

        stickR = ds ? 0f : Math.min(0.155f * h, 0.40f * col);
        stickX = leftCx;
        stickY = 0.40f * h;

        dpadR = ds ? Math.min(0.18f * h, 0.42f * col) : Math.min(0.15f * h, 0.40f * col);
        dpadX = leftCx;
        dpadY = ds ? 0.55f * h : 0.77f * h;

        faceSpacing = ds ? Math.min(0.14f * h, 0.28f * rightCol) : Math.min(0.125f * h, 0.28f * rightCol);
        faceR = 0.62f * faceSpacing;
        faceX = rightCx;
        faceY = ds ? 0.55f * h : 0.40f * h;
        placeFace();

        cStickR = ds ? 0f : Math.min(0.10f * h, 0.26f * rightCol);
        cStickX = rightCx;
        cStickY = 0.77f * h;

        float stripTop = videoTop + videoHeight;
        float stripH = h - stripTop;
        float bh = Math.min(0.10f * h, 0.55f * stripH);
        float by = stripTop + stripH / 2f;
        float bw = Math.min(0.18f * videoWidth, 2.2f * bh);
        float selectCx = videoLeft + 0.24f * videoWidth;
        float startCx = videoLeft + 0.76f * videoWidth;
        list.add(new Box(selectCx - bw / 2f, by - bh / 2f, selectCx + bw / 2f, by + bh / 2f,
                HidGamepad.BUTTON_SELECT, "SELECT"));
        list.add(new Box(startCx - bw / 2f, by - bh / 2f, startCx + bw / 2f, by + bh / 2f,
                HidGamepad.BUTTON_START, "START"));
        buttons = Collections.unmodifiableList(list);

        float mw = 1.3f * bh;
        float cx = videoLeft + videoWidth / 2f;
        menu = new Box(cx - mw / 2f, by - bh / 2f, cx + mw / 2f, by + bh / 2f, 0, "···");
    }

    /** The diamond around its center: X up, A right, B down, Y left. */
    private void placeFace() {
        faceCx[0] = faceX;
        faceCy[0] = faceY - faceSpacing; // X
        faceCx[1] = faceX + faceSpacing;
        faceCy[1] = faceY;               // A
        faceCx[2] = faceX;
        faceCy[2] = faceY + faceSpacing; // B
        faceCx[3] = faceX - faceSpacing;
        faceCy[3] = faceY;               // Y
    }

    /** Layout for a view of w x h pixels. Meant for landscape; portrait just looks odd. */
    public static PadLayout compute(int w, int h) {
        return compute(w, h, STYLE_3DS);
    }

    public static PadLayout compute(int w, int h, int style) {
        int s = style == STYLE_DS || style == STYLE_CONTROLLER ? style : STYLE_3DS;
        return new PadLayout(Math.max(1, w), Math.max(1, h), s);
    }

    public boolean inVideo(float x, float y) {
        return x >= videoLeft && x < videoLeft + videoWidth && y >= videoTop && y < videoTop + videoHeight;
    }
}

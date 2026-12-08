// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.pad;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Geometry of the on-screen controls, in pixels of the secondary phone held in landscape.
 *
 * Emulator mode: the bottom screen (4:3) at the top center, SELECT / menu / START under it like
 * the 3DS, and two side columns. 3DS: L, ZL, circle pad and D-pad on the left; ZR, R, ABXY and
 * C-stick on the right. DS: L and a bigger D-pad on the left; R and bigger ABXY on the right.
 *
 * Controller mode (no video), one layout per console, each laid out like its controller along
 * the arc each thumb sweeps:
 * - Switch: left stick above and the D-pad further in, ABXY above and the right stick further
 *   in; L, ZL, ZR and R along the top edge; −, HOME and + in the middle; L3 and R3 in the corners.
 * - PS1/PS2 (DualShock): the D-pad above and the left stick further in; △ ○ ✕ □ above and the
 *   right stick further in; L1, L2, R2 and R1 on top; SELECT, HOME and START; L3 and R3.
 * - PSP: D-pad above and the analog nub under it; △ ○ ✕ □; L and R; SELECT, HOME and START.
 * - N64: stick above and the D-pad further in; the four C buttons, B and the big A on the right;
 *   L, Z and R on top; START in the middle.
 * - 3DS: like the Switch's, with the small C-Stick and without L3/R3. DS: a big D-pad and ABXY,
 *   L and R, SELECT and START.
 * - Game Boy / Color: a big D-pad, B and A on a slant, SELECT and START. Game Boy Advance: the
 *   same with L and R.
 *
 * What each control sends follows what each family of emulators expects out of the box. Nintendo
 * layouts send buttons by their letter (A is KEYCODE_BUTTON_A wherever it sits), as Azahar, melonDS,
 * the Switch emulators and the Game Boy ones made for Android read them. PlayStation layouts send by position, as PPSSPP, DuckStation
 * and NetherSX2 read an Android gamepad: ✕ is BUTTON_A, ○ BUTTON_B, □ BUTTON_X and △ BUTTON_Y.
 * N64: A is BUTTON_A, B is BUTTON_X, Z is L2 and the C buttons push the right stick, as RetroArch
 * and Mupen64Plus FZ map them. Each emulator can still map it all differently.
 *
 * Every control can be moved and resized by the user ({@link PadCustom}): the layout puts it at
 * its default place and then where the user left it, kept inside the screen. Pure Java so the hit
 * testing can be checked off the phone.
 */
public final class PadLayout {

    /** 3DS: L, ZL, ZR, R, Circle Pad and C-Stick. DS: only L and R, bigger D-pad and ABXY. */
    public static final int STYLE_3DS = 0;
    public static final int STYLE_DS = 1;
    /** Controller mode, Switch layout. */
    public static final int STYLE_CONTROLLER = 2;
    public static final int STYLE_SWITCH = STYLE_CONTROLLER;
    public static final int STYLE_PSP = 3;
    public static final int STYLE_N64 = 4;
    /** PS1 and PS2: a DualShock. */
    public static final int STYLE_PS = 5;
    /** The 3DS and DS as whole-screen controllers, without the bottom screen. */
    public static final int STYLE_3DS_PAD = 6;
    public static final int STYLE_DS_PAD = 7;
    /** Game Boy and Game Boy Color. */
    public static final int STYLE_GB = 8;
    /** Game Boy Advance. */
    public static final int STYLE_GBA = 9;

    /** Face buttons with letters (Nintendo), with shapes (PlayStation), or the N64's C buttons. */
    public static final int FACE_NINTENDO = 0;
    public static final int FACE_PLAYSTATION = 1;
    public static final int FACE_N64_C = 2;

    /**
     * Not HID buttons: the N64's C buttons push the right stick all the way. They travel with the
     * buttons above the 16 bits of the report and become axes when the report is built.
     */
    public static final int RIGHT_UP = 1 << 16;
    public static final int RIGHT_RIGHT = 1 << 17;
    public static final int RIGHT_DOWN = 1 << 18;
    public static final int RIGHT_LEFT = 1 << 19;

    /** Colors some labels take, as on the console. */
    public static final int TONE_NONE = 0;
    public static final int TONE_BLUE = 1;
    public static final int TONE_GREEN = 2;

    /** Width of each side column, relative to the screen height. */
    static final float SIDE = 0.37f;
    /** Minimum height of the strip under the bottom screen, relative to the screen height. */
    static final float STRIP = 0.20f;

    public static final class Box {
        /** Stable name, for the user's changes: "l", "zl", "start", "menu"... */
        public final String id;
        public final float left;
        public final float top;
        public final float right;
        public final float bottom;
        public final int mask;
        public final String label;
        /** Drawn as a circle (the N64's A and B). */
        public final boolean round;
        public final int tone;

        Box(String id, float left, float top, float right, float bottom, int mask, String label, boolean round,
            int tone) {
            this.id = id;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.mask = mask;
            this.label = label;
            this.round = round;
            this.tone = tone;
        }

        Box(String id, float left, float top, float right, float bottom, int mask, String label) {
            this(id, left, top, right, bottom, mask, label, false, TONE_NONE);
        }

        public boolean contains(float x, float y, float margin) {
            if (round) {
                float r = Math.min(width(), height()) / 2f + margin;
                return Math.hypot(x - centerX(), y - centerY()) <= r;
            }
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

        /** The same button, centered at (cx, cy) and scaled. */
        Box moved(float cx, float cy, float scale) {
            float hw = width() * scale / 2f;
            float hh = height() * scale / 2f;
            return new Box(id, cx - hw, cy - hh, cx + hw, cy + hh, mask, label, round, tone);
        }
    }

    /** One thing the user can move: its name, its center and its half extent. */
    public static final class Part {
        public final String id;
        public final float cx;
        public final float cy;
        public final float halfWidth;
        public final float halfHeight;
        public final boolean round;

        Part(String id, float cx, float cy, float halfWidth, float halfHeight, boolean round) {
            this.id = id;
            this.cx = cx;
            this.cy = cy;
            this.halfWidth = halfWidth;
            this.halfHeight = halfHeight;
            this.round = round;
        }

        /** Inside it, or within {@code margin} of it. */
        public boolean contains(float x, float y, float margin) {
            if (round) {
                return Math.hypot(x - cx, y - cy) <= halfWidth + margin;
            }
            return Math.abs(x - cx) <= halfWidth + margin && Math.abs(y - cy) <= halfHeight + margin;
        }
    }

    /** Ids of the parts that are not buttons. */
    public static final String STICK = "stick";
    public static final String CSTICK = "cstick";
    public static final String DPAD = "dpad";
    public static final String FACE = "face";
    public static final String MENU = "menu";

    /** Nintendo face buttons in drawing order: X (top), A (right), B (bottom), Y (left). */
    public static final String[] FACE_LABELS = {"X", "A", "B", "Y"};
    public static final int[] FACE_MASKS = {
            HidGamepad.BUTTON_X, HidGamepad.BUTTON_A, HidGamepad.BUTTON_B, HidGamepad.BUTTON_Y};

    public final int width;
    public final int height;
    public final int style;
    public final boolean hasStick;
    public final boolean hasCStick;
    /** Four face buttons in a diamond; the Game Boys have A and B as buttons instead. */
    public final boolean hasFace;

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
    /** FACE_NINTENDO, FACE_PLAYSTATION or FACE_N64_C. */
    public final int faceKind;
    /** Top, right, bottom, left. */
    public final String[] faceLabels;
    public final int[] faceMasks;

    /** Shoulders, SELECT/START and the rest, in a fixed order per style. */
    public final List<Box> buttons;
    public final Box menu;
    /** Everything the user can move, in drawing order. */
    public final List<Part> parts;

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

    /**
     * The virtual screen without on-screen controls: the largest {@code ratioW:ratioH} rectangle
     * that fits in this screen, landscape, with both sides multiples of 8 and the ratio exact
     * (4:3 steps by 32 in width, 16:9 by 128).
     */
    public static int[] shapeSize(int screenWidth, int screenHeight, int ratioW, int ratioH) {
        int longSide = Math.max(screenWidth, screenHeight);
        int shortSide = Math.min(screenWidth, screenHeight);
        // w = ratioW * m: the height ratioH * m is a multiple of 8 when m is of a, the width when m is of b.
        int a = 8 / gcd(ratioH, 8);
        int b = 8 / gcd(ratioW, 8);
        int step = ratioW * (a / gcd(a, b) * b);
        int w = Math.min(longSide, shortSide * ratioW / ratioH) / step * step;
        w = Math.max(step, w);
        return new int[]{w, w / ratioW * ratioH};
    }

    /**
     * The density for a virtual screen of {@code width x height} that this screen shows enlarged or
     * shrunk to fit (1920x1080 on a 2756x1268 screen grows by 1.17). With this phone's own density
     * it would have fewer dp than this screen, and apps that lay out in dp would not fit where they
     * fit on this phone; scaled, a dp measures the same on both and text comes out its usual size.
     */
    public static int shapeDensity(int screenWidth, int screenHeight, int width, int height, int densityDpi) {
        int longSide = Math.max(screenWidth, screenHeight);
        int shortSide = Math.min(screenWidth, screenHeight);
        float magnify = Math.min(longSide / (float) Math.max(width, height),
                shortSide / (float) Math.min(width, height));
        return Math.max(120, Math.round(densityDpi / magnify));
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int t = a % b;
            a = b;
            b = t;
        }
        return a;
    }

    /** Default places, before the user's changes. */
    private static final class Draft {
        boolean stick;
        boolean cStick;
        boolean face = true;
        int videoLeft;
        int videoTop;
        int videoWidth;
        int videoHeight;
        float stickX;
        float stickY;
        float stickR;
        float cStickX;
        float cStickY;
        float cStickR;
        float dpadX;
        float dpadY;
        float dpadR;
        float faceX;
        float faceY;
        float faceSpacing;
        float faceR;
        int faceKind = FACE_NINTENDO;
        String[] faceLabels = FACE_LABELS;
        int[] faceMasks = FACE_MASKS;
        final List<Box> buttons = new ArrayList<Box>();
        Box menu;
    }

    private PadLayout(int w, int h, int style, PadCustom custom) {
        width = w;
        height = h;
        this.style = style;
        Draft d = new Draft();
        if (style == STYLE_3DS || style == STYLE_DS) {
            emulator(d, w, h, style == STYLE_DS);
        } else {
            controller(d, w, h, style);
        }

        // The user's places, kept inside the screen.
        Place p;
        if (d.stick && (p = place(custom, STICK, w, h)) != null) {
            d.stickR *= p.scale;
            d.stickX = clampCenter(p.x, d.stickR, w);
            d.stickY = clampCenter(p.y, d.stickR, h);
        }
        if (d.cStick && (p = place(custom, CSTICK, w, h)) != null) {
            d.cStickR *= p.scale;
            d.cStickX = clampCenter(p.x, d.cStickR, w);
            d.cStickY = clampCenter(p.y, d.cStickR, h);
        }
        if ((p = place(custom, DPAD, w, h)) != null) {
            d.dpadR *= p.scale;
            d.dpadX = clampCenter(p.x, d.dpadR, w);
            d.dpadY = clampCenter(p.y, d.dpadR, h);
        }
        if (d.face && (p = place(custom, FACE, w, h)) != null) {
            d.faceSpacing *= p.scale;
            d.faceR *= p.scale;
            float extent = d.faceSpacing + d.faceR;
            d.faceX = clampCenter(p.x, extent, w);
            d.faceY = clampCenter(p.y, extent, h);
        }
        List<Box> boxes = new ArrayList<Box>();
        for (Box b : d.buttons) {
            boxes.add(customized(b, custom, w, h));
        }
        Box m = customized(d.menu, custom, w, h);

        hasStick = d.stick;
        hasCStick = d.cStick;
        hasFace = d.face;
        videoLeft = d.videoLeft;
        videoTop = d.videoTop;
        videoWidth = d.videoWidth;
        videoHeight = d.videoHeight;
        stickX = d.stickX;
        stickY = d.stickY;
        stickR = d.stick ? d.stickR : 0f;
        cStickX = d.cStickX;
        cStickY = d.cStickY;
        cStickR = d.cStick ? d.cStickR : 0f;
        dpadX = d.dpadX;
        dpadY = d.dpadY;
        dpadR = d.dpadR;
        faceX = d.faceX;
        faceY = d.faceY;
        faceSpacing = d.faceSpacing;
        faceR = d.faceR;
        faceKind = d.faceKind;
        faceLabels = d.faceLabels;
        faceMasks = d.faceMasks;
        placeFace();
        buttons = Collections.unmodifiableList(boxes);
        menu = m;

        List<Part> list = new ArrayList<Part>();
        for (Box b : buttons) {
            list.add(new Part(b.id, b.centerX(), b.centerY(), b.width() / 2f, b.height() / 2f, b.round));
        }
        list.add(new Part(MENU, menu.centerX(), menu.centerY(), menu.width() / 2f, menu.height() / 2f, false));
        list.add(new Part(DPAD, dpadX, dpadY, dpadR, dpadR, true));
        if (hasStick) {
            list.add(new Part(STICK, stickX, stickY, stickR, stickR, true));
        }
        if (hasCStick) {
            list.add(new Part(CSTICK, cStickX, cStickY, cStickR, cStickR, true));
        }
        if (hasFace) {
            float extent = faceSpacing + faceR;
            list.add(new Part(FACE, faceX, faceY, extent, extent, true));
        }
        parts = Collections.unmodifiableList(list);
    }

    /** Emulator mode: the bottom screen at the top center, controls in the two columns. */
    private static void emulator(Draft d, int w, int h, boolean ds) {
        d.stick = !ds;
        d.cStick = !ds;
        int[] v = videoSize(w, h);
        d.videoWidth = v[0];
        d.videoHeight = v[1];
        d.videoLeft = (w - d.videoWidth) / 2;
        d.videoTop = 0;

        float col = d.videoLeft;
        float leftCx = col / 2f;
        float rightX0 = d.videoLeft + d.videoWidth;
        float rightCx = rightX0 + (w - rightX0) / 2f;
        float rightCol = w - rightX0;

        float gap = 0.05f * Math.min(col, rightCol);
        float shTop = 0.03f * h;
        float shBottom = shTop + 0.12f * h;
        if (ds) {
            d.buttons.add(new Box("l", gap, shTop, col - gap, shBottom, HidGamepad.BUTTON_L1, "L"));
            d.buttons.add(new Box("r", rightX0 + gap, shTop, w - gap, shBottom, HidGamepad.BUTTON_R1, "R"));
        } else {
            d.buttons.add(new Box("l", gap, shTop, col / 2f - gap / 2f, shBottom, HidGamepad.BUTTON_L1, "L"));
            d.buttons.add(new Box("zl", col / 2f + gap / 2f, shTop, col - gap, shBottom, HidGamepad.BUTTON_L2, "ZL"));
            d.buttons.add(new Box("zr", rightX0 + gap, shTop, rightX0 + rightCol / 2f - gap / 2f, shBottom,
                    HidGamepad.BUTTON_R2, "ZR"));
            d.buttons.add(new Box("r", rightX0 + rightCol / 2f + gap / 2f, shTop, w - gap, shBottom,
                    HidGamepad.BUTTON_R1, "R"));
        }

        d.stickR = ds ? 0f : Math.min(0.155f * h, 0.40f * col);
        d.stickX = leftCx;
        d.stickY = 0.40f * h;

        d.dpadR = ds ? Math.min(0.18f * h, 0.42f * col) : Math.min(0.15f * h, 0.40f * col);
        d.dpadX = leftCx;
        d.dpadY = ds ? 0.55f * h : 0.77f * h;

        d.faceSpacing = ds ? Math.min(0.14f * h, 0.28f * rightCol) : Math.min(0.125f * h, 0.28f * rightCol);
        d.faceR = 0.62f * d.faceSpacing;
        d.faceX = rightCx;
        d.faceY = ds ? 0.55f * h : 0.40f * h;

        d.cStickR = ds ? 0f : Math.min(0.10f * h, 0.26f * rightCol);
        d.cStickX = rightCx;
        d.cStickY = 0.77f * h;

        float stripTop = d.videoTop + d.videoHeight;
        float stripH = h - stripTop;
        float bh = Math.min(0.10f * h, 0.55f * stripH);
        float by = stripTop + stripH / 2f;
        float bw = Math.min(0.18f * d.videoWidth, 2.2f * bh);
        float selectCx = d.videoLeft + 0.24f * d.videoWidth;
        float startCx = d.videoLeft + 0.76f * d.videoWidth;
        d.buttons.add(new Box("select", selectCx - bw / 2f, by - bh / 2f, selectCx + bw / 2f, by + bh / 2f,
                HidGamepad.BUTTON_SELECT, "SELECT"));
        d.buttons.add(new Box("start", startCx - bw / 2f, by - bh / 2f, startCx + bw / 2f, by + bh / 2f,
                HidGamepad.BUTTON_START, "START"));

        float mw = 1.3f * bh;
        float cx = d.videoLeft + d.videoWidth / 2f;
        d.menu = new Box(MENU, cx - mw / 2f, by - bh / 2f, cx + mw / 2f, by + bh / 2f, 0, "···");
    }

    /** Controller mode: the whole screen is the controller of one console. */
    private static void controller(Draft d, int w, int h, int style) {
        // Sizes go by the short side, unless the screen is narrower than 16:9: then
        // everything shrinks to fit the width and sits centered vertically.
        float u = Math.min(h, w * 9f / 16f);
        float top = (h - u) / 2f;
        float edge = 0.03f * u;
        float cx = w / 2f;

        // Upper row of each hand, and the lower one further in.
        float upperY = top + 0.44f * u;
        float lowerY = top + 0.78f * u;
        float outerLeft = 0.34f * u;
        float innerLeft = 0.66f * u;
        float outerRight = w - 0.34f * u;
        float innerRight = w - 0.66f * u;

        float shTop = top + edge;
        float shBottom = top + 0.15f * u;
        float sw = 0.25f * u;
        float gap = 0.03f * u;
        float rowTop = top + 0.31f * u;
        float rowBottom = top + 0.41f * u;
        float thumbTop = top + 0.84f * u;
        float thumbBottom = top + 0.95f * u;
        d.menu = new Box(MENU, cx - 0.08f * u, shTop, cx + 0.08f * u, shBottom, 0, "···");

        d.faceSpacing = 0.13f * u;
        d.faceR = 0.62f * d.faceSpacing;
        d.faceX = outerRight;
        d.faceY = upperY;

        switch (style) {
            case STYLE_PS:
                d.stick = true;
                d.cStick = true;
                d.dpadX = outerLeft;
                d.dpadY = upperY;
                d.dpadR = 0.165f * u;
                d.stickX = innerLeft;
                d.stickY = lowerY;
                d.stickR = 0.155f * u;
                d.cStickX = innerRight;
                d.cStickY = lowerY;
                d.cStickR = 0.155f * u;
                playStationFace(d);
                fourShoulders(d, w, shTop, shBottom, edge, sw, gap, "L1", "L2", "R2", "R1");
                middleRow(d, cx, u, rowTop, rowBottom, "SELECT", "START");
                thumbs(d, w, u, thumbTop, thumbBottom);
                break;
            case STYLE_PSP:
                d.stick = true;
                d.dpadX = outerLeft;
                d.dpadY = upperY;
                d.dpadR = 0.165f * u;
                d.stickX = 0.36f * u;
                d.stickY = top + 0.80f * u;
                d.stickR = 0.13f * u;
                playStationFace(d);
                twoShoulders(d, w, u, shTop, shBottom, edge);
                middleRow(d, cx, u, rowTop, rowBottom, "SELECT", "START");
                break;
            case STYLE_N64:
                d.stick = true;
                d.stickX = outerLeft;
                d.stickY = upperY;
                d.stickR = 0.18f * u;
                d.dpadX = innerLeft;
                d.dpadY = lowerY;
                d.dpadR = 0.15f * u;
                d.faceKind = FACE_N64_C;
                d.faceLabels = new String[]{"C↑", "C→", "C↓", "C←"};
                d.faceMasks = new int[]{RIGHT_UP, RIGHT_RIGHT, RIGHT_DOWN, RIGHT_LEFT};
                d.faceSpacing = 0.105f * u;
                d.faceR = 0.065f * u;
                d.faceX = w - 0.30f * u;
                d.faceY = top + 0.40f * u;
                d.buttons.add(new Box("l", edge, shTop, edge + sw, shBottom, HidGamepad.BUTTON_L1, "L"));
                d.buttons.add(new Box("z", edge + sw + gap, shTop, edge + 2 * sw + gap, shBottom,
                        HidGamepad.BUTTON_L2, "Z"));
                d.buttons.add(new Box("r", w - edge - sw, shTop, w - edge, shBottom, HidGamepad.BUTTON_R1, "R"));
                d.buttons.add(new Box("start", cx - 0.08f * u, rowTop, cx + 0.08f * u, rowBottom,
                        HidGamepad.BUTTON_START, "START"));
                d.buttons.add(round("a", w - 0.44f * u, top + 0.76f * u, 0.095f * u, HidGamepad.BUTTON_A, "A",
                        TONE_BLUE));
                d.buttons.add(round("b", w - 0.64f * u, top + 0.58f * u, 0.085f * u, HidGamepad.BUTTON_X, "B",
                        TONE_GREEN));
                break;
            case STYLE_3DS_PAD:
                d.stick = true;
                d.cStick = true;
                d.stickX = outerLeft;
                d.stickY = upperY;
                d.stickR = 0.18f * u;
                d.dpadX = innerLeft;
                d.dpadY = lowerY;
                d.dpadR = 0.165f * u;
                d.cStickX = innerRight;
                d.cStickY = lowerY;
                d.cStickR = 0.12f * u;
                fourShoulders(d, w, shTop, shBottom, edge, sw, gap, "L", "ZL", "ZR", "R");
                middleRow(d, cx, u, rowTop, rowBottom, "SELECT", "START");
                break;
            case STYLE_DS_PAD:
                d.dpadX = 0.40f * u;
                d.dpadY = top + 0.52f * u;
                d.dpadR = 0.21f * u;
                d.faceSpacing = 0.15f * u;
                d.faceR = 0.62f * d.faceSpacing;
                d.faceX = w - 0.40f * u;
                d.faceY = top + 0.52f * u;
                twoShoulders(d, w, u, shTop, shBottom, edge);
                bottomRow(d, cx, u, top);
                break;
            case STYLE_GB:
            case STYLE_GBA:
                boolean advance = style == STYLE_GBA;
                d.face = false;
                d.dpadX = (advance ? 0.40f : 0.42f) * u;
                d.dpadY = top + 0.52f * u;
                d.dpadR = (advance ? 0.20f : 0.21f) * u;
                if (advance) {
                    twoShoulders(d, w, u, shTop, shBottom, edge);
                }
                bottomRow(d, cx, u, top);
                // A up and to the right, B down and to the left, as on the console.
                float r = (advance ? 0.115f : 0.12f) * u;
                d.buttons.add(round("a", w - (advance ? 0.34f : 0.36f) * u, top + (advance ? 0.46f : 0.44f) * u, r,
                        HidGamepad.BUTTON_A, "A", TONE_NONE));
                d.buttons.add(round("b", w - (advance ? 0.60f : 0.64f) * u, top + (advance ? 0.58f : 0.60f) * u, r,
                        HidGamepad.BUTTON_B, "B", TONE_NONE));
                // Nothing goes in the diamond; it sits where a finger never lands, out of the way.
                d.faceX = w / 2f;
                d.faceY = top + 0.5f * u;
                d.faceSpacing = 0f;
                d.faceR = 0f;
                break;
            default: // Switch
                d.stick = true;
                d.cStick = true;
                d.stickX = outerLeft;
                d.stickY = upperY;
                d.stickR = 0.18f * u;
                d.dpadX = innerLeft;
                d.dpadY = lowerY;
                d.dpadR = 0.165f * u;
                d.cStickX = innerRight;
                d.cStickY = lowerY;
                d.cStickR = 0.15f * u;
                fourShoulders(d, w, shTop, shBottom, edge, sw, gap, "L", "ZL", "ZR", "R");
                middleRow(d, cx, u, rowTop, rowBottom, "−", "+");
                thumbs(d, w, u, thumbTop, thumbBottom);
                break;
        }
    }

    /** △ ○ ✕ □, sent by position as PlayStation emulators read an Android gamepad. */
    private static void playStationFace(Draft d) {
        d.faceKind = FACE_PLAYSTATION;
        d.faceLabels = new String[]{"△", "○", "✕", "□"};
        d.faceMasks = new int[]{HidGamepad.BUTTON_Y, HidGamepad.BUTTON_B, HidGamepad.BUTTON_A, HidGamepad.BUTTON_X};
    }

    private static void fourShoulders(Draft d, int w, float top, float bottom, float edge, float sw, float gap,
                                      String l1, String l2, String r2, String r1) {
        d.buttons.add(new Box("l", edge, top, edge + sw, bottom, HidGamepad.BUTTON_L1, l1));
        d.buttons.add(new Box("zl", edge + sw + gap, top, edge + 2 * sw + gap, bottom, HidGamepad.BUTTON_L2, l2));
        d.buttons.add(new Box("zr", w - edge - 2 * sw - gap, top, w - edge - sw - gap, bottom,
                HidGamepad.BUTTON_R2, r2));
        d.buttons.add(new Box("r", w - edge - sw, top, w - edge, bottom, HidGamepad.BUTTON_R1, r1));
    }

    /** L and R alone, wide, at the corners. */
    private static void twoShoulders(Draft d, int w, float u, float top, float bottom, float edge) {
        float lw = 0.40f * u;
        d.buttons.add(new Box("l", edge, top, edge + lw, bottom, HidGamepad.BUTTON_L1, "L"));
        d.buttons.add(new Box("r", w - edge - lw, top, w - edge, bottom, HidGamepad.BUTTON_R1, "R"));
    }

    /** SELECT and START side by side at the bottom center, as on the DS and the Game Boys. */
    private static void bottomRow(Draft d, float cx, float u, float top) {
        float y0 = top + 0.80f * u;
        float y1 = top + 0.90f * u;
        d.buttons.add(new Box("select", cx - 0.22f * u, y0, cx - 0.04f * u, y1, HidGamepad.BUTTON_SELECT, "SELECT"));
        d.buttons.add(new Box("start", cx + 0.04f * u, y0, cx + 0.22f * u, y1, HidGamepad.BUTTON_START, "START"));
    }

    /** SELECT, START and HOME between the hands. */
    private static void middleRow(Draft d, float cx, float u, float top, float bottom, String select, String start) {
        d.buttons.add(new Box("select", cx - 0.27f * u, top, cx - 0.11f * u, bottom, HidGamepad.BUTTON_SELECT, select));
        d.buttons.add(new Box("start", cx + 0.11f * u, top, cx + 0.27f * u, bottom, HidGamepad.BUTTON_START, start));
        d.buttons.add(new Box("home", cx - 0.07f * u, top, cx + 0.07f * u, bottom, HidGamepad.BUTTON_MODE, "HOME"));
    }

    private static void thumbs(Draft d, int w, float u, float top, float bottom) {
        d.buttons.add(new Box("l3", 0.05f * u, top, 0.25f * u, bottom, HidGamepad.BUTTON_THUMBL, "L3"));
        d.buttons.add(new Box("r3", w - 0.25f * u, top, w - 0.05f * u, bottom, HidGamepad.BUTTON_THUMBR, "R3"));
    }

    private static Box round(String id, float cx, float cy, float r, int mask, String label, int tone) {
        return new Box(id, cx - r, cy - r, cx + r, cy + r, mask, label, true, tone);
    }

    // ------------------------------------------------------------------ the user's places

    private static final class Place {
        final float x;
        final float y;
        final float scale;

        Place(float x, float y, float scale) {
            this.x = x;
            this.y = y;
            this.scale = scale;
        }
    }

    /** The user's place for {@code id}, in pixels, or null if it was never moved. */
    private static Place place(PadCustom custom, String id, int w, int h) {
        PadCustom.Place p = custom == null ? null : custom.get(id);
        if (p == null) {
            return null;
        }
        return new Place(p.x * w, p.y * h, p.scale);
    }

    private static Box customized(Box b, PadCustom custom, int w, int h) {
        Place p = place(custom, b.id, w, h);
        if (p == null) {
            return b;
        }
        float hw = b.width() * p.scale / 2f;
        float hh = b.height() * p.scale / 2f;
        return b.moved(clampCenter(p.x, hw, w), clampCenter(p.y, hh, h), p.scale);
    }

    /** A center that keeps something of this half size inside 0..size (centered if it cannot fit). */
    static float clampCenter(float c, float half, int size) {
        if (2f * half >= size) {
            return size / 2f;
        }
        return Math.max(half, Math.min(size - half, c));
    }

    /** The diamond around its center: top, right, bottom, left. */
    private void placeFace() {
        faceCx[0] = faceX;
        faceCy[0] = faceY - faceSpacing;
        faceCx[1] = faceX + faceSpacing;
        faceCy[1] = faceY;
        faceCx[2] = faceX;
        faceCy[2] = faceY + faceSpacing;
        faceCx[3] = faceX - faceSpacing;
        faceCy[3] = faceY;
    }

    // ------------------------------------------------------------------ queries

    /** Layout for a view of w x h pixels. Meant for landscape; portrait just looks odd. */
    public static PadLayout compute(int w, int h) {
        return compute(w, h, STYLE_3DS);
    }

    public static PadLayout compute(int w, int h, int style) {
        return compute(w, h, style, PadCustom.NONE);
    }

    public static PadLayout compute(int w, int h, int style, PadCustom custom) {
        return new PadLayout(Math.max(1, w), Math.max(1, h), validStyle(style), custom);
    }

    public static int validStyle(int style) {
        return style >= STYLE_3DS && style <= STYLE_GBA ? style : STYLE_3DS;
    }

    /** Styles for controller mode (the whole screen, no bottom screen). */
    public static boolean isControllerStyle(int style) {
        return style >= STYLE_SWITCH && style <= STYLE_GBA;
    }

    /** The 3DS's small C-Stick, in emulator mode or as a controller. */
    public static boolean hasSmallCStick(int style) {
        return style == STYLE_3DS || style == STYLE_3DS_PAD;
    }

    public boolean inVideo(float x, float y) {
        return x >= videoLeft && x < videoLeft + videoWidth && y >= videoTop && y < videoTop + videoHeight;
    }

    public Part part(String id) {
        for (Part p : parts) {
            if (p.id.equals(id)) {
                return p;
            }
        }
        return null;
    }

    /**
     * The part under (x, y) to move: one it is inside of, the smallest if several; else the
     * nearest within {@code reach} of its edge; null if none.
     */
    public Part partAt(float x, float y, float reach) {
        Part best = null;
        float bestSize = Float.MAX_VALUE;
        for (Part p : parts) {
            if (p.contains(x, y, 0f)) {
                float size = p.halfWidth * p.halfHeight;
                if (size < bestSize) {
                    bestSize = size;
                    best = p;
                }
            }
        }
        if (best != null) {
            return best;
        }
        float bestD = Float.MAX_VALUE;
        for (Part p : parts) {
            if (p.contains(x, y, reach)) {
                float d = (float) Math.hypot(x - p.cx, y - p.cy) - Math.max(p.halfWidth, p.halfHeight);
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
        }
        return best;
    }

    /** The user's change to {@code id}, from where its center should be and how big it should be. */
    public PadCustom.Place placeFor(float cx, float cy, float scale) {
        return new PadCustom.Place(cx / width, cy / height, scale);
    }
}

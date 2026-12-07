// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.pad;

import java.util.ArrayList;
import java.util.List;

/** Checks of the console layouts and of the user's places; called from SelfTest. */
public final class LayoutChecks {

    public interface Check {
        void check(boolean condition, String what);
    }

    private static final int[][] SCREENS = {{1920, 1080}, {2400, 1080}, {2340, 1080}, {1280, 720}, {2560, 1440},
            {1600, 1200}};

    private LayoutChecks() {
    }

    public static void run(Check c) {
        for (int style : new int[]{PadLayout.STYLE_SWITCH, PadLayout.STYLE_PSP, PadLayout.STYLE_N64,
                PadLayout.STYLE_PS, PadLayout.STYLE_3DS_PAD, PadLayout.STYLE_DS_PAD, PadLayout.STYLE_GB,
                PadLayout.STYLE_GBA}) {
            for (int[] sc : SCREENS) {
                apart(c, PadLayout.compute(sc[0], sc[1], style), sc);
            }
        }
        labelsAndOutputs(c);
        nintendoPads(c);
        n64(c);
        custom(c);
        moved(c);
    }

    /** Everything inside the screen and nothing on top of anything else. */
    private static void apart(Check c, PadLayout l, int[] sc) {
        String where = " (" + PadEditorName.of(l.style) + ", " + sc[0] + "x" + sc[1] + ")";
        List<float[]> circles = new ArrayList<float[]>();
        circles.add(new float[]{l.dpadX, l.dpadY, l.dpadR});
        if (l.hasStick) {
            circles.add(new float[]{l.stickX, l.stickY, l.stickR});
        }
        if (l.hasCStick) {
            circles.add(new float[]{l.cStickX, l.cStickY, l.cStickR});
        }
        for (int k = 0; l.hasFace && k < 4; k++) {
            circles.add(new float[]{l.faceCx[k], l.faceCy[k], l.faceR});
        }
        List<PadLayout.Box> boxes = new ArrayList<PadLayout.Box>();
        for (PadLayout.Box b : l.buttons) {
            if (b.round) {
                circles.add(new float[]{b.centerX(), b.centerY(), b.width() / 2f});
            } else {
                boxes.add(b);
            }
        }
        boxes.add(l.menu);
        boolean ok = l.videoWidth == 0;
        for (float[] a : circles) {
            ok &= a[0] - a[2] >= 0 && a[0] + a[2] <= l.width && a[1] - a[2] >= 0 && a[1] + a[2] <= l.height;
            for (PadLayout.Box b : boxes) {
                float dx = Math.max(Math.max(b.left - a[0], 0f), a[0] - b.right);
                float dy = Math.max(Math.max(b.top - a[1], 0f), a[1] - b.bottom);
                ok &= Math.hypot(dx, dy) >= a[2];
            }
        }
        for (int i = 0; i < circles.size(); i++) {
            for (int j = i + 1; j < circles.size(); j++) {
                float[] a = circles.get(i);
                float[] b = circles.get(j);
                ok &= Math.hypot(a[0] - b[0], a[1] - b[1]) >= a[2] + b[2];
            }
        }
        for (int i = 0; i < boxes.size(); i++) {
            PadLayout.Box a = boxes.get(i);
            ok &= a.left >= 0 && a.right <= l.width && a.top >= 0 && a.bottom <= l.height;
            for (int j = i + 1; j < boxes.size(); j++) {
                PadLayout.Box b = boxes.get(j);
                ok &= a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top;
            }
        }
        c.check(ok, "todo dentro de la pantalla y nada encima de otra cosa" + where);
        boolean ids = true;
        List<String> seen = new ArrayList<String>();
        for (PadLayout.Part p : l.parts) {
            ids &= PadCustom.validId(p.id) && !seen.contains(p.id);
            seen.add(p.id);
        }
        c.check(ids, "cada parte con un nombre válido y único" + where);
    }

    private static String labels(PadLayout l) {
        StringBuilder sb = new StringBuilder();
        for (PadLayout.Box b : l.buttons) {
            sb.append(b.label).append(' ');
        }
        return sb.toString().trim();
    }

    private static void labelsAndOutputs(Check c) {
        PadLayout sw = PadLayout.compute(1920, 1080, PadLayout.STYLE_SWITCH);
        c.check(labels(sw).equals("L ZL ZR R − + HOME L3 R3") && sw.faceKind == PadLayout.FACE_NINTENDO
                && sw.hasStick && sw.hasCStick, "Switch: botones, letras y dos sticks: " + labels(sw));

        PadLayout ps = PadLayout.compute(1920, 1080, PadLayout.STYLE_PS);
        c.check(labels(ps).equals("L1 L2 R2 R1 SELECT START HOME L3 R3") && ps.hasStick && ps.hasCStick,
                "PS1/PS2: botones y dos sticks: " + labels(ps));
        c.check(ps.dpadY < ps.stickY && ps.dpadX < ps.stickX && ps.faceY < ps.cStickY,
                "PS1/PS2: cruceta arriba y stick adentro, como el DualShock");
        c.check(ps.faceKind == PadLayout.FACE_PLAYSTATION
                        && ps.faceMasks[0] == HidGamepad.BUTTON_Y && ps.faceMasks[1] == HidGamepad.BUTTON_B
                        && ps.faceMasks[2] == HidGamepad.BUTTON_A && ps.faceMasks[3] == HidGamepad.BUTTON_X,
                "PS1/PS2: ✕ manda A, ○ B, □ X y △ Y, por posición");

        PadLayout psp = PadLayout.compute(1920, 1080, PadLayout.STYLE_PSP);
        c.check(labels(psp).equals("L R SELECT START HOME") && psp.hasStick && !psp.hasCStick
                && psp.faceKind == PadLayout.FACE_PLAYSTATION, "PSP: L, R, SELECT, START, HOME y un solo stick");
        c.check(psp.stickY > psp.dpadY, "PSP: el stick debajo de la cruceta");

        int[] masks = {HidGamepad.BUTTON_L1, HidGamepad.BUTTON_L2, HidGamepad.BUTTON_R2, HidGamepad.BUTTON_R1,
                HidGamepad.BUTTON_SELECT, HidGamepad.BUTTON_START, HidGamepad.BUTTON_MODE,
                HidGamepad.BUTTON_THUMBL, HidGamepad.BUTTON_THUMBR};
        PadTouchTracker t = tracker();
        t.setLayout(ps);
        boolean each = true;
        for (int i = 0; i < ps.buttons.size(); i++) {
            PadLayout.Box b = ps.buttons.get(i);
            t.down(1, b.centerX(), b.centerY());
            each &= t.getButtons() == masks[i];
            t.up(1, b.centerX(), b.centerY());
        }
        t.down(2, ps.faceCx[2], ps.faceCy[2]);
        each &= t.getButtons() == HidGamepad.BUTTON_A;
        t.cancel();
        c.check(each, "PS1/PS2: cada botón y ✕ mandan lo suyo");
    }

    private static void nintendoPads(Check c) {
        PadLayout three = PadLayout.compute(1920, 1080, PadLayout.STYLE_3DS_PAD);
        c.check(labels(three).equals("L ZL ZR R SELECT START HOME") && three.hasStick && three.hasCStick
                        && three.faceKind == PadLayout.FACE_NINTENDO && three.videoWidth == 0
                        && three.cStickR < three.stickR && PadLayout.hasSmallCStick(three.style),
                "3DS como mando: Circle Pad, C-Stick chico y sin pantalla de abajo: " + labels(three));
        PadLayout ds = PadLayout.compute(1920, 1080, PadLayout.STYLE_DS_PAD);
        PadLayout dsEmu = PadLayout.compute(1920, 1080, PadLayout.STYLE_DS);
        c.check(labels(ds).equals("L R SELECT START") && !ds.hasStick && !ds.hasCStick && ds.videoWidth == 0
                && ds.dpadR > dsEmu.dpadR, "DS como mando: cruceta más grande que en el modo emulador");

        PadLayout gb = PadLayout.compute(1920, 1080, PadLayout.STYLE_GB);
        PadLayout gba = PadLayout.compute(1920, 1080, PadLayout.STYLE_GBA);
        c.check(labels(gb).equals("SELECT START A B") && !gb.hasFace && !gb.hasStick && !gb.hasCStick,
                "Game Boy: cruceta, A, B, SELECT y START: " + labels(gb));
        c.check(labels(gba).equals("L R SELECT START A B") && !gba.hasFace, "GBA: además L y R: " + labels(gba));
        boolean noFace = true;
        for (PadLayout.Part part : gb.parts) {
            noFace &= !part.id.equals(PadLayout.FACE);
        }
        c.check(noFace, "Game Boy: sin rombo que mover");
        PadLayout.Box a = gb.buttons.get(2);
        PadLayout.Box b = gb.buttons.get(3);
        c.check(a.round && b.round && a.centerX() > b.centerX() && a.centerY() < b.centerY(),
                "Game Boy: A arriba a la derecha y B abajo a la izquierda");
        PadTouchTracker t = tracker();
        t.setLayout(gb);
        t.down(1, a.centerX(), a.centerY());
        t.down(2, b.centerX(), b.centerY());
        t.down(3, gb.dpadX - 0.7f * gb.dpadR, gb.dpadY);
        c.check(t.getButtons() == (HidGamepad.BUTTON_A | HidGamepad.BUTTON_B) && t.getHat() == HidGamepad.HAT_LEFT,
                "Game Boy: A, B y la cruceta, por letra");
        t.cancel();
        t.down(4, gb.faceX, gb.faceY);
        c.check(t.getButtons() == 0 && t.getHat() == HidGamepad.HAT_CENTER, "Game Boy: el centro no aprieta nada");
        t.cancel();
    }

    private static void n64(Check c) {
        for (int[] sc : SCREENS) {
            PadLayout l = PadLayout.compute(sc[0], sc[1], PadLayout.STYLE_N64);
            c.check(labels(l).equals("L Z R START A B") && l.hasStick && !l.hasCStick
                    && l.faceKind == PadLayout.FACE_N64_C, "N64: L, Z, R, START, A, B y los botones C (" + sc[0] + ")");
        }
        PadLayout l = PadLayout.compute(1920, 1080, PadLayout.STYLE_N64);
        PadLayout.Box a = l.buttons.get(4);
        PadLayout.Box b = l.buttons.get(5);
        c.check(a.round && b.round && a.width() > b.width() && a.tone == PadLayout.TONE_BLUE
                && b.tone == PadLayout.TONE_GREEN, "N64: A redondo y más grande que B");
        PadTouchTracker t = tracker();
        t.setLayout(l);
        t.down(1, a.centerX(), a.centerY());
        t.down(2, b.centerX(), b.centerY());
        t.down(3, l.buttons.get(1).centerX(), l.buttons.get(1).centerY());
        c.check(t.getButtons() == (HidGamepad.BUTTON_A | HidGamepad.BUTTON_X | HidGamepad.BUTTON_L2),
                "N64: A manda A, B manda X y Z manda L2");
        t.cancel();
        t.down(4, l.faceCx[0], l.faceCy[0]);
        c.check(t.getButtons() == 0 && t.getRightY() == -1f && t.getRightX() == 0f
                && t.getPressed() == PadLayout.RIGHT_UP, "N64: C↑ empuja el stick derecho arriba");
        t.move(4, (l.faceCx[0] + l.faceCx[1]) / 2f, (l.faceCy[0] + l.faceCy[1]) / 2f);
        c.check(t.getRightY() == -1f && t.getRightX() == 1f, "N64: entre C↑ y C→, en diagonal");
        t.up(4, 0, 0);
        c.check(t.getRightX() == 0f && t.getRightY() == 0f, "N64: al soltar, el stick derecho vuelve al centro");
        byte[] report = HidGamepad.report(t.getButtons(), t.getHat(), 0f, 0f, 1f, 0f);
        c.check(report.length == HidGamepad.REPORT_SIZE, "N64: el reporte sigue siendo de 11 bytes");
    }

    private static void custom(Check c) {
        PadCustom x = PadCustom.NONE.with("dpad", new PadCustom.Place(0.25f, 0.5f, 1.3f))
                .with("face", new PadCustom.Place(0.8f, 0.4f, 0.8f));
        PadCustom back = PadCustom.decode(x.encode());
        c.check(x.encode().equals("dpad=0.2500,0.5000,1.300;face=0.8000,0.4000,0.800") && back.encode().equals(x.encode()),
                "lugares: se guardan y se leen igual: " + x.encode());
        PadCustom clamped = PadCustom.NONE.with("stick", new PadCustom.Place(-1f, 3f, 9f));
        PadCustom.Place p = clamped.get("stick");
        c.check(p.x == 0f && p.y == 1f && p.scale == PadCustom.MAX_SCALE, "lugares: dentro de 0..1 y de la escala");
        c.check(PadCustom.decode("basura;dpad=1,2;face=0.5,0.5,1;Mal=0.1,0.1,1;x=NaN,0,1").encode()
                .equals("face=0.5000,0.5000,1.000"), "lugares: lo que no se entiende se ignora");
        c.check(PadCustom.decode(null).isEmpty() && PadCustom.decode("").isEmpty(), "lugares: vacío");
        c.check(x.without("dpad").get("dpad") == null && x.without("nada") == x, "lugares: quitar uno");
        c.check(x.with("../x", new PadCustom.Place(0.5f, 0.5f, 1f)) == x, "lugares: nombres raros no entran");
    }

    private static void moved(Check c) {
        PadLayout base = PadLayout.compute(1920, 1080, PadLayout.STYLE_SWITCH);
        PadCustom custom = PadCustom.NONE.with(PadLayout.DPAD, base.placeFor(960f, 540f, 1.3f))
                .with("l3", base.placeFor(1900f, 1070f, 1f));
        PadLayout l = PadLayout.compute(1920, 1080, PadLayout.STYLE_SWITCH, custom);
        c.check(Math.abs(l.dpadX - 960f) < 0.5f && Math.abs(l.dpadY - 540f) < 0.5f
                && Math.abs(l.dpadR - 1.3f * base.dpadR) < 0.5f, "mover: la cruceta al centro y más grande");
        PadLayout.Box l3 = l.buttons.get(7);
        c.check(l3.right <= 1920f + 0.01f && l3.bottom <= 1080f + 0.01f && Math.abs(l3.width() - base.buttons.get(7).width()) < 0.5f,
                "mover: un botón llevado a la orilla queda dentro de la pantalla");
        PadLayout.Part part = l.partAt(960f, 540f, 0f);
        c.check(part != null && part.id.equals(PadLayout.DPAD), "mover: la parte bajo el dedo");
        c.check(l.partAt(5f, 540f, 0f) == null, "mover: nada bajo el dedo en un hueco");

        PadTouchTracker t = tracker();
        t.setLayout(l);
        t.down(1, 960f, 540f + 0.7f * l.dpadR);
        c.check(t.getHat() == HidGamepad.HAT_DOWN, "mover: la cruceta responde donde quedó");
        t.cancel();
        t.down(2, base.dpadX, base.dpadY);
        c.check(t.getHat() == HidGamepad.HAT_CENTER, "mover: ya no responde donde estaba");
        t.cancel();

        // A control moved over the bottom screen gets the touches it is drawn under.
        PadLayout three = PadLayout.compute(1920, 1080, PadLayout.STYLE_3DS);
        PadLayout over = PadLayout.compute(1920, 1080, PadLayout.STYLE_3DS,
                PadCustom.NONE.with("start", three.placeFor(960f, 420f, 1f)));
        final int[] videoTouches = {0};
        PadTouchTracker v = new PadTouchTracker(new PadTouchTracker.Sink() {
            @Override
            public void videoTouch(int action, int pointerId, int x, int y) {
                videoTouches[0]++;
            }

            @Override
            public void menuTapped() {
            }
        });
        v.setLayout(over);
        v.setStreamSize(1120, 840);
        v.down(1, 960f, 420f);
        c.check(v.getButtons() == HidGamepad.BUTTON_START && videoTouches[0] == 0,
                "mover: un botón encima de la pantalla de abajo gana el toque");
        v.up(1, 960f, 420f);
        v.down(2, 700f, 200f);
        c.check(v.getButtons() == 0 && videoTouches[0] == 1, "mover: fuera del botón, la pantalla sigue recibiendo");
        v.cancel();
        c.check(over.videoLeft == three.videoLeft && over.videoWidth == three.videoWidth,
                "mover: la pantalla de abajo no se mueve");
    }

    private static PadTouchTracker tracker() {
        return new PadTouchTracker(new PadTouchTracker.Sink() {
            @Override
            public void videoTouch(int action, int pointerId, int x, int y) {
            }

            @Override
            public void menuTapped() {
            }
        });
    }

    /** Names for messages, as the editor shows them. */
    private static final class PadEditorName {
        static String of(int style) {
            switch (style) {
                case PadLayout.STYLE_PSP:
                    return "PSP";
                case PadLayout.STYLE_N64:
                    return "N64";
                case PadLayout.STYLE_PS:
                    return "PS1/PS2";
                case PadLayout.STYLE_SWITCH:
                    return "Switch";
                case PadLayout.STYLE_3DS_PAD:
                    return "3DS";
                case PadLayout.STYLE_DS_PAD:
                    return "DS";
                case PadLayout.STYLE_GB:
                    return "GB";
                case PadLayout.STYLE_GBA:
                    return "GBA";
                default:
                    return "3DS/DS";
            }
        }
    }
}

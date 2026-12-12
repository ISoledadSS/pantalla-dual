// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.test;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Random;

import javax.crypto.Cipher;

import io.github.isoledadss.dualscreen.adb.AdbConnection;
import io.github.isoledadss.dualscreen.adb.AdbProtocol;
import io.github.isoledadss.dualscreen.adb.AdbServices;
import io.github.isoledadss.dualscreen.adb.AdbSigner;
import io.github.isoledadss.dualscreen.adb.AdbSync;
import io.github.isoledadss.dualscreen.adb.AdbTransport;
import io.github.isoledadss.dualscreen.adb.PairingChecks;
import io.github.isoledadss.dualscreen.adb.PairingClient;
import io.github.isoledadss.dualscreen.adb.BulkTransport;
import io.github.isoledadss.dualscreen.adb.SocketTransport;
import io.github.isoledadss.dualscreen.pad.HidGamepad;
import io.github.isoledadss.dualscreen.pad.LayoutChecks;
import io.github.isoledadss.dualscreen.pad.PadLayout;
import io.github.isoledadss.dualscreen.pad.PadTouchTracker;
import io.github.isoledadss.dualscreen.pad.PhysicalPad;
import io.github.isoledadss.dualscreen.scrcpy.DeviceInfo;
import io.github.isoledadss.dualscreen.video.VideoChecks;
import io.github.isoledadss.dualscreen.scrcpy.AppListParser;
import io.github.isoledadss.dualscreen.scrcpy.ControlMessages;
import io.github.isoledadss.dualscreen.scrcpy.Controller;
import io.github.isoledadss.dualscreen.scrcpy.ScrcpySession;
import io.github.isoledadss.dualscreen.scrcpy.VideoPacketReader;
import io.github.isoledadss.dualscreen.scrcpy.Wireless;
import io.github.isoledadss.dualscreen.update.UpdateChecks;

/** Runs the host-side protocol code against FakeAdbd. Exits with status 1 on failure. */
public final class SelfTest {

    private static int checks;

    public static void main(String[] args) throws Exception {
        testBase64();
        testHeader();
        testAppListParser();
        testHidGamepad();
        testUhidMessages();
        testPadLayout();
        testPadTracker();
        testDsLayout();
        testControllerLayout();
        testDeviceInfo();
        VideoChecks.run(SelfTest::check);
        testWirelessAddresses();
        testPhysicalPad();
        testEndToEnd();
        testWirelessServices();
        PairingChecks.run(SelfTest::check);
        testWirelessDebugging();
        testUsb();
        UpdateChecks.run(SelfTest::check);
        LayoutChecks.run(SelfTest::check);
        System.out.println("OK: " + checks + " comprobaciones");
    }

    private static void check(boolean condition, String what) {
        checks++;
        if (!condition) {
            System.out.println("FALLA: " + what);
            System.exit(1);
        }
    }

    private static void testBase64() {
        Random r = new Random(1);
        for (int len = 0; len < 40; len++) {
            byte[] b = new byte[len];
            r.nextBytes(b);
            check(AdbProtocol.base64(b).equals(Base64.getEncoder().encodeToString(b)), "base64 len " + len);
        }
    }

    private static void testHeader() throws IOException {
        byte[] payload = "hola".getBytes("UTF-8");
        byte[] h = AdbProtocol.encodeHeader(AdbProtocol.A_WRTE, 5, 9, payload, 0, payload.length);
        AdbProtocol.Header d = AdbProtocol.decodeHeader(h);
        check(d.command == AdbProtocol.A_WRTE && d.arg0 == 5 && d.arg1 == 9 && d.length == 4, "header");
    }

    private static void testAppListParser() {
        List<AppListParser.App> apps = AppListParser.parse(FakeAdbd.APP_LIST);
        check(apps.size() == 4, "lista de apps: 4 entradas, hay " + apps.size());
        check(apps.get(0).name.equals("Azahar") && apps.get(0).packageName.equals("io.github.lime3ds.android"),
                "primera app de usuario");
        boolean longOk = false;
        for (AppListParser.App a : apps) {
            if (a.packageName.equals("com.example.largo")) {
                longOk = a.name.equals("Una app con un nombre muy largo de verdad") && !a.system;
            }
        }
        check(longOk, "nombre largo con paquete en la línea siguiente");
        check(apps.get(apps.size() - 1).system, "apps del sistema al final");
    }

    /** Walks the report descriptors like a HID parser and checks what the kernel will see. */
    private static void testHidGamepad() {
        checkDescriptor(HidGamepad.reportDescriptor(), 0, "descriptor HID");
        byte[] bt = HidGamepad.bluetoothDescriptor();
        checkDescriptor(bt, HidGamepad.BLUETOOTH_REPORT_ID, "descriptor Bluetooth");
        byte[] usb = HidGamepad.reportDescriptor();
        boolean same = bt.length == usb.length + 2;
        for (int k = 0, j = 0; same && k < bt.length; k++) {
            if (k == 6 || k == 7) {
                continue; // the Report ID item
            }
            same = bt[k] == usb[j++];
        }
        check(same, "descriptor Bluetooth: el mismo mando más el Report ID");
        check(bt.length <= 2048, "descriptor Bluetooth: cabe en el registro SDP (2048 bytes)");
        checkReports();
    }

    /** {@code reportId} 0: the descriptor must not declare one. */
    private static void checkDescriptor(byte[] d, int reportId, String label) {
        int reportSize = 0;
        int reportCount = 0;
        int inputBits = 0;
        int inputs = 0;
        int depth = 0;
        int i = 0;
        int declaredId = 0;
        boolean idBeforeInputs = true;
        boolean unsignedMax = false;
        // Windows reads minimums and maximums with sign, by the item's size (0xFF in one byte is -1).
        long logicalMin = 0;
        long logicalMax = 0;
        long physicalMin = 0;
        long physicalMax = 0;
        long unit = 0;
        int usage = -1;
        boolean rangesInOrder = true;
        boolean hatInDegrees = false;
        boolean degreesStayOnHat = true;
        boolean afterHat = false;
        while (i < d.length) {
            int prefix = d[i] & 0xff;
            int size = prefix & 3;
            if (size == 3) {
                size = 4;
            }
            int type = (prefix >> 2) & 3;
            int tag = prefix >> 4;
            if (i + size >= d.length) {
                break; // truncated item: caught by the check below
            }
            long value = 0;
            for (int k = 0; k < size; k++) {
                value |= (long) (d[i + 1 + k] & 0xff) << (8 * k);
            }
            long signed = size == 1 ? (byte) value : size == 2 ? (short) value : size == 4 ? (int) value : 0;
            if (type == 1 && tag == 1) {
                logicalMin = signed;
            } else if (type == 1 && tag == 3) {
                physicalMin = signed;
            } else if (type == 1 && tag == 4) {
                physicalMax = signed;
            } else if (type == 1 && tag == 6) {
                unit = value;
            } else if (type == 2 && tag == 0) {
                usage = (int) value;
            }
            if (type == 1 && tag == 2) {
                logicalMax = signed;
            }
            if (type == 0 && tag == 8 && (value & 1) == 0) { // a Data input
                rangesInOrder &= logicalMin <= logicalMax
                        && (physicalMin == 0 && physicalMax == 0 || physicalMin <= physicalMax);
                if (usage == 0x39) {
                    hatInDegrees = physicalMin == 0 && physicalMax == 315 && unit == 0x14;
                    afterHat = true;
                } else if (afterHat && unit != 0) {
                    degreesStayOnHat = false;
                }
            }
            if (type == 0) {
                usage = -1; // local items end with each main item
            }
            if (type == 1 && tag == 7) {
                reportSize = (int) value;
            } else if (type == 1 && tag == 9) {
                reportCount = (int) value;
            } else if (type == 1 && tag == 2 && size == 4 && value == 65535) {
                unsignedMax = true;
            } else if (type == 1 && tag == 8) {
                declaredId = (int) value;
                idBeforeInputs &= inputs == 0;
            } else if (type == 0 && tag == 8) {
                inputBits += reportSize * reportCount;
                inputs++;
            } else if (type == 0 && tag == 10) {
                depth++;
            } else if (type == 0 && tag == 12) {
                depth--;
            }
            i += 1 + size;
        }
        check(i == d.length, label + ": ítems completos");
        check(depth == 0, label + ": colecciones balanceadas");
        check(inputs == 4, label + ": ejes, botones, cruceta y relleno");
        check(inputBits == HidGamepad.REPORT_SIZE * 8,
                label + ": " + inputBits + " bits = reporte de " + HidGamepad.REPORT_SIZE + " bytes");
        check(unsignedMax, label + ": máximo 65535 en 4 bytes (en 2 se leería -1)");
        check(rangesInOrder, label + ": mínimos antes que máximos, leídos con signo como en Windows");
        check(hatInDegrees, label + ": la cruceta va de 0 a 315 grados, para que Windows la lea como POV");
        check(degreesStayOnHat, label + ": los grados no se quedan en lo que sigue a la cruceta");
        check(declaredId == reportId && idBeforeInputs,
                label + (reportId == 0 ? ": sin Report ID" : ": Report ID " + reportId + " antes de las entradas"));
    }

    private static void checkReports() {
        byte[] n = HidGamepad.neutralReport();
        check(n.length == HidGamepad.REPORT_SIZE, "reporte de 11 bytes");
        boolean centered = true;
        for (int a = 0; a < 4; a++) {
            centered &= (n[2 * a] & 0xff) == 0x00 && (n[2 * a + 1] & 0xff) == 0x80;
        }
        check(centered, "los cuatro ejes en reposo valen 32768");
        check(n[8] == 0 && n[9] == 0 && n[10] == 0, "en reposo: sin botones y cruceta al centro");
        byte[] r = HidGamepad.report(HidGamepad.BUTTON_A | HidGamepad.BUTTON_START, HidGamepad.HAT_DOWN_LEFT,
                -1f, 1f, 2f, Float.NaN);
        check(r[0] == 0 && r[1] == 0, "eje en -1 vale 0");
        check((r[2] & 0xff) == 0xff && (r[3] & 0xff) == 0xff, "eje en 1 vale 65535");
        check((r[4] & 0xff) == 0xff && (r[5] & 0xff) == 0xff, "eje fuera de rango se recorta");
        check((r[6] & 0xff) == 0x00 && (r[7] & 0xff) == 0x80, "NaN cuenta como centro");
        check((r[8] & 0xff) == 0x01 && (r[9] & 0xff) == 0x08, "A (bit 0) y START (bit 11) en little-endian");
        check(r[10] == 6, "cruceta abajo-izquierda vale 6");
        check(HidGamepad.report(0, 9, 0f, 0f, 0f, 0f)[10] == 0, "cruceta inválida cuenta como centro");
        // Generic.kl: HID button n -> Linux 0x130 + n - 1. These are the codes Azahar's auto-map expects.
        int[] masks = {HidGamepad.BUTTON_A, HidGamepad.BUTTON_B, HidGamepad.BUTTON_X, HidGamepad.BUTTON_Y,
                HidGamepad.BUTTON_L1, HidGamepad.BUTTON_R1, HidGamepad.BUTTON_L2, HidGamepad.BUTTON_R2,
                HidGamepad.BUTTON_SELECT, HidGamepad.BUTTON_START};
        int[] linux = {304, 305, 307, 308, 310, 311, 312, 313, 314, 315};
        boolean codes = true;
        for (int k = 0; k < masks.length; k++) {
            codes &= 0x130 + Integer.numberOfTrailingZeros(masks[k]) == linux[k];
        }
        check(codes, "botones en los códigos de Generic.kl (BUTTON_A=304 ... BUTTON_START=315)");
    }

    private static void testUhidMessages() {
        byte[] desc = HidGamepad.reportDescriptor();
        byte[] c = ControlMessages.uhidCreate(1, 0x1209, 0x0001, "Pad", desc);
        // Same reads as ControlMessageReader.parseUhidCreate() in scrcpy 5.0.1.
        ByteBuffer b = ByteBuffer.wrap(c);
        check(b.get() == 12 && (b.getShort() & 0xffff) == 1 && (b.getShort() & 0xffff) == 0x1209
                && (b.getShort() & 0xffff) == 1, "UHID_CREATE: tipo, id, vendor y product");
        check(b.get() == 3 && b.get() == 'P' && b.get() == 'a' && b.get() == 'd', "UHID_CREATE: nombre con largo u8");
        check((b.getShort() & 0xffff) == desc.length, "UHID_CREATE: largo del descriptor u16");
        byte[] rest = new byte[b.remaining()];
        b.get(rest);
        check(Arrays.equals(rest, desc), "UHID_CREATE: descriptor completo y nada más");
        check(Arrays.equals(ControlMessages.uhidInput(1, new byte[]{1, 2, 3}), new byte[]{13, 0, 1, 0, 3, 1, 2, 3}),
                "UHID_INPUT");
        check(Arrays.equals(ControlMessages.uhidDestroy(1), new byte[]{14, 0, 1}), "UHID_DESTROY");
    }

    private static boolean insideScreen(PadLayout l, float cx, float cy, float r) {
        return cx - r >= 0 && cx + r <= l.width && cy - r >= 0 && cy + r <= l.height;
    }

    private static boolean clearOfVideo(PadLayout l, float left, float top, float right, float bottom) {
        return right <= l.videoLeft || left >= l.videoLeft + l.videoWidth
                || bottom <= l.videoTop || top >= l.videoTop + l.videoHeight;
    }

    /** The virtual screen without controls: 4:3 or 16:9, exact, in multiples of 8, inside the screen. */
    private static void testShapeSize() {
        int[] s = PadLayout.shapeSize(1920, 1080, 4, 3);
        check(s[0] == 1440 && s[1] == 1080, "4:3 sin controles: 1440x1080 en 1920x1080, como antes");
        s = PadLayout.shapeSize(2400, 1080, 16, 9);
        check(s[0] == 1920 && s[1] == 1080, "16:9 en 20:9: 1920x1080");
        s = PadLayout.shapeSize(1080, 2400, 16, 9);
        check(s[0] == 1920 && s[1] == 1080, "16:9: la orientación no cambia el tamaño");
        s = PadLayout.shapeSize(1240, 1080, 16, 9);
        check(s[0] == 1152 && s[1] == 648, "16:9 en una pantalla casi cuadrada: a lo ancho, 1152x648");
        s = PadLayout.shapeSize(1240, 1080, 3, 2);
        check(s[0] % 8 == 0 && s[1] % 8 == 0 && s[0] * 2 == s[1] * 3, "otra proporción: 3:2 exacta, múltiplos de 8");
        int[][] screens = {{1920, 1080}, {2400, 1080}, {2340, 1080}, {1280, 720}, {2560, 1440}, {1600, 720},
                {3200, 1440}, {2560, 1600}, {1240, 1080}, {960, 540}, {854, 480}};
        int[][] ratios = {{4, 3}, {16, 9}};
        for (int[] sc : screens) {
            for (int[] r : ratios) {
                int[] v = PadLayout.shapeSize(sc[0], sc[1], r[0], r[1]);
                boolean ok = v[0] % 8 == 0 && v[1] % 8 == 0 && v[0] * r[1] == v[1] * r[0]
                        && v[0] <= sc[0] && v[1] <= sc[1] && v[0] > 0;
                check(ok, r[0] + ":" + r[1] + " exacta, múltiplos de 8 y cabe: " + sc[0] + "x" + sc[1]
                        + " -> " + v[0] + "x" + v[1]);
            }
            int[] four = PadLayout.shapeSize(sc[0], sc[1], 4, 3);
            check(four[0] > Math.min(sc[1] * 4 / 3, sc[0]) - 32, "4:3 desperdicia menos de un paso: "
                    + sc[0] + "x" + sc[1]);
        }
        // The density follows how much the screen grows when shown, so a dp measures the same.
        check(PadLayout.shapeDensity(2756, 1268, 1920, 1080, 480) == 409, "densidad: 1920x1080 en el POCO, 409 dpi");
        check(PadLayout.shapeDensity(1268, 2756, 1920, 1080, 480) == 409, "densidad: la orientación no cambia nada");
        check(PadLayout.shapeDensity(2756, 1268, 2756, 1268, 480) == 480, "densidad: la completa usa la del teléfono");
        check(PadLayout.shapeDensity(1920, 1080, 1440, 1080, 420) == 420, "densidad: 4:3 a toda la altura no cambia");
        check(PadLayout.shapeDensity(1600, 720, 1920, 1080, 320) == 480,
                "densidad: 1920x1080 en un teléfono de 720, más densa porque se muestra más chica");
        int[][] phones = {{2756, 1268, 480}, {2400, 1080, 440}, {1920, 1080, 420}, {1600, 720, 320}, {3200, 1440, 560}};
        for (int[] ph : phones) {
            int[][] shapes = {PadLayout.shapeSize(ph[0], ph[1], 4, 3), {1920, 1080}};
            for (int[] sh : shapes) {
                int dpi = PadLayout.shapeDensity(ph[0], ph[1], sh[0], sh[1], ph[2]);
                float fit = Math.min(ph[0] / (float) sh[0], ph[1] / (float) sh[1]);
                // dp across the side that fits: the same on the virtual screen as on its place here
                float virtualDp = (fit == ph[1] / (float) sh[1] ? sh[1] : sh[0]) * 160f / dpi;
                float hereDp = (fit == ph[1] / (float) sh[1] ? sh[1] : sh[0]) * fit * 160f / ph[2];
                check(Math.abs(virtualDp - hereDp) / hereDp < 0.01f, "densidad: un dp mide lo mismo, "
                        + sh[0] + "x" + sh[1] + " en " + ph[0] + "x" + ph[1] + " a " + ph[2] + " dpi -> " + dpi);
            }
        }
    }

    private static void testPadLayout() {
        int[] size = PadLayout.videoSize(1920, 1080);
        check(size[0] == 1120 && size[1] == 840, "pantalla virtual de 1120x840 para el Z2 Play");
        check(PadLayout.videoSize(1080, 1920)[0] == 1120, "la orientación no cambia el tamaño");
        testShapeSize();
        int[][] screens = {{1920, 1080}, {2400, 1080}, {2340, 1080}, {1280, 720}, {2560, 1440}};
        for (int[] sc : screens) {
            int[] v = PadLayout.videoSize(sc[0], sc[1]);
            check(v[0] % 8 == 0 && v[1] % 8 == 0 && v[0] * 3 == v[1] * 4 && v[1] <= sc[1],
                    "4:3, múltiplos de 8 y cabe: " + sc[0] + "x" + sc[1] + " -> " + v[0] + "x" + v[1]);
            PadLayout l = PadLayout.compute(sc[0], sc[1]);
            boolean ok = true;
            for (PadLayout.Box bx : l.buttons) {
                ok &= bx.left >= 0 && bx.right <= l.width && bx.top >= 0 && bx.bottom <= l.height
                        && clearOfVideo(l, bx.left, bx.top, bx.right, bx.bottom);
            }
            ok &= clearOfVideo(l, l.menu.left, l.menu.top, l.menu.right, l.menu.bottom);
            ok &= insideScreen(l, l.stickX, l.stickY, l.stickR)
                    && clearOfVideo(l, l.stickX - l.stickR, l.stickY - l.stickR, l.stickX + l.stickR, l.stickY + l.stickR);
            ok &= insideScreen(l, l.dpadX, l.dpadY, l.dpadR)
                    && clearOfVideo(l, l.dpadX - l.dpadR, l.dpadY - l.dpadR, l.dpadX + l.dpadR, l.dpadY + l.dpadR);
            ok &= insideScreen(l, l.cStickX, l.cStickY, l.cStickR);
            for (int k = 0; k < 4; k++) {
                ok &= insideScreen(l, l.faceCx[k], l.faceCy[k], l.faceR) && clearOfVideo(l,
                        l.faceCx[k] - l.faceR, l.faceCy[k] - l.faceR, l.faceCx[k] + l.faceR, l.faceCy[k] + l.faceR);
            }
            ok &= Math.hypot(l.stickX - l.dpadX, l.stickY - l.dpadY) >= l.stickR + l.dpadR;
            ok &= l.cStickY - l.cStickR >= l.faceCy[2] + l.faceR;
            check(ok, "controles dentro de la pantalla, sin tocar el video ni entre sí: " + sc[0] + "x" + sc[1]);
        }
        PadLayout l = PadLayout.compute(1920, 1080);
        check(l.videoLeft == 400 && l.videoTop == 0, "video centrado arriba, entre las columnas de 400 px");
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.02f;
    }

    private static void testPadTracker() {
        final List<int[]> touches = new ArrayList<int[]>();
        final int[] menuTaps = {0};
        PadTouchTracker t = new PadTouchTracker(new PadTouchTracker.Sink() {
            @Override
            public void videoTouch(int action, int pointerId, int x, int y) {
                touches.add(new int[]{action, pointerId, x, y});
            }

            @Override
            public void menuTapped() {
                menuTaps[0]++;
            }
        });
        PadLayout l = PadLayout.compute(1920, 1080);
        t.setLayout(l);
        t.setStreamSize(1120, 840);
        float a = l.dpadR;

        t.down(1, l.dpadX, l.dpadY - 0.7f * a);
        check(t.getHat() == HidGamepad.HAT_UP, "cruceta: arriba");
        t.move(1, l.dpadX + 0.7f * a, l.dpadY - 0.7f * a);
        check(t.getHat() == HidGamepad.HAT_UP_RIGHT, "cruceta: deslizar a la diagonal");
        t.move(1, l.dpadX + 0.7f * a, l.dpadY - 0.1f * a);
        check(t.getHat() == HidGamepad.HAT_RIGHT, "cruceta: derecha");
        t.move(1, l.dpadX + 0.7f * a, l.dpadY + 0.32f * a); // about 25 degrees: still right
        check(t.getHat() == HidGamepad.HAT_RIGHT, "cruceta: la diagonal es estrecha (30 grados)");
        t.move(1, l.dpadX + 0.05f * a, l.dpadY);
        check(t.getHat() == HidGamepad.HAT_CENTER, "cruceta: zona muerta al centro");
        t.move(1, l.dpadX - 3f * a, l.dpadY);
        check(t.getHat() == HidGamepad.HAT_LEFT, "cruceta: el dedo la sigue controlando aunque se salga");
        t.up(1, l.dpadX - 3f * a, l.dpadY);
        check(t.getHat() == HidGamepad.HAT_CENTER, "cruceta: soltar");

        float r = l.stickR;
        t.down(2, l.stickX + r, l.stickY);
        check(near(t.getLeftX(), 1f) && near(t.getLeftY(), 0f) && t.isStickActive(), "stick: derecha al borde");
        t.move(2, l.stickX, l.stickY - 2f * r);
        check(near(t.getLeftX(), 0f) && near(t.getLeftY(), -1f), "stick: arriba, recortado al círculo");
        t.move(2, l.stickX + 0.5f * r, l.stickY + 0.5f * r);
        float expectedMag = (float) ((Math.hypot(0.5, 0.5) - 0.06) / 0.94);
        check(near((float) Math.hypot(t.getLeftX(), t.getLeftY()), expectedMag) && near(t.getLeftX(), t.getLeftY()),
                "stick: diagonal proporcional");
        t.move(2, l.stickX + 0.03f * r, l.stickY);
        check(t.getLeftX() == 0f && t.getLeftY() == 0f, "stick: zona muerta");
        t.up(2, l.stickX, l.stickY);
        check(!t.isStickActive() && t.getLeftX() == 0f, "stick: soltar");

        t.down(3, l.cStickX, l.cStickY + l.cStickR);
        check(near(t.getRightY(), 1f) && t.getLeftY() == 0f, "C-Stick: abajo, sin tocar el Circle Pad");
        t.up(3, 0, 0);

        t.down(4, l.faceCx[1], l.faceCy[1]);
        check(t.getButtons() == HidGamepad.BUTTON_A, "A sola");
        t.move(4, (l.faceCx[1] + l.faceCx[2]) / 2f, (l.faceCy[1] + l.faceCy[2]) / 2f);
        check(t.getButtons() == (HidGamepad.BUTTON_A | HidGamepad.BUTTON_B), "A y B con un dedo entre ambas");
        t.move(4, l.faceCx[0], l.faceCy[0]);
        check(t.getButtons() == HidGamepad.BUTTON_X, "deslizar hasta X");
        t.move(4, l.faceX, l.faceY);
        check(Integer.bitCount(t.getButtons()) == 1, "al centro del rombo: la más cercana");
        t.move(4, l.faceX, l.faceY + 4f * l.faceSpacing);
        check(t.getButtons() == 0, "lejos del rombo: nada");
        t.up(4, 0, 0);

        PadLayout.Box bl = l.buttons.get(0);
        PadLayout.Box bzl = l.buttons.get(1);
        PadLayout.Box bstart = l.buttons.get(5);
        check(bl.label.equals("L") && bzl.label.equals("ZL") && bstart.label.equals("START"), "orden de los botones");
        t.down(5, bl.centerX(), bl.centerY());
        check(t.getButtons() == HidGamepad.BUTTON_L1, "L");
        t.move(5, bzl.centerX(), bzl.centerY());
        check(t.getButtons() == HidGamepad.BUTTON_L2, "deslizar de L a ZL");
        t.up(5, 0, 0);
        t.down(6, bstart.centerX(), bstart.centerY());
        check(t.getButtons() == HidGamepad.BUTTON_START, "START");
        t.up(6, 0, 0);

        touches.clear();
        t.down(7, l.videoLeft + l.videoWidth / 2f, l.videoTop + l.videoHeight / 2f);
        check(touches.size() == 1 && Arrays.equals(touches.get(0), new int[]{0, 7, 560, 420}),
                "toque en la pantalla de abajo, en píxeles del video");
        t.move(7, -50f, 2000f);
        t.up(7, -50f, 2000f);
        check(touches.size() == 3 && Arrays.equals(touches.get(1), new int[]{2, 7, 0, 839})
                && Arrays.equals(touches.get(2), new int[]{1, 7, 0, 839}), "fuera del video: coordenadas recortadas");
        check(t.getButtons() == 0 && t.getHat() == 0, "tocar la pantalla no aprieta botones");

        touches.clear();
        t.down(8, 405f, 90f); // inside the video, next to ZL
        check(touches.size() == 1 && t.getButtons() == 0, "la pantalla tiene prioridad sobre el margen de ZL");
        t.down(9, l.dpadX, l.dpadY - 0.7f * a);
        t.down(10, l.faceCx[1], l.faceCy[1]);
        check(t.getHat() == HidGamepad.HAT_UP && t.getButtons() == HidGamepad.BUTTON_A,
                "multitáctil: cruceta, A y pantalla a la vez");
        t.cancel();
        check(t.getHat() == 0 && t.getButtons() == 0 && touches.size() == 2 && touches.get(1)[0] == 1,
                "cancelar suelta todo, también el toque en la pantalla");

        t.down(11, l.menu.centerX(), l.menu.centerY());
        check(t.isMenuPressed(), "menú presionado");
        t.up(11, l.menu.centerX(), l.menu.centerY());
        t.down(12, l.menu.centerX(), l.menu.centerY());
        t.up(12, l.menu.centerX(), 0f);
        check(menuTaps[0] == 1, "menú: toque cuenta, arrastrar fuera no");

        t.down(13, 5f, 1075f); // empty corner
        check(t.getButtons() == 0 && t.getHat() == 0 && t.getLeftX() == 0f, "rincón vacío: nada");
        t.up(13, 5f, 1075f);

        PadTouchTracker blind = new PadTouchTracker(new PadTouchTracker.Sink() {
            @Override
            public void videoTouch(int action, int pointerId, int x, int y) {
                touches.add(new int[]{-1});
            }

            @Override
            public void menuTapped() {
            }
        });
        blind.setLayout(l); // video size not known yet
        touches.clear();
        blind.down(1, l.videoLeft + 10f, 10f);
        blind.up(1, l.videoLeft + 10f, 10f);
        check(touches.isEmpty(), "sin tamaño de video no se manda ningún toque");
    }

    private static void testDsLayout() {
        PadLayout l = PadLayout.compute(1920, 1080, PadLayout.STYLE_DS);
        check(l.style == PadLayout.STYLE_DS && !l.hasStick && !l.hasCStick, "DS: sin Circle Pad ni C-Stick");
        StringBuilder labels = new StringBuilder();
        for (PadLayout.Box b : l.buttons) {
            labels.append(b.label).append(' ');
        }
        check(labels.toString().equals("L R SELECT START "), "DS: botones L, R, SELECT y START: " + labels);
        check(l.videoWidth == 1120 && l.videoHeight == 840, "DS: misma pantalla de 1120x840");
        boolean ok = insideScreen(l, l.dpadX, l.dpadY, l.dpadR)
                && clearOfVideo(l, l.dpadX - l.dpadR, l.dpadY - l.dpadR, l.dpadX + l.dpadR, l.dpadY + l.dpadR);
        for (int k = 0; k < 4; k++) {
            ok &= insideScreen(l, l.faceCx[k], l.faceCy[k], l.faceR) && clearOfVideo(l,
                    l.faceCx[k] - l.faceR, l.faceCy[k] - l.faceR, l.faceCx[k] + l.faceR, l.faceCy[k] + l.faceR);
        }
        for (PadLayout.Box b : l.buttons) {
            ok &= b.top >= 0 && b.bottom <= l.height && clearOfVideo(l, b.left, b.top, b.right, b.bottom);
            ok &= b.bottom <= l.dpadY - l.dpadR || b.top >= l.dpadY + l.dpadR || b.right <= l.dpadX - l.dpadR
                    || b.left >= l.dpadX + l.dpadR;
        }
        PadLayout three = PadLayout.compute(1920, 1080);
        ok &= l.dpadR > three.dpadR && l.faceSpacing >= three.faceSpacing;
        check(ok, "DS: cruceta más grande, todo dentro de la pantalla y sin tocar el video ni L/R");

        PadTouchTracker t = new PadTouchTracker(new PadTouchTracker.Sink() {
            @Override
            public void videoTouch(int action, int pointerId, int x, int y) {
            }

            @Override
            public void menuTapped() {
            }
        });
        t.setLayout(l);
        t.setStreamSize(1120, 840);
        t.down(1, three.stickX + three.stickR, three.stickY); // where the 3DS circle pad would be
        check(t.getLeftX() == 0f && !t.isStickActive(), "DS: donde iría el Circle Pad no hay stick");
        t.up(1, 0, 0);
        t.down(2, l.dpadX, l.dpadY + 0.7f * l.dpadR);
        t.down(3, l.faceCx[2], l.faceCy[2]);
        t.down(4, l.buttons.get(1).centerX(), l.buttons.get(1).centerY());
        check(t.getHat() == HidGamepad.HAT_DOWN
                        && t.getButtons() == (HidGamepad.BUTTON_B | HidGamepad.BUTTON_R1),
                "DS: abajo, B y R a la vez");
        t.cancel();
    }

    private static boolean boxesApart(PadLayout.Box a, PadLayout.Box b) {
        return a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top;
    }

    /** Distance from a circle's center to the nearest point of a box, against its radius. */
    private static boolean circleApart(float cx, float cy, float r, PadLayout.Box b) {
        float dx = Math.max(Math.max(b.left - cx, 0f), cx - b.right);
        float dy = Math.max(Math.max(b.top - cy, 0f), cy - b.bottom);
        return Math.hypot(dx, dy) >= r;
    }

    private static boolean circlesApart(float x1, float y1, float r1, float x2, float y2, float r2) {
        return Math.hypot(x1 - x2, y1 - y2) >= r1 + r2;
    }

    private static void testControllerLayout() {
        int[][] screens = {{1920, 1080}, {2400, 1080}, {2340, 1080}, {1280, 720}, {2560, 1440}, {1600, 1200}};
        for (int[] sc : screens) {
            PadLayout l = PadLayout.compute(sc[0], sc[1], PadLayout.STYLE_CONTROLLER);
            String where = " (" + sc[0] + "x" + sc[1] + ")";
            check(l.style == PadLayout.STYLE_CONTROLLER && l.hasStick && l.hasCStick && l.videoWidth == 0
                    && !l.inVideo(sc[0] / 2f, sc[1] / 2f), "mando: dos sticks y nada de video" + where);
            // circles: left stick, d-pad (as its circle), right stick, the four face buttons
            List<float[]> circles = new ArrayList<float[]>();
            circles.add(new float[]{l.stickX, l.stickY, l.stickR});
            circles.add(new float[]{l.dpadX, l.dpadY, l.dpadR});
            circles.add(new float[]{l.cStickX, l.cStickY, l.cStickR});
            for (int k = 0; k < 4; k++) {
                circles.add(new float[]{l.faceCx[k], l.faceCy[k], l.faceR});
            }
            List<PadLayout.Box> boxes = new ArrayList<PadLayout.Box>(l.buttons);
            boxes.add(l.menu);
            boolean ok = true;
            for (float[] c : circles) {
                ok &= insideScreen(l, c[0], c[1], c[2]);
                for (PadLayout.Box b : boxes) {
                    ok &= circleApart(c[0], c[1], c[2], b);
                }
            }
            for (int i = 0; i < circles.size(); i++) {
                for (int j = i + 1; j < circles.size(); j++) {
                    float[] a = circles.get(i);
                    float[] b = circles.get(j);
                    ok &= circlesApart(a[0], a[1], a[2], b[0], b[1], b[2]);
                }
            }
            for (int i = 0; i < boxes.size(); i++) {
                PadLayout.Box a = boxes.get(i);
                ok &= a.left >= 0 && a.right <= l.width && a.top >= 0 && a.bottom <= l.height;
                for (int j = i + 1; j < boxes.size(); j++) {
                    ok &= boxesApart(a, boxes.get(j));
                }
            }
            check(ok, "mando: todo dentro de la pantalla y nada encima de otra cosa" + where);
            check(l.stickX < l.dpadX && l.stickY < l.dpadY && l.faceX > l.cStickX && l.faceY < l.cStickY,
                    "mando: stick arriba y cruceta adentro; ABXY arriba y stick derecho adentro" + where);
        }

        PadLayout l = PadLayout.compute(1920, 1080, PadLayout.STYLE_CONTROLLER);
        StringBuilder labels = new StringBuilder();
        for (PadLayout.Box b : l.buttons) {
            labels.append(b.label).append(' ');
        }
        check(labels.toString().equals("L ZL ZR R − + HOME L3 R3 "), "mando: botones " + labels);

        PadTouchTracker t = new PadTouchTracker(new PadTouchTracker.Sink() {
            @Override
            public void videoTouch(int action, int pointerId, int x, int y) {
                check(false, "mando: ningún toque va a una pantalla");
            }

            @Override
            public void menuTapped() {
            }
        });
        t.setLayout(l);
        int[] masks = {HidGamepad.BUTTON_L1, HidGamepad.BUTTON_L2, HidGamepad.BUTTON_R2, HidGamepad.BUTTON_R1,
                HidGamepad.BUTTON_SELECT, HidGamepad.BUTTON_START, HidGamepad.BUTTON_MODE,
                HidGamepad.BUTTON_THUMBL, HidGamepad.BUTTON_THUMBR};
        boolean each = true;
        for (int i = 0; i < l.buttons.size(); i++) {
            PadLayout.Box b = l.buttons.get(i);
            t.down(1, b.centerX(), b.centerY());
            each &= t.getButtons() == masks[i];
            t.up(1, b.centerX(), b.centerY());
        }
        check(each && t.getButtons() == 0, "mando: cada botón manda lo suyo (L3, R3 y HOME incluidos)");

        t.down(2, l.cStickX, l.cStickY - l.cStickR);
        check(near(t.getRightY(), -1f) && t.getRightX() == 0f && t.getLeftY() == 0f, "mando: stick derecho arriba");
        t.down(3, l.stickX - l.stickR, l.stickY);
        t.down(4, l.dpadX + 0.7f * l.dpadR, l.dpadY);
        t.down(5, l.faceCx[1], l.faceCy[1]);
        check(near(t.getLeftX(), -1f) && t.getHat() == HidGamepad.HAT_RIGHT && t.getButtons() == HidGamepad.BUTTON_A
                && near(t.getRightY(), -1f), "mando: los dos sticks, la cruceta y A a la vez");
        t.cancel();
        check(t.getButtons() == 0 && t.getHat() == HidGamepad.HAT_CENTER && t.getLeftX() == 0f && t.getRightY() == 0f,
                "mando: cancelar suelta todo");
        t.down(6, l.width / 2f, l.height * 0.6f); // middle, under SELECT/HOME/START: nothing there
        check(t.getButtons() == 0 && t.getHat() == HidGamepad.HAT_CENTER && !t.isStickActive() && !t.isCStickActive(),
                "mando: el centro de abajo no aprieta nada");
        t.up(6, 0, 0);
    }

    private static void testDeviceInfo() {
        DeviceInfo a = DeviceInfo.parse("35|15|samsung|SM-S921B|\n");
        check(a.sdk == 35 && a.release.equals("15") && a.displayName().equals("Samsung SM-S921B"),
                "getprop: fabricante y modelo");
        DeviceInfo b = DeviceInfo.parse("34|14|Xiaomi|23021RAAEG|Redmi Note 12\r\n");
        check(b.displayName().equals("Redmi Note 12"), "getprop: nombre comercial cuando existe");
        DeviceInfo c = DeviceInfo.parse("33|13|Google|Google Pixel 7|");
        check(c.displayName().equals("Google Pixel 7"), "getprop: sin repetir el fabricante");
        DeviceInfo d = DeviceInfo.parse("28|9|motorola|moto z2 play|");
        check(!d.supportsVirtualDisplay() && d.displayName().equals("Motorola moto z2 play"),
                "getprop: Android 9 no puede crear la pantalla virtual");
        DeviceInfo e = DeviceInfo.parse("basura");
        check(e.sdk == 0 && e.supportsVirtualDisplay() && e.displayName().isEmpty(),
                "getprop: respuesta rara, sin bloquear");
    }

    private static AdbSigner newSigner() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        final KeyPair keys = g.generateKeyPair();
        return new AdbSigner() {
            @Override
            public byte[] signToken(byte[] token) throws GeneralSecurityException {
                // Private-key "encryption" with PKCS1Padding = block type 1, like NONEwithRSA.
                Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
                c.init(Cipher.ENCRYPT_MODE, keys.getPrivate());
                byte[] in = new byte[AdbProtocol.SHA1_DIGEST_INFO_PREFIX.length + token.length];
                System.arraycopy(AdbProtocol.SHA1_DIGEST_INFO_PREFIX, 0, in, 0, AdbProtocol.SHA1_DIGEST_INFO_PREFIX.length);
                System.arraycopy(token, 0, in, AdbProtocol.SHA1_DIGEST_INFO_PREFIX.length, token.length);
                return c.doFinal(in);
            }

            @Override
            public byte[] publicKeyPayload() {
                RSAPublicKey pub = (RSAPublicKey) keys.getPublic();
                return AdbProtocol.publicKeyPayload(pub.getModulus(), pub.getPublicExponent(), "test@host");
            }
        };
    }

    private static void testWirelessAddresses() {
        List<Wireless.Address> a = Wireless.parseAddresses(FakeAdbd.IP_ADDRESSES);
        check(a.size() == 2, "red: solo wifi y punto de acceso, sin lo ni datos móviles (" + a.size() + ")");
        check(a.get(0).iface.equals("wlan0") && a.get(0).ip.equals("192.168.1.75") && a.get(0).prefix == 24,
                "red: wlan0 192.168.1.75/24");
        check(a.get(1).isHotspot() && a.get(1).ip.equals("192.168.43.1"), "red: swlan0 es el punto de acceso");
        check(!a.get(0).isHotspot() && a.get(0).kind().equals("wifi"), "red: wlan0 es wifi");
        List<Wireless.Address> back = Wireless.decode(Wireless.encode(a));
        check(back.size() == 2 && back.get(1).iface.equals("swlan0") && back.get(1).prefix == 24,
                "red: guardar y leer las direcciones");
        check(Wireless.decode("basura,otra cosa,wlan0 1.2.3/24,wlan0 300.1.1.1/24").isEmpty(),
                "red: entradas dañadas se ignoran");
        check(Wireless.parseAddresses("3: wlan0@if5    inet 10.0.0.7/16 scope global wlan0").get(0).ip.equals("10.0.0.7"),
                "red: interfaz con @");
        check(Wireless.parseAddresses("5: wlan0    inet 169.254.3.4/16 scope link wlan0").isEmpty(),
                "red: sin direcciones de enlace local");

        // On the main phone's hotspot: its address there first (it is also the gateway), then the rest.
        List<String> hotspot = Wireless.candidates(a, new Wireless.LocalNetwork("192.168.43.23", 24, "192.168.43.1"));
        check(hotspot.equals(Arrays.asList("192.168.43.1", "192.168.1.75")), "red: en el punto de acceso " + hotspot);
        // Both on the same home wifi: the main phone's wifi address, then the router, then the hotspot.
        List<String> home = Wireless.candidates(a, new Wireless.LocalNetwork("192.168.1.40", 24, "192.168.1.254"));
        check(home.equals(Arrays.asList("192.168.1.75", "192.168.1.254", "192.168.43.1")), "red: en el mismo wifi " + home);
        check(Wireless.candidates(a, null).equals(Arrays.asList("192.168.1.75", "192.168.43.1")), "red: sin wifi aquí");
        // Never prepared over the cable, but on its hotspot: the gateway alone.
        check(Wireless.candidates(new ArrayList<Wireless.Address>(),
                new Wireless.LocalNetwork("192.168.43.23", 24, "192.168.43.1")).equals(Arrays.asList("192.168.43.1")),
                "red: solo la puerta de enlace");
        check(Wireless.describe(a).equals("192.168.1.75 (wifi) y 192.168.43.1 (punto de acceso)"),
                "red: descripción " + Wireless.describe(a));
        check(Wireless.sameSubnet("10.1.2.3", "10.1.9.9", 16) && !Wireless.sameSubnet("10.1.2.3", "10.2.2.3", 16)
                && Wireless.sameSubnet("1.2.3.4", "9.9.9.9", 0) && !Wireless.sameSubnet("1.2.3.4", "1.2.3.5", 32),
                "red: subredes");
    }

    private static void testPhysicalPad() {
        PhysicalPad p = new PhysicalPad();
        check(p.key(PhysicalPad.KEYCODE_BUTTON_A, true) && p.buttons() == HidGamepad.BUTTON_A, "mando físico: A");
        p.key(PhysicalPad.KEYCODE_BUTTON_THUMBL, true);
        check(p.buttons() == (HidGamepad.BUTTON_A | HidGamepad.BUTTON_THUMBL), "mando físico: clic del stick izquierdo");
        p.key(PhysicalPad.KEYCODE_BUTTON_A, false);
        p.key(PhysicalPad.KEYCODE_BUTTON_THUMBL, false);
        check(p.buttons() == 0, "mando físico: soltar");
        check(PhysicalPad.isMenuKey(PhysicalPad.KEYCODE_BUTTON_MODE),
                "mando físico: Home se reconoce para abrir el menú en el modo emulador");
        check(p.key(PhysicalPad.KEYCODE_BUTTON_MODE, true) && p.buttons() == HidGamepad.BUTTON_MODE,
                "mando físico: en el modo mando, Home va al principal");
        p.key(PhysicalPad.KEYCODE_BUTTON_MODE, false);
        check(p.buttons() == 0, "mando físico: soltar Home");
        check(!p.key(4, true), "mando físico: Atrás no es del mando");
        p.key(PhysicalPad.KEYCODE_DPAD_UP, true);
        p.key(PhysicalPad.KEYCODE_DPAD_RIGHT, true);
        check(p.hat() == HidGamepad.HAT_UP_RIGHT, "mando físico: cruceta en diagonal");
        p.key(PhysicalPad.KEYCODE_DPAD_DOWN, true);
        check(p.hat() == HidGamepad.HAT_RIGHT, "mando físico: arriba y abajo se anulan");
        p.reset();
        p.axes(0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f);
        check(p.hat() == HidGamepad.HAT_LEFT, "mando físico: cruceta como eje");
        p.axes(0.5f, -1f, 0f, 0f, 0f, 1f, 0.7f, 0.2f);
        byte[] r = p.report();
        check(p.hat() == HidGamepad.HAT_DOWN && p.buttons() == HidGamepad.BUTTON_L2, "mando físico: gatillo analógico como L2");
        check(Arrays.equals(r, HidGamepad.report(HidGamepad.BUTTON_L2, HidGamepad.HAT_DOWN, 0.5f, -1f, 0f, 0f)),
                "mando físico: reporte");

        byte[] screen = HidGamepad.report(HidGamepad.BUTTON_A, HidGamepad.HAT_UP, 0.3f, 0f, 0f, 0f);
        byte[] physical = HidGamepad.report(HidGamepad.BUTTON_B, HidGamepad.HAT_CENTER, -0.9f, 0.1f, 0f, 0f);
        check(Arrays.equals(HidGamepad.merge(screen, physical),
                HidGamepad.report(HidGamepad.BUTTON_A | HidGamepad.BUTTON_B, HidGamepad.HAT_UP, -0.9f, 0.1f, 0f, 0f)),
                "mando físico: se suma a los controles en pantalla");
        byte[] dpad = HidGamepad.report(0, HidGamepad.HAT_LEFT, 0f, 0f, 0f, 0f);
        check(HidGamepad.merge(screen, dpad)[10] == HidGamepad.HAT_LEFT, "mando físico: su cruceta manda");
        check(Arrays.equals(HidGamepad.merge(HidGamepad.neutralReport(), HidGamepad.neutralReport()),
                HidGamepad.neutralReport()), "mando físico: neutro con neutro");
    }

    private static void testWirelessServices() throws Exception {
        AdbSigner signer = newSigner();
        FakeAdbd device = new FakeAdbd();
        device.serveOnce();
        SocketTransport t = SocketTransport.connect("127.0.0.1", device.port(), 2000);
        check(t.remoteAddress().equals("127.0.0.1"), "red: dirección del otro lado");
        AdbConnection adb = AdbConnection.connect(t, signer, null, 10000);
        List<Wireless.Address> a = Wireless.parseAddresses(AdbServices.shell(adb, Wireless.ADDRESSES_COMMAND, 64 * 1024));
        check(a.size() == 2, "red: direcciones leídas por adb");
        String answer = AdbServices.tcpip(adb, SocketTransport.DEFAULT_PORT);
        check(AdbServices.confirmedRestart(answer) && device.services.contains("tcpip:5555"),
                "red: adb tcpip 5555 (" + answer + ")");
        check(AdbServices.confirmedRestart(AdbServices.usb(adb)) && device.services.contains("usb:"),
                "red: adb usb de vuelta");
        check(!AdbServices.confirmedRestart("") && !AdbServices.confirmedRestart(null), "red: sin confirmación");
        adb.close();
        try {
            SocketTransport.connect("127.0.0.1", 1, 1000).close();
            check(false, "red: puerto cerrado debería fallar");
        } catch (IOException expected) {
            check(true, "red: puerto cerrado falla rápido");
        }
    }

    /** Wireless debugging: pairing with the code, then ADB inside TLS 1.3, against fakes in Java. */
    private static void testWirelessDebugging() throws Exception {
        TestIdentity me = new TestIdentity("PantallaDual@prueba");

        FakePairingServer pairing = new FakePairingServer("482916", "adb-R5CX12345-AbCdEf");
        Thread t = pairing.serveOnce();
        String guid = PairingClient.pair(new Socket("127.0.0.1", pairing.port()), "482916", me);
        t.join(5000);
        check(guid.equals("adb-R5CX12345-AbCdEf"), "emparejamiento: llega el GUID del principal");
        check(me.publicKeyString().equals(pairing.receivedKey), "emparejamiento: el principal recibe nuestra llave");

        FakePairingServer wrong = new FakePairingServer("482916", "adb-R5CX12345-AbCdEf");
        Thread t2 = wrong.serveOnce();
        String problem = null;
        try {
            PairingClient.pair(new Socket("127.0.0.1", wrong.port()), "482917", me);
        } catch (IOException e) {
            problem = e.getMessage();
        }
        t2.join(5000);
        check(PairingClient.WRONG_CODE.equals(problem), "emparejamiento: un código equivocado se explica");
        check(wrong.receivedKey == null, "emparejamiento: con otro código el principal no guarda nuestra llave");

        TestIdentity adbd = new TestIdentity("adbd");
        FakeAdbd d = new FakeAdbd();
        d.tlsServer = TestTls.server(adbd, me.keys.getPublic());
        d.serveOnce();
        AdbConnection c = AdbConnection.connect(SocketTransport.connect("127.0.0.1", d.port(), 2000), null, me,
                null, 5000);
        check(c.getDeviceBanner().contains("SM-S921B"), "TLS: el CNXN llega cifrado");
        String addresses = AdbServices.shell(c, Wireless.ADDRESSES_COMMAND, 65536);
        check(addresses.equals(FakeAdbd.IP_ADDRESSES), "TLS: un comando por el canal cifrado");
        check(d.tlsSessions == 1, "TLS: el principal aceptó la llave emparejada");
        c.close();

        FakeAdbd stranger = new FakeAdbd();
        stranger.tlsServer = TestTls.server(adbd, new TestIdentity("otro").keys.getPublic());
        stranger.serveOnce();
        problem = null;
        try {
            AdbConnection.connect(SocketTransport.connect("127.0.0.1", stranger.port(), 2000), null, me, null,
                    5000);
        } catch (IOException e) {
            problem = e.getMessage();
        }
        check(AdbConnection.NOT_PAIRED.equals(problem), "TLS: una llave sin emparejar se explica");

        FakeAdbd noIdentity = new FakeAdbd();
        noIdentity.tlsServer = TestTls.server(adbd, me.keys.getPublic());
        noIdentity.serveOnce();
        problem = null;
        try {
            AdbConnection.connect(SocketTransport.connect("127.0.0.1", noIdentity.port(), 2000), null, null, null,
                    5000);
        } catch (IOException e) {
            problem = e.getMessage();
        }
        check(problem != null && problem.contains("empareja"), "TLS: sin emparejar, el mensaje lo dice");
    }

    private static void testEndToEnd() throws Exception {
        AdbSigner signer = newSigner();
        FakeAdbd device = new FakeAdbd();

        // First connection: unknown key, the device asks the user.
        device.serveOnce();
        final int[] prompts = {0};
        AdbConnection.AuthListener listener = new AdbConnection.AuthListener() {
            @Override
            public void onAuthorizationRequested() {
                prompts[0]++;
            }
        };
        AdbConnection adb = AdbConnection.connect(new SocketTransport(new Socket("127.0.0.1", device.port())),
                signer, listener, 10000);
        check(prompts[0] == 1 && device.authPrompts == 1, "primera conexión pide autorización");
        check(adb.getDeviceBanner().contains("SM-S921B"), "banner del dispositivo");

        byte[] jar = new byte[150000];
        new Random(2).nextBytes(jar);
        AdbSync.push(adb, jar, "/data/local/tmp/prueba.jar", AdbSync.MODE_FILE_0644);
        check(Arrays.equals(device.files.get("/data/local/tmp/prueba.jar"), jar), "push íntegro");
        check("33188".equals(device.fileModes.get("/data/local/tmp/prueba.jar")), "modo del archivo");

        ScrcpySession.Config cfg = new ScrcpySession.Config();
        cfg.width = 1080;
        cfg.height = 1920;
        cfg.dpi = 480;
        ScrcpySession session = ScrcpySession.start(adb, jar, cfg);
        String cmd = device.shellCommands.get(device.shellCommands.size() - 1);
        check(cmd.startsWith("CLASSPATH=/data/local/tmp/pantalla-dual-server.jar app_process / com.genymobile.scrcpy.Server 5.0.1 "),
                "comando del servidor: " + cmd);
        check(cmd.contains(" new_display=1080x1920/480") && cmd.contains(" tunnel_forward=true")
                && cmd.contains(" audio=false") && cmd.contains(" display_ime_policy=local")
                && cmd.contains(" vd_system_decorations=true"), "opciones del servidor");
        check(session.getDeviceName().equals("SM-S921B"), "nombre del dispositivo");

        VideoPacketReader reader = new VideoPacketReader(session.getVideoInput());
        VideoPacketReader.Packet p = reader.next();
        check(p.type == VideoPacketReader.Packet.SESSION && p.width == 1080 && p.height == 1920, "metadatos de sesión");
        p = reader.next();
        check(p.type == VideoPacketReader.Packet.CONFIG && Arrays.equals(p.data, FakeAdbd.CONFIG_DATA), "paquete de configuración");
        p = reader.next();
        check(p.type == VideoPacketReader.Packet.FRAME && p.keyFrame && p.ptsUs == 1000
                && Arrays.equals(p.data, FakeAdbd.FRAME1), "cuadro clave partido en dos mensajes");
        p = reader.next();
        check(p.type == VideoPacketReader.Packet.FRAME && !p.keyFrame && p.ptsUs == 2000
                && Arrays.equals(p.data, FakeAdbd.FRAME2), "segundo cuadro");
        p = reader.next();
        check(p.type == VideoPacketReader.Packet.FRAME && p.ptsUs == 3000
                && Arrays.equals(p.data, FakeAdbd.FRAME3), "tercer cuadro");

        Controller controller = new Controller(session.getControlOutput(), session.getControlInput());
        controller.touch(ControlMessages.ACTION_DOWN, 0, 100, 200, 1080, 1920, 1.0f);
        controller.pressKey(ControlMessages.KEYCODE_BACK);
        controller.startApp("com.example");
        int expected = 32 + 14 + 14 + 2 + 11;
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            synchronized (device.controlBytes) {
                if (device.controlBytes.size() >= expected) {
                    break;
                }
            }
            Thread.sleep(20);
        }
        byte[] ctl;
        synchronized (device.controlBytes) {
            ctl = device.controlBytes.toByteArray();
        }
        check(ctl.length == expected, "bytes de control: " + ctl.length);
        ByteBuffer t = ByteBuffer.wrap(ctl);
        check(t.get() == 2 && t.get() == 0 && t.getLong() == 0 && t.getInt() == 100 && t.getInt() == 200
                && t.getShort() == 1080 && t.getShort() == 1920 && t.getShort() == (short) 0xffff
                && t.getInt() == 0 && t.getInt() == 0, "mensaje de toque");
        check(t.get() == 0 && t.get() == 0 && t.getInt() == 4, "tecla atrás (bajar)");
        t.position(32 + 14);
        check(t.get() == 0 && t.get() == 1 && t.getInt() == 4, "tecla atrás (soltar)");
        t.position(32 + 28);
        check(t.get() == 16 && t.get() == 11, "abrir app");
        String trips = null;
        for (int i = 0; i < 100 && (trips == null || controller.isBusy()); i++) {
            if (trips == null) {
                trips = session.controlRoundTrips().takeSummary(); // the last OKAY may still be on its way
            }
            Thread.sleep(20);
        }
        check(trips != null && trips.matches("\\d+ ms \\(máx \\d+\\)"),
                "ida y vuelta de los mensajes de control: " + trips);
        check(!controller.isBusy() && !controller.isClosed(), "control: nada pendiente al terminar");

        DeviceInfo info = DeviceInfo.query(adb);
        check(info.sdk == 35 && info.displayName().equals("Samsung SM-S921B") && info.supportsVirtualDisplay(),
                "getprop: Android 15, «Samsung SM-S921B»");

        // Second server, control only, for the virtual gamepad.
        ScrcpySession pad = ScrcpySession.startControlOnly(adb, jar);
        String padCmd = device.shellCommands.get(device.shellCommands.size() - 1);
        check(padCmd.startsWith("CLASSPATH=/data/local/tmp/pantalla-dual-pad.jar app_process / "
                + "com.genymobile.scrcpy.Server 5.0.1 "), "comando del servidor del control: " + padCmd);
        check(padCmd.contains(" video=false") && padCmd.contains(" audio=false") && padCmd.contains(" control=true")
                && padCmd.contains(" power_on=false") && padCmd.contains(" tunnel_forward=true")
                && !padCmd.contains("new_display") && !padCmd.contains("display_id"),
                "servidor del control: solo control y en la pantalla principal");
        check(Arrays.equals(device.files.get("/data/local/tmp/pantalla-dual-pad.jar"), jar),
                "el control usa su propia copia del servidor");
        check(pad.getDeviceName().equals("SM-S921B") && pad.getVideoInput() == null,
                "servidor del control: byte inicial y nombre leídos, sin video");
        Controller padCtl = new Controller(pad.getControlOutput(), pad.getControlInput());
        byte[] create = ControlMessages.uhidCreate(HidGamepad.HID_ID, HidGamepad.VENDOR_ID, HidGamepad.PRODUCT_ID,
                HidGamepad.NAME, HidGamepad.reportDescriptor());
        byte[] input = ControlMessages.uhidInput(HidGamepad.HID_ID,
                HidGamepad.report(HidGamepad.BUTTON_A, HidGamepad.HAT_UP, 0.5f, 0f, 0f, 0f));
        byte[] destroy = ControlMessages.uhidDestroy(HidGamepad.HID_ID);
        padCtl.send(create);
        padCtl.send(input);
        padCtl.send(destroy);
        int padExpected = create.length + input.length + destroy.length;
        deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            synchronized (device.padControlBytes) {
                if (device.padControlBytes.size() >= padExpected) {
                    break;
                }
            }
            Thread.sleep(20);
        }
        byte[] padBytes;
        synchronized (device.padControlBytes) {
            padBytes = device.padControlBytes.toByteArray();
        }
        byte[] padWanted = new byte[padExpected];
        System.arraycopy(create, 0, padWanted, 0, create.length);
        System.arraycopy(input, 0, padWanted, create.length, input.length);
        System.arraycopy(destroy, 0, padWanted, create.length + input.length, destroy.length);
        check(Arrays.equals(padBytes, padWanted), "UHID crear, reporte y destruir llegan intactos al segundo servidor");
        synchronized (device.controlBytes) {
            check(device.controlBytes.size() == expected, "el control no se mezcla con el canal de la pantalla");
        }
        padCtl.close();
        pad.close();

        List<AppListParser.App> apps = ScrcpySession.listApps(adb, jar);
        check(apps.size() == 4, "lista de apps por ADB");
        check(device.files.containsKey("/data/local/tmp/pantalla-dual-apps.jar"), "servidor copiado para la lista");
        check(device.shellCommands.contains("rm -f /data/local/tmp/pantalla-dual-apps.jar"), "limpieza de la lista");

        controller.close();
        session.close();
        Thread.sleep(300);
        boolean shellClosed = false;
        for (String s : device.closedServices) {
            if (s.startsWith("shell:CLASSPATH=/data/local/tmp/pantalla-dual-server.jar")) {
                shellClosed = true;
            }
        }
        check(shellClosed, "cerrar la sesión detiene el servidor");
        boolean padClosed = false;
        for (String s : device.closedServices) {
            if (s.startsWith("shell:CLASSPATH=/data/local/tmp/pantalla-dual-pad.jar")) {
                padClosed = true;
            }
        }
        check(padClosed, "cerrar el control detiene su servidor (y con él el dispositivo HID)");
        check(device.okaysFromHost == device.writesToHost,
                "el host confirmó cada mensaje (" + device.okaysFromHost + "/" + device.writesToHost + ")");
        adb.close();
        check(device.error == null, "dispositivo simulado sin errores: " + device.error);

        // Second connection: the key is already authorized, no prompt.
        device.serveOnce();
        prompts[0] = 0;
        AdbConnection again = AdbConnection.connect(new SocketTransport(new Socket("127.0.0.1", device.port())),
                signer, listener, 10000);
        check(prompts[0] == 0 && device.authPrompts == 1, "reconexión sin volver a pedir autorización");
        again.close();
        check(device.error == null, "dispositivo simulado sin errores: " + device.error);
        BigInteger unused = BigInteger.ONE; // keep import in use for older javac lint
        check(unused.signum() == 1, "fin");
    }

    /**
     * The same session over a simulated USB link. With 0.2's framing every packet arrives;
     * with 0.1's (16 KiB requests regardless of the message), the stream must get stuck.
     */
    private static void testUsb() throws Exception {
        AdbSigner signer = newSigner();
        byte[] jar = new byte[90000];
        new Random(3).nextBytes(jar);
        ScrcpySession.Config cfg = new ScrcpySession.Config();
        cfg.width = 1080;
        cfg.height = 1920;
        cfg.dpi = 480;

        FakeAdbd device = new FakeAdbd();
        SimulatedUsb usb = new SimulatedUsb(2000);
        device.serveUsb(usb);
        AdbConnection adb = AdbConnection.connect(new BulkTransport(usb.hostPipe()), signer, null, 10000);
        ScrcpySession session = ScrcpySession.start(adb, jar, cfg);
        VideoPacketReader reader = new VideoPacketReader(session.getVideoInput());
        int frames = 0;
        boolean contentOk = true;
        for (int i = 0; i < 5; i++) {
            VideoPacketReader.Packet p = reader.next();
            if (p.type == VideoPacketReader.Packet.FRAME) {
                frames++;
                byte[] expected = p.ptsUs == 1000 ? FakeAdbd.FRAME1 : p.ptsUs == 2000 ? FakeAdbd.FRAME2 : FakeAdbd.FRAME3;
                contentOk &= Arrays.equals(p.data, expected);
            }
        }
        check(frames == 3 && contentOk, "USB 0.2: los tres cuadros llegan completos");
        check(usb.zeroLengthPacketsFromHost > 0, "USB 0.2: paquete de longitud cero tras escrituras de 16 KiB");
        session.close();
        adb.close();
        Thread.sleep(200);
        check(device.error == null, "USB 0.2: dispositivo simulado sin errores: " + device.error);

        FakeAdbd device01 = new FakeAdbd();
        SimulatedUsb usb01 = new SimulatedUsb(1500);
        device01.serveUsb(usb01);
        final String[] stall = {null};
        final io.github.isoledadss.dualscreen.adb.BulkPipe raw = usb01.hostPipe();
        io.github.isoledadss.dualscreen.adb.BulkPipe watched = new io.github.isoledadss.dualscreen.adb.BulkPipe() {
            @Override
            public int readTransfer(byte[] b, int off, int len) throws IOException {
                try {
                    return raw.readTransfer(b, off, len);
                } catch (IOException e) {
                    if (stall[0] == null) {
                        stall[0] = e.getMessage();
                    }
                    throw e;
                }
            }

            @Override
            public void writeTransfer(byte[] b, int off, int len) throws IOException {
                raw.writeTransfer(b, off, len);
            }

            @Override
            public int maxPacketSize() {
                return raw.maxPacketSize();
            }

            @Override
            public void close() {
                raw.close();
            }
        };
        int packetsBeforeStall = 0;
        boolean sessionStarted = false;
        try {
            AdbConnection adb01 = AdbConnection.connect(new LegacyTransport(watched), signer, null, 10000);
            ScrcpySession s01 = ScrcpySession.start(adb01, jar, cfg);
            sessionStarted = true;
            VideoPacketReader r01 = new VideoPacketReader(s01.getVideoInput());
            for (int i = 0; i < 5; i++) {
                r01.next();
                packetsBeforeStall++;
            }
        } catch (IOException e) {
            // expected
        }
        check(sessionStarted, "USB 0.1: conecta y arranca, igual que en tu Z2 Play");
        check(packetsBeforeStall < 5 && stall[0] != null && stall[0].startsWith("STALL"),
                "USB 0.1: el video se traba (" + stall[0] + ")");
        System.out.println("  0.1 en USB simulado: " + packetsBeforeStall + " paquetes y luego " + stall[0]);
    }

    /** The 0.1 read strategy, kept only to show the bug: always ask for 16 KiB. */
    static final class LegacyTransport implements AdbTransport {
        private final io.github.isoledadss.dualscreen.adb.BulkPipe pipe;
        private final byte[] buffer = new byte[16384];
        private int position;
        private int length;

        LegacyTransport(io.github.isoledadss.dualscreen.adb.BulkPipe pipe) {
            this.pipe = pipe;
        }

        private final Object writeLock = new Object();

        @Override
        public void readFully(byte[] b, int off, int len) throws IOException {
            while (len > 0) {
                if (position >= length) {
                    int n;
                    do {
                        n = pipe.readTransfer(buffer, 0, buffer.length);
                    } while (n == 0);
                    position = 0;
                    length = n;
                }
                int n = Math.min(len, length - position);
                System.arraycopy(buffer, position, b, off, n);
                position += n;
                off += n;
                len -= n;
            }
        }

        @Override
        public void write(byte[] header, byte[] payload, int offset, int len) throws IOException {
            synchronized (writeLock) { // separate from reads, as in 0.1
                pipe.writeTransfer(header, 0, header.length);
                if (len > 0) {
                    pipe.writeTransfer(payload, offset, len);
                }
            }
        }

        @Override
        public void close() {
            pipe.close();
        }
    }
}

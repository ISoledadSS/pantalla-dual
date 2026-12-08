// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.video;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** Checks of the video package that need package-private access; called from SelfTest. */
public final class VideoChecks {

    public interface Check {
        void check(boolean condition, String what);
    }

    private VideoChecks() {
    }

    public static void run(Check c) {
        expGolomb(c);
        escaping(c);
        annexB(c);
        stats(c);
        blackBorders(c);
    }

    /** A frame w x h of video black with a little noise, and {@code box} = {x0, y0, x1, y1} painted. */
    private static int[] frame(int w, int h, int[] box, int boxColor) {
        int[] px = new int[w * h];
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < px.length; i++) {
            int n = random.nextInt(14); // compression noise around black
            px[i] = 0xff000000 | (n << 16) | (n << 8) | random.nextInt(18);
        }
        if (box != null) {
            for (int y = box[1]; y < box[3]; y++) {
                for (int x = box[0]; x < box[2]; x++) {
                    px[y * w + x] = boxColor;
                }
            }
        }
        return px;
    }

    private static boolean near(float[] got, float l, float t, float r, float b, float slack) {
        return got != null && Math.abs(got[0] - l) <= slack && Math.abs(got[1] - t) <= slack
                && Math.abs(got[2] - r) <= slack && Math.abs(got[3] - b) <= slack;
    }

    private static void blackBorders(Check c) {
        int w = 200;
        int h = 113;
        float slack = 1.5f / h;
        // The launcher on the POCO: a box at the top right, 57 % by 39 %, black elsewhere.
        float[] p = BlackBorders.find(frame(w, h, new int[]{86, 0, 200, 44}, 0xffb0a0c0), w, h);
        c.check(near(p, 0.43f, 0f, 1f, 44f / h, slack), "recorte: recuadro arriba a la derecha");
        // The first video: a box at the bottom left, black above and to the right.
        p = BlackBorders.find(frame(w, h, new int[]{0, 17, 140, 113}, 0xff6050a0), w, h);
        c.check(near(p, 0f, 17f / h, 0.7f, 1f, slack), "recorte: recuadro abajo a la izquierda");
        // Dark but not black (a night sky in the art) is still picture.
        p = BlackBorders.find(frame(w, h, new int[]{40, 20, 160, 100}, 0xff141030), w, h);
        c.check(near(p, 0.2f, 20f / h, 0.8f, 100f / h, slack), "recorte: lo oscuro con color cuenta como imagen");
        // Very dark art (a night sky) is still picture; black read as 16 (the wrong colour range) is not.
        p = BlackBorders.find(frame(w, h, new int[]{0, 17, 140, 113}, 0xff0c0818), w, h);
        c.check(near(p, 0f, 17f / h, 0.7f, 1f, slack), "recorte: un cielo casi negro cuenta como imagen");
        int[] grey = frame(w, h, new int[]{86, 0, 200, 44}, 0xffb0a0c0);
        for (int i = 0; i < grey.length; i++) {
            if ((grey[i] & 0xffffff) != 0xb0a0c0) {
                grey[i] = 0xff101010 + (i % 4) * 0x010101;
            }
        }
        p = BlackBorders.find(grey, w, h);
        c.check(near(p, 0.43f, 0f, 1f, 44f / h, slack), "recorte: el negro leído como 16 sigue siendo borde");
        // A whole picture, or black thinner than 2 % on every side: nothing to cut.
        p = BlackBorders.find(frame(w, h, new int[]{0, 0, 200, 113}, 0xff808080), w, h);
        c.check(p != null && BlackBorders.isWhole(p), "recorte: sin bordes no hay nada que cortar");
        p = BlackBorders.find(frame(w, h, new int[]{2, 1, 198, 112}, 0xff808080), w, h);
        c.check(p != null && BlackBorders.isWhole(p), "recorte: un borde de 1 % no se corta");
        // All black, or a spot too small to be a box: no telling, the frame stays whole.
        c.check(BlackBorders.find(frame(w, h, null, 0), w, h) == null, "recorte: negro con ruido no se recorta");
        p = BlackBorders.find(frame(w, h, new int[]{90, 50, 110, 62}, 0xffffffff), w, h);
        c.check(p == null, "recorte: una mancha chica no es un recuadro");
        // Stray bright pixels in the black do not widen the box.
        int[] px = frame(w, h, new int[]{86, 0, 200, 44}, 0xffb0a0c0);
        px[100 * w + 5] = 0xffffffff;
        px[80 * w + 30] = 0xffffffff;
        p = BlackBorders.find(px, w, h);
        c.check(near(p, 0.43f, 0f, 1f, 44f / h, slack), "recorte: píxeles sueltos no agrandan el recuadro");
        c.check(BlackBorders.find(new int[10], 0, 0) == null && BlackBorders.find(new int[3], 2, 2) == null,
                "recorte: un cuadro vacío o incompleto no se mide");
    }

    private static void expGolomb(Check c) {
        long[] unsigned = {0, 1, 2, 3, 7, 8, 254, 255, 256, 65535, 4294967294L};
        long[] signed = {0, 1, -1, 2, -2, 127, -128, 100000, -100000};
        H264.BitWriter w = new H264.BitWriter(64);
        for (long v : unsigned) {
            w.ue(v);
        }
        for (long v : signed) {
            w.se(v);
        }
        w.u(5, 0x15);
        w.trailingBits();
        H264.BitReader r = new H264.BitReader(w.toByteArray());
        boolean ok = true;
        for (long v : unsigned) {
            ok &= r.ue() == v;
        }
        for (long v : signed) {
            ok &= r.se() == v;
        }
        ok &= r.u(5) == 0x15 && r.u(1) == 1;
        c.check(ok, "Exp-Golomb: ue, se y bits sueltos de ida y vuelta");
    }

    private static void escaping(Check c) {
        byte[] tricky = {0, 0, 0, 0, 0, 1, 0, 0, 2, 0, 0, 3, 0, 0, 4, 5, 0, 0, 0, 3, 9};
        byte[] escaped = H264.escape(tricky);
        boolean clean = true;
        for (int i = 0; i + 2 < escaped.length; i++) {
            if (escaped[i] == 0 && escaped[i + 1] == 0 && escaped[i + 2] <= 2) {
                clean = false;
            }
        }
        c.check(clean, "escape: sin 00 00 00/01/02 dentro de la NAL");
        c.check(Arrays.equals(H264.unescape(escaped, 0, escaped.length), tricky), "escape y unescape de ida y vuelta");
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p, 0, p.length);
        }
        return out.toByteArray();
    }

    private static void annexB(Check c) {
        byte[] sc4 = {0, 0, 0, 1};
        byte[] sc3 = {0, 0, 1};
        byte[] sps = SpsTool.synthPoc1();
        byte[] pps = {0x68, (byte) 0xEE, 0x3C, (byte) 0x80};
        byte[] idr = {0x65, (byte) 0x88, (byte) 0x84, 0x00, 0x00, 0x03, 0x01, 0x12, 0x34};
        byte[] stream = join(sc4, sps, sc4, pps, sc3, idr);
        byte[] out = H264.patchAnnexB(stream);
        c.check(out != stream, "Annex B: el SPS sin VUI se corrige");
        int ppsAt = indexOf(out, join(sc4, pps, sc3, idr));
        c.check(ppsAt > 4 && ppsAt + 4 + pps.length + 3 + idr.length == out.length,
                "Annex B: PPS y cuadro intactos, en su lugar");
        byte[] newSps = Arrays.copyOfRange(out, 4, ppsAt);
        H264.Parsed p = H264.parse(newSps);
        c.check(p.hasVui && p.hasRestriction && p.reorder == 0 && p.maxDec == 2 && p.numRefFrames == 2,
                "Annex B: SPS con 0 cuadros de reordenamiento y búfer de 2 (sus 2 referencias)");
        c.check(H264.patchAnnexB(out) == out, "Annex B: corregir dos veces no cambia nada");
        byte[] noSps = join(sc4, pps, sc3, idr);
        c.check(H264.patchAnnexB(noSps) == noSps, "Annex B: un cuadro sin SPS no se copia");
        byte[] truncated = Arrays.copyOf(sps, sps.length - 3);
        byte[] broken = join(sc4, truncated, sc4, pps);
        c.check(H264.rewriteSps(truncated) == null && H264.patchAnnexB(broken) == broken,
                "Annex B: un SPS que no se entiende se deja como está");
        c.check(H264.hasUnreadableSps(broken) && !H264.hasUnreadableSps(stream) && !H264.hasUnreadableSps(out)
                        && !H264.hasUnreadableSps(noSps),
                "Annex B: distingue un SPS ilegible de uno ya corregido");
        c.check(H264.patchAnnexB(new byte[0]).length == 0 && H264.patchAnnexB(null) == null,
                "Annex B: entradas vacías");
    }

    private static int indexOf(byte[] data, byte[] part) {
        outer:
        for (int i = 0; i + part.length <= data.length; i++) {
            for (int j = 0; j < part.length; j++) {
                if (data[i + j] != part[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static void stats(Check c) {
        final long[] clock = {0};
        VideoStats stats = new VideoStats() {
            @Override
            long now() {
                return clock[0];
            }
        };
        stats.setDecoder("OMX.qcom.video.decoder.avc", "baja latencia Qualcomm");
        stats.setSpsState("SPS corregido");
        for (int i = 0; i < 60; i++) {
            clock[0] = i * 16_666_667L;
            stats.queued(i * 16_667L, 10_000);
            clock[0] += 8_000_000L;
            stats.rendered(i * 16_667L);
        }
        clock[0] = 1_000_000_000L;
        String text = stats.snapshot();
        c.check(text.startsWith("60 fps · decodificar 8 ms (máx 8) · 4.8 Mbit/s\n"),
                "estadísticas: fps, tiempo en el decodificador y bitrate: " + text.replace('\n', '|'));
        c.check(text.endsWith("OMX.qcom.video.decoder.avc · baja latencia Qualcomm · SPS corregido"),
                "estadísticas: decodificador y modo");
        clock[0] = 2_000_000_000L;
        c.check(stats.snapshot().startsWith("0 fps · decodificar - · 0.0 Mbit/s"), "estadísticas: ventana nueva");

        // A burst after a hiccup: three frames decoded together, only the newest is shown.
        for (int i = 0; i < 3; i++) {
            stats.queued(1_000_000L + i, 5_000);
        }
        clock[0] += 30_000_000L;
        stats.skipped(1_000_000L);
        stats.skipped(1_000_001L);
        stats.rendered(1_000_002L);
        clock[0] = 3_000_000_000L;
        text = stats.snapshot();
        c.check(text.startsWith("1 fps · decodificar 30 ms (máx 30) · 0.1 Mbit/s · 2 cuadros saltados\n"),
                "estadísticas: los cuadros saltados cuentan en el tiempo, no en los fps: " + text.replace('\n', '|'));
        clock[0] = 4_000_000_000L;
        c.check(!stats.snapshot().contains("saltad"), "estadísticas: sin saltos no se menciona");
    }
}

// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.video;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Command line helper for tools/test_sps.sh: rewrites the SPS of H.264 Annex B files the way
 * the app does, or removes their VUI / bitstream restriction to build the inputs the app will
 * meet (Android encoders rarely send restrictions; x264 always does).
 *
 *   patch IN OUT              what the app does before feeding the decoder
 *   strip-restriction IN OUT  bitstream_restriction_flag = 0 in every SPS
 *   strip-vui IN OUT          vui_parameters_present_flag = 0 in every SPS
 *   synth-poc1 OUT            a lone SPS with pic_order_cnt_type 1 and no VUI
 */
public final class SpsTool {

    private SpsTool() {
    }

    public static void main(String[] args) throws IOException {
        String mode = args[0];
        if (mode.equals("synth-poc1")) {
            Files.write(Paths.get(args[1]), annexB(synthPoc1()));
            return;
        }
        byte[] in = Files.readAllBytes(Paths.get(args[1]));
        byte[] out;
        if (mode.equals("patch")) {
            out = H264.patchAnnexB(in);
            System.out.println(out == in ? "sin cambios" : "corregido");
        } else if (mode.equals("strip-restriction") || mode.equals("strip-vui")) {
            out = transformSps(in, mode.equals("strip-vui"));
        } else {
            throw new IllegalArgumentException(mode);
        }
        Files.write(Paths.get(args[2]), out);
    }

    private static byte[] transformSps(byte[] data, boolean wholeVui) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        int copied = 0;
        int i = 0;
        while (true) {
            int start = H264.findStartCode(data, i);
            if (start < 0) {
                break;
            }
            int nalStart = start + 3;
            int next = H264.findStartCode(data, nalStart);
            int nalEnd = next < 0 ? data.length : next;
            while (nalEnd > nalStart && data[nalEnd - 1] == 0) {
                nalEnd--;
            }
            if ((data[nalStart] & 0x1f) == H264.NAL_SPS) {
                byte[] nal = new byte[nalEnd - nalStart];
                System.arraycopy(data, nalStart, nal, 0, nal.length);
                byte[] stripped = strip(nal, wholeVui);
                out.write(data, copied, nalStart - copied);
                out.write(stripped, 0, stripped.length);
                copied = nalEnd;
            }
            if (next < 0) {
                break;
            }
            i = next;
        }
        out.write(data, copied, data.length - copied);
        return out.toByteArray();
    }

    static byte[] strip(byte[] nal, boolean wholeVui) {
        H264.Parsed p = H264.parse(nal);
        H264.BitWriter w = new H264.BitWriter(p.rbsp.length);
        if (wholeVui) {
            w.copy(p.rbsp, 0, p.vuiFlagPos);
            w.u(1, 0);
        } else {
            if (!p.hasRestriction) {
                return nal;
            }
            w.copy(p.rbsp, 0, p.restrictionPos);
            w.u(1, 0);
        }
        w.trailingBits();
        return H264.withHeader(nal[0], w.toByteArray());
    }

    /** Main profile, 1120x840 (cropped from 848 lines), POC type 1 with a 2-entry cycle, 2 refs. */
    static byte[] synthPoc1() {
        H264.BitWriter w = new H264.BitWriter(32);
        w.u(8, 77);  // profile_idc: Main
        w.u(8, 0);   // constraint flags
        w.u(8, 31);  // level_idc
        w.ue(0);     // seq_parameter_set_id
        w.ue(0);     // log2_max_frame_num_minus4
        w.ue(1);     // pic_order_cnt_type
        w.u(1, 0);   // delta_pic_order_always_zero_flag
        w.se(-1);    // offset_for_non_ref_pic
        w.se(0);     // offset_for_top_to_bottom_field
        w.ue(2);     // num_ref_frames_in_pic_order_cnt_cycle
        w.se(1);
        w.se(2);
        w.ue(2);     // max_num_ref_frames
        w.u(1, 0);   // gaps_in_frame_num_value_allowed_flag
        w.ue(69);    // pic_width_in_mbs_minus1: 70 x 16 = 1120
        w.ue(52);    // pic_height_in_map_units_minus1: 53 x 16 = 848
        w.u(1, 1);   // frame_mbs_only_flag
        w.u(1, 1);   // direct_8x8_inference_flag
        w.u(1, 1);   // frame_cropping_flag
        w.ue(0);
        w.ue(0);
        w.ue(0);
        w.ue(4);     // 4 x 2 lines: 848 -> 840
        w.u(1, 0);   // vui_parameters_present_flag
        w.trailingBits();
        return H264.withHeader((byte) 0x67, w.toByteArray());
    }

    private static byte[] annexB(byte[] nal) {
        byte[] out = new byte[4 + nal.length];
        out[3] = 1;
        System.arraycopy(nal, 0, out, 4, nal.length);
        return out;
    }
}

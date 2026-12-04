// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.video;

import java.io.ByteArrayOutputStream;

/**
 * H.264 helpers for low latency decoding.
 *
 * Android encoders usually emit an SPS without VUI bitstream restrictions. A decoder that reads
 * such a stream must assume frames may come out of order and keep several of them in its
 * picture buffer before showing the first one: tens of milliseconds of delay. scrcpy's own
 * client avoids it with FFmpeg's low-delay flag; hardware decoders have no such flag, so we
 * say it in the stream: bitstream_restriction_flag = 1, max_num_reorder_frames = 0 and
 * max_dec_frame_buffering = max_num_ref_frames. Everything before the VUI is copied bit for bit.
 */
public final class H264 {

    public static final int NAL_SPS = 7;

    private H264() {
    }

    /** What happened to the last SPS, for the statistics overlay and the tests. */
    public static final class SpsPatch {
        public final byte[] nal;
        public final boolean addedVui;
        public final boolean addedRestriction;
        public final int numRefFrames;
        public final int numReorderFrames;
        public final int maxDecFrameBuffering;

        SpsPatch(byte[] nal, boolean addedVui, boolean addedRestriction, int numRefFrames, int numReorderFrames,
                 int maxDecFrameBuffering) {
            this.nal = nal;
            this.addedVui = addedVui;
            this.addedRestriction = addedRestriction;
            this.numRefFrames = numRefFrames;
            this.numReorderFrames = numReorderFrames;
            this.maxDecFrameBuffering = maxDecFrameBuffering;
        }
    }

    /**
     * Rewrites every SPS of an Annex B buffer. Returns the same array when it holds no SPS or
     * when no SPS needs a change, so frames without headers cost one scan and no copy.
     */
    public static byte[] patchAnnexB(byte[] data) {
        if (data == null || data.length < 5) {
            return data;
        }
        ByteArrayOutputStream out = null;
        int copied = 0;
        int i = 0;
        while (true) {
            int start = findStartCode(data, i);
            if (start < 0) {
                break;
            }
            int nalStart = start + 3;
            int next = findStartCode(data, nalStart);
            int nalEnd = next < 0 ? data.length : next;
            // A zero just before the next start code belongs to it (4-byte start code).
            while (nalEnd > nalStart && data[nalEnd - 1] == 0) {
                nalEnd--;
            }
            if (nalEnd > nalStart && (data[nalStart] & 0x1f) == NAL_SPS) {
                byte[] nal = new byte[nalEnd - nalStart];
                System.arraycopy(data, nalStart, nal, 0, nal.length);
                SpsPatch patch = rewriteSps(nal);
                if (patch != null && patch.nal != nal) {
                    if (out == null) {
                        out = new ByteArrayOutputStream(data.length + 32);
                    }
                    out.write(data, copied, nalStart - copied);
                    out.write(patch.nal, 0, patch.nal.length);
                    copied = nalEnd;
                }
            }
            if (next < 0) {
                break;
            }
            i = next;
        }
        if (out == null) {
            return data;
        }
        out.write(data, copied, data.length - copied);
        return out.toByteArray();
    }

    /** True if the buffer holds an SPS this class cannot read (and therefore leaves alone). */
    public static boolean hasUnreadableSps(byte[] data) {
        if (data == null) {
            return false;
        }
        int i = 0;
        while (true) {
            int start = findStartCode(data, i);
            if (start < 0) {
                return false;
            }
            int nalStart = start + 3;
            int next = findStartCode(data, nalStart);
            int nalEnd = next < 0 ? data.length : next;
            while (nalEnd > nalStart && data[nalEnd - 1] == 0) {
                nalEnd--;
            }
            if (nalEnd > nalStart && (data[nalStart] & 0x1f) == NAL_SPS) {
                byte[] nal = new byte[nalEnd - nalStart];
                System.arraycopy(data, nalStart, nal, 0, nal.length);
                if (rewriteSps(nal) == null) {
                    return true;
                }
            }
            if (next < 0) {
                return false;
            }
            i = next;
        }
    }

    /** Index of the next 00 00 01 at or after {@code from}, or -1. */
    static int findStartCode(byte[] d, int from) {
        for (int i = from; i + 2 < d.length; i++) {
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) {
                return i;
            }
        }
        return -1;
    }

    /**
     * One SPS NAL unit (header byte and escaped payload, no start code). Returns null when the
     * SPS cannot be parsed safely, the same array when nothing changes, or a new NAL.
     */
    public static SpsPatch rewriteSps(byte[] nal) {
        if (nal == null || nal.length < 4 || (nal[0] & 0x1f) != NAL_SPS) {
            return null;
        }
        try {
            return rewrite(nal);
        } catch (RuntimeException e) {
            return null; // malformed or unexpected syntax: leave the stream as it is
        }
    }

    private static final int[] HIGH_PROFILES = {100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135};

    /** Positions and values found while reading an SPS; package-private for the tests. */
    static final class Parsed {
        byte[] rbsp;
        int numRefFrames;
        int vuiFlagPos;
        boolean hasVui;
        int restrictionPos = -1;
        boolean hasRestriction;
        int mvOverBoundaries = 1;
        long maxBytesPerPicDenom = 2;
        long maxBitsPerMbDenom = 1;
        long log2MvH = 16;
        long log2MvV = 16;
        long reorder;
        long maxDec;
    }

    static Parsed parse(byte[] nal) {
        Parsed p = new Parsed();
        p.rbsp = unescape(nal, 1, nal.length);
        BitReader r = new BitReader(p.rbsp);
        int profile = r.u(8);
        r.u(8); // constraint flags and reserved bits
        r.u(8); // level_idc
        r.ue(); // seq_parameter_set_id
        if (isHighProfile(profile)) {
            int chroma = (int) r.ue();
            if (chroma == 3) {
                r.u(1); // separate_colour_plane_flag
            }
            r.ue(); // bit_depth_luma_minus8
            r.ue(); // bit_depth_chroma_minus8
            r.u(1); // qpprime_y_zero_transform_bypass_flag
            if (r.flag()) { // seq_scaling_matrix_present_flag
                int lists = chroma != 3 ? 8 : 12;
                for (int i = 0; i < lists; i++) {
                    if (r.flag()) {
                        skipScalingList(r, i < 6 ? 16 : 64);
                    }
                }
            }
        }
        r.ue(); // log2_max_frame_num_minus4
        long pocType = r.ue();
        if (pocType == 0) {
            r.ue(); // log2_max_pic_order_cnt_lsb_minus4
        } else if (pocType == 1) {
            r.u(1); // delta_pic_order_always_zero_flag
            r.se(); // offset_for_non_ref_pic
            r.se(); // offset_for_top_to_bottom_field
            long cycle = r.ue();
            if (cycle > 255) {
                throw new IllegalStateException("num_ref_frames_in_pic_order_cnt_cycle");
            }
            for (int i = 0; i < cycle; i++) {
                r.se();
            }
        } else if (pocType != 2) {
            throw new IllegalStateException("pic_order_cnt_type");
        }
        long refs = r.ue(); // max_num_ref_frames
        if (refs > 16) {
            throw new IllegalStateException("max_num_ref_frames");
        }
        p.numRefFrames = (int) refs;
        r.u(1); // gaps_in_frame_num_value_allowed_flag
        r.ue(); // pic_width_in_mbs_minus1
        r.ue(); // pic_height_in_map_units_minus1
        if (!r.flag()) { // frame_mbs_only_flag
            r.u(1); // mb_adaptive_frame_field_flag
        }
        r.u(1); // direct_8x8_inference_flag
        if (r.flag()) { // frame_cropping_flag
            r.ue();
            r.ue();
            r.ue();
            r.ue();
        }

        p.vuiFlagPos = r.position();
        p.hasVui = r.flag();
        if (p.hasVui) {
            if (r.flag()) { // aspect_ratio_info_present_flag
                if (r.u(8) == 255) { // Extended_SAR
                    r.u(16);
                    r.u(16);
                }
            }
            if (r.flag()) { // overscan_info_present_flag
                r.u(1);
            }
            if (r.flag()) { // video_signal_type_present_flag
                r.u(3);
                r.u(1);
                if (r.flag()) { // colour_description_present_flag
                    r.u(8);
                    r.u(8);
                    r.u(8);
                }
            }
            if (r.flag()) { // chroma_loc_info_present_flag
                r.ue();
                r.ue();
            }
            if (r.flag()) { // timing_info_present_flag
                r.bits(32);
                r.bits(32);
                r.u(1);
            }
            boolean nalHrd = r.flag();
            if (nalHrd) {
                skipHrd(r);
            }
            boolean vclHrd = r.flag();
            if (vclHrd) {
                skipHrd(r);
            }
            if (nalHrd || vclHrd) {
                r.u(1); // low_delay_hrd_flag
            }
            r.u(1); // pic_struct_present_flag
            p.restrictionPos = r.position();
            p.hasRestriction = r.flag();
            if (p.hasRestriction) {
                p.mvOverBoundaries = r.u(1);
                p.maxBytesPerPicDenom = r.ue();
                p.maxBitsPerMbDenom = r.ue();
                p.log2MvH = r.ue();
                p.log2MvV = r.ue();
                p.reorder = r.ue();
                p.maxDec = r.ue();
            }
        }
        // What follows must be rbsp_trailing_bits; anything else means we misread the syntax.
        if (r.u(1) != 1) {
            throw new IllegalStateException("rbsp_stop_one_bit");
        }
        while (r.remaining() > 0) {
            if (r.u(1) != 0) {
                throw new IllegalStateException("rbsp_alignment_zero_bit");
            }
        }
        return p;
    }

    private static SpsPatch rewrite(byte[] nal) {
        Parsed p = parse(nal);
        int refs = p.numRefFrames;
        long newReorder = p.hasRestriction ? p.reorder : 0;
        long newMaxDec;
        if (p.hasRestriction && p.reorder > 0) {
            newMaxDec = p.maxDec; // real reordering declared by the encoder: keep its buffer size
        } else {
            newMaxDec = Math.max(1, refs);
        }
        if (p.hasRestriction && p.maxDec == newMaxDec) {
            return new SpsPatch(nal, false, false, refs, (int) newReorder, (int) newMaxDec); // already fine
        }

        BitWriter w = new BitWriter(p.rbsp.length + 8);
        w.copy(p.rbsp, 0, p.vuiFlagPos);
        w.u(1, 1); // vui_parameters_present_flag
        if (p.hasVui) {
            w.copy(p.rbsp, p.vuiFlagPos + 1, p.restrictionPos);
        } else {
            // aspect ratio, overscan, video signal, chroma loc, timing, NAL HRD, VCL HRD, pic struct
            w.u(8, 0);
        }
        w.u(1, 1); // bitstream_restriction_flag
        w.u(1, p.mvOverBoundaries);
        w.ue(p.maxBytesPerPicDenom);
        w.ue(p.maxBitsPerMbDenom);
        w.ue(p.log2MvH);
        w.ue(p.log2MvV);
        w.ue(newReorder);
        w.ue(newMaxDec);
        w.trailingBits();
        return new SpsPatch(withHeader(nal[0], w.toByteArray()), !p.hasVui, !p.hasRestriction, refs,
                (int) newReorder, (int) newMaxDec);
    }

    /** NAL header byte plus the escaped RBSP. */
    static byte[] withHeader(byte header, byte[] rbsp) {
        byte[] escaped = escape(rbsp);
        byte[] out = new byte[1 + escaped.length];
        out[0] = header;
        System.arraycopy(escaped, 0, out, 1, escaped.length);
        return out;
    }

    private static boolean isHighProfile(int profile) {
        for (int p : HIGH_PROFILES) {
            if (p == profile) {
                return true;
            }
        }
        return false;
    }

    private static void skipScalingList(BitReader r, int size) {
        int last = 8;
        int next = 8;
        for (int j = 0; j < size; j++) {
            if (next != 0) {
                long delta = r.se();
                next = (int) ((last + delta + 256) % 256);
                if (next < 0) {
                    next += 256;
                }
            }
            last = next == 0 ? last : next;
        }
    }

    private static void skipHrd(BitReader r) {
        long count = r.ue() + 1; // cpb_cnt_minus1 + 1
        if (count > 32) {
            throw new IllegalStateException("cpb_cnt_minus1");
        }
        r.u(4); // bit_rate_scale
        r.u(4); // cpb_size_scale
        for (int i = 0; i < count; i++) {
            r.ue(); // bit_rate_value_minus1
            r.ue(); // cpb_size_value_minus1
            r.u(1); // cbr_flag
        }
        r.u(5); // initial_cpb_removal_delay_length_minus1
        r.u(5); // cpb_removal_delay_length_minus1
        r.u(5); // dpb_output_delay_length_minus1
        r.u(5); // time_offset_length
    }

    /** Removes emulation prevention bytes (00 00 03 -> 00 00). */
    static byte[] unescape(byte[] d, int from, int to) {
        byte[] out = new byte[to - from];
        int n = 0;
        int zeros = 0;
        for (int i = from; i < to; i++) {
            int b = d[i] & 0xff;
            if (zeros >= 2 && b == 3) {
                zeros = 0;
                continue;
            }
            out[n++] = (byte) b;
            zeros = b == 0 ? zeros + 1 : 0;
        }
        byte[] r = new byte[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    /** Adds emulation prevention bytes so no start code can appear inside the NAL unit. */
    static byte[] escape(byte[] rbsp) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(rbsp.length + 8);
        int zeros = 0;
        for (byte value : rbsp) {
            int b = value & 0xff;
            if (zeros >= 2 && b <= 3) {
                out.write(3);
                zeros = 0;
            }
            out.write(b);
            zeros = b == 0 ? zeros + 1 : 0;
        }
        return out.toByteArray();
    }

    /** MSB-first bit reader over an RBSP. */
    static final class BitReader {
        private final byte[] data;
        private int pos;

        BitReader(byte[] data) {
            this.data = data;
        }

        int position() {
            return pos;
        }

        int remaining() {
            return data.length * 8 - pos;
        }

        int u(int n) {
            return (int) bits(n);
        }

        long bits(int n) {
            if (n < 0 || n > 32 || n > remaining()) {
                throw new IllegalStateException("fin del SPS");
            }
            long v = 0;
            for (int i = 0; i < n; i++) {
                int bit = (data[pos >> 3] >> (7 - (pos & 7))) & 1;
                v = (v << 1) | bit;
                pos++;
            }
            return v;
        }

        boolean flag() {
            return u(1) == 1;
        }

        long ue() {
            int zeros = 0;
            while (u(1) == 0) {
                zeros++;
                if (zeros > 31) {
                    throw new IllegalStateException("Exp-Golomb");
                }
            }
            return ((1L << zeros) - 1) + bits(zeros);
        }

        long se() {
            long k = ue();
            return (k & 1) == 1 ? (k + 1) / 2 : -(k / 2);
        }
    }

    /** MSB-first bit writer. */
    static final class BitWriter {
        private final ByteArrayOutputStream out;
        private int current;
        private int count;

        BitWriter(int capacity) {
            out = new ByteArrayOutputStream(capacity);
        }

        void u(int n, long value) {
            for (int i = n - 1; i >= 0; i--) {
                current = (current << 1) | (int) ((value >>> i) & 1);
                count++;
                if (count == 8) {
                    out.write(current);
                    current = 0;
                    count = 0;
                }
            }
        }

        void ue(long value) {
            long x = value + 1;
            int length = 64 - Long.numberOfLeadingZeros(x);
            u(length - 1, 0);
            u(length, x);
        }

        void se(long value) {
            ue(value <= 0 ? -2 * value : 2 * value - 1);
        }

        /** Copies bits [from, to) of {@code src} as they are. */
        void copy(byte[] src, int from, int to) {
            for (int p = from; p < to; p++) {
                u(1, (src[p >> 3] >> (7 - (p & 7))) & 1);
            }
        }

        void trailingBits() {
            u(1, 1);
            while (count != 0) {
                u(1, 0);
            }
        }

        byte[] toByteArray() {
            if (count != 0) {
                throw new IllegalStateException("bits sin alinear");
            }
            return out.toByteArray();
        }
    }
}

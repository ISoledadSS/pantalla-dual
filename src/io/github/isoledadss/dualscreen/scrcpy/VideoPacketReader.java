// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.scrcpy;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Parses the scrcpy 5.x video socket after its headers: a sequence of 12-byte headers,
 * either session metadata (bit 63 set: flags, width, height) or a packet header
 * (pts and flags as 8 bytes, then the size) followed by the encoded data.
 */
public final class VideoPacketReader {

    /** "h264" as a big-endian int, as sent in the stream header. */
    public static final int CODEC_H264 = 0x68323634;

    private static final long FLAG_CONFIG = 1L << 62;
    private static final long FLAG_KEY_FRAME = 1L << 61;
    private static final long PTS_MASK = FLAG_KEY_FRAME - 1;
    private static final int MAX_PACKET = 16 * 1024 * 1024;

    public static final class Packet {
        public static final int SESSION = 0;
        public static final int CONFIG = 1;
        public static final int FRAME = 2;

        public int type;
        public int width;
        public int height;
        public long ptsUs;
        public boolean keyFrame;
        public byte[] data;
    }

    private final DataInputStream in;

    public VideoPacketReader(InputStream stream) {
        this.in = new DataInputStream(stream);
    }

    public Packet next() throws IOException {
        long first = in.readLong();
        int second = in.readInt();
        Packet p = new Packet();
        if (first < 0) {
            // Session metadata: [flags:int with bit 31 set][width:int][height:int]
            p.type = Packet.SESSION;
            p.width = (int) first;
            p.height = second;
            if (p.width <= 0 || p.height <= 0 || p.width > 8192 || p.height > 8192) {
                throw new IOException("Tamaño de video inválido: " + p.width + "x" + p.height);
            }
            return p;
        }
        if (second < 0 || second > MAX_PACKET) {
            throw new IOException("Paquete de video inválido (" + second + " bytes)");
        }
        p.data = new byte[second];
        in.readFully(p.data);
        if ((first & FLAG_CONFIG) != 0) {
            p.type = Packet.CONFIG;
        } else {
            p.type = Packet.FRAME;
            p.keyFrame = (first & FLAG_KEY_FRAME) != 0;
            p.ptsUs = first & PTS_MASK;
        }
        return p;
    }
}

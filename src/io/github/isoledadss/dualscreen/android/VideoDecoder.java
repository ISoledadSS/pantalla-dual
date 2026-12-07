// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.android;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Process;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Locale;

import io.github.isoledadss.dualscreen.scrcpy.VideoPacketReader;
import io.github.isoledadss.dualscreen.video.H264;
import io.github.isoledadss.dualscreen.video.VideoStats;

/**
 * Feeds the H.264 stream into a hardware decoder that renders straight to a Surface.
 * The decoder is (re)created on every config packet; without a surface, frames are dropped
 * until the caller provides one and asks the server for a new key frame.
 *
 * Latency: the SPS is rewritten to declare that frames never need reordering (see H264), and
 * the decoder is configured with Android's low-latency key plus the vendor keys that Qualcomm,
 * Exynos, Kirin, Amlogic and MediaTek decoders understand (names taken from what Moonlight uses
 * in production). Options go from most to least risky; the first format that configures wins.
 * Only the newest decoded frame is shown, stamped with the current time so the display can
 * still drop it for a newer one: frames never wait in line to be shown one per refresh.
 */
public final class VideoDecoder {

    public interface Listener {
        void onVideoSize(int width, int height);

        void onFrameRendered();

        void onStreamEnded(Exception error);
    }

    private static final String MIME = "video/avc";

    private final VideoPacketReader reader;
    private final Listener listener;
    private final Object lock = new Object();
    private final VideoStats stats = new VideoStats();
    private boolean patchSps;

    private Surface surface;
    private MediaCodec codec;
    private int width;
    private int height;
    private volatile boolean running;
    private volatile boolean outputRunning;
    private Thread outputThread;

    public VideoDecoder(VideoPacketReader reader, Listener listener) {
        this.reader = reader;
        this.listener = listener;
    }

    public VideoStats getStats() {
        return stats;
    }

    public void start() {
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                raisePriority();
                inputLoop();
            }
        }, "video-input");
        t.setDaemon(true);
        t.start();
    }

    /** Must be called from surfaceCreated / surfaceDestroyed. Releases the current decoder. */
    public void setSurface(Surface s) {
        synchronized (lock) {
            surface = s;
            releaseCodecLocked();
        }
    }

    public void stop() {
        running = false;
        synchronized (lock) {
            releaseCodecLocked();
        }
    }

    private void inputLoop() {
        Exception error = null;
        try {
            while (running) {
                VideoPacketReader.Packet p = reader.next();
                synchronized (lock) {
                    switch (p.type) {
                        case VideoPacketReader.Packet.SESSION:
                            width = p.width;
                            height = p.height;
                            listener.onVideoSize(width, height);
                            break;
                        case VideoPacketReader.Packet.CONFIG:
                            createCodecLocked();
                            if (codec != null) {
                                byte[] config = p.data;
                                if (patchSps) {
                                    config = patch(config);
                                    stats.setSpsState(config != p.data ? "SPS corregido"
                                            : H264.hasUnreadableSps(p.data) ? "SPS no reconocido"
                                            : "SPS ya era de baja latencia");
                                } else {
                                    stats.setSpsState("SPS original");
                                }
                                queueLocked(config, 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
                            }
                            break;
                        default:
                            if (codec != null) {
                                // Some encoders repeat the SPS before key frames: keep it identical.
                                byte[] data = patchSps && p.keyFrame ? patch(p.data) : p.data;
                                stats.queued(p.ptsUs, data.length);
                                queueLocked(data, p.ptsUs, p.keyFrame ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                            }
                            break;
                    }
                }
            }
        } catch (IOException e) {
            error = e;
        } catch (RuntimeException e) {
            error = e;
        } finally {
            running = false;
            synchronized (lock) {
                releaseCodecLocked();
            }
            listener.onStreamEnded(error);
        }
    }

    private static byte[] patch(byte[] data) {
        try {
            return H264.patchAnnexB(data);
        } catch (RuntimeException e) {
            return data; // never lose video because of the rewrite
        }
    }

    private void createCodecLocked() {
        releaseCodecLocked();
        Surface s = surface;
        if (s == null || !s.isValid() || width <= 0 || height <= 0) {
            return;
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            MediaCodec c = null;
            try {
                c = MediaCodec.createDecoderByType(MIME);
                String name = c.getName();
                String[] label = new String[1];
                c.configure(format(name, c.getCodecInfo(), attempt, label), s, null, 0);
                c.start();
                codec = c;
                patchSps = shouldPatchSps(name);
                stats.setDecoder(name, label[0]);
                startOutputThread(c);
                return;
            } catch (IOException e) {
                releaseQuietly(c);
            } catch (RuntimeException e) {
                releaseQuietly(c); // this decoder dislikes some option: try a plainer format
            }
        }
    }

    /**
     * Older decoders could choke on bitstream restrictions; Moonlight only adds them from
     * Android 8.0 on, or for decoders known to need them. Same rule here.
     */
    static boolean shouldPatchSps(String decoder) {
        if (Build.VERSION.SDK_INT >= 26) {
            return true;
        }
        String n = decoder.toLowerCase(Locale.ROOT);
        return n.startsWith("omx.qcom") || n.startsWith("c2.qti") || n.startsWith("omx.nvidia")
                || n.startsWith("omx.brcm");
    }

    private MediaFormat format(String decoder, MediaCodecInfo info, int attempt, String[] label) {
        MediaFormat f = MediaFormat.createVideoFormat(MIME, width, height);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(width * height, 1024 * 1024));
        if (attempt >= 2) {
            label[0] = "formato simple";
            return f;
        }
        f.setInteger("low-latency", 1); // KEY_LOW_LATENCY (Android 11); ignored before
        String speed;
        if (wantsMaxOperatingRate(decoder)) {
            // KEY_OPERATING_RATE: the decoder at its top clock instead of "real-time priority".
            // Moonlight does this on Qualcomm; both keys together crashed some of those decoders.
            f.setInteger("operating-rate", Short.MAX_VALUE);
            speed = "reloj al máximo";
        } else {
            f.setInteger("priority", 0); // KEY_PRIORITY: real time
            speed = "prioridad tiempo real";
        }
        if (supportsOfficialLowLatency(info)) {
            label[0] = "baja latencia de Android, " + speed;
            return f;
        }
        label[0] = speed;
        if (attempt > 0 || Build.VERSION.SDK_INT < 26) {
            return f; // vendor extensions exist since Android 8.0
        }
        String n = decoder.toLowerCase(Locale.ROOT);
        if (isQualcomm(n)) {
            f.setInteger("vendor.qti-ext-dec-picture-order.enable", 1); // older Snapdragon (626...)
            f.setInteger("vendor.qti-ext-dec-low-latency.enable", 1);   // newer Snapdragon
            label[0] = "baja latencia Qualcomm, " + speed;
        } else if (n.startsWith("omx.exynos") || n.startsWith("c2.exynos")) {
            f.setInteger("vendor.rtc-ext-dec-low-latency.enable", 1);
            label[0] = "baja latencia Exynos, " + speed;
        } else if (n.startsWith("omx.hisi") || n.startsWith("c2.hisi")) {
            f.setInteger("vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-req", 1);
            f.setInteger("vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-rdy", -1);
            label[0] = "baja latencia Kirin, " + speed;
        } else if (n.startsWith("omx.amlogic") || n.startsWith("c2.amlogic")) {
            f.setInteger("vendor.low-latency.enable", 1);
            label[0] = "baja latencia Amlogic, " + speed;
        } else if (n.startsWith("omx.mtk") || n.startsWith("c2.mtk")) {
            f.setInteger("vdec-lowlatency", 1); // MediaTek's ACodec option, not a vendor.* key
            label[0] = "baja latencia MediaTek, " + speed;
        }
        return f;
    }

    private static boolean isQualcomm(String lowerCaseName) {
        return lowerCaseName.startsWith("omx.qcom") || lowerCaseName.startsWith("c2.qti");
    }

    /**
     * Moonlight's rule: Qualcomm decoders from Android 6.0 on, except the Snapdragon 765/750
     * family (Adreno 620, board "lito"), where it crashed even alone.
     */
    static boolean wantsMaxOperatingRate(String decoder) {
        if (Build.VERSION.SDK_INT < 23 || !isQualcomm(decoder.toLowerCase(Locale.ROOT))) {
            return false;
        }
        String board = (Build.BOARD + " " + Build.HARDWARE).toLowerCase(Locale.ROOT);
        return !board.contains("lito");
    }

    private static boolean supportsOfficialLowLatency(MediaCodecInfo info) {
        try {
            return info.getCapabilitiesForType(MIME).isFeatureSupported("low-latency");
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void queueLocked(byte[] data, long ptsUs, int flags) {
        MediaCodec c = codec;
        try {
            int index = c.dequeueInputBuffer(250000);
            if (index < 0) {
                return; // decoder busy: drop this packet
            }
            ByteBuffer buffer = c.getInputBuffer(index);
            if (buffer == null || buffer.capacity() < data.length) {
                c.queueInputBuffer(index, 0, 0, ptsUs, 0);
                return;
            }
            buffer.clear();
            buffer.put(data);
            c.queueInputBuffer(index, 0, data.length, ptsUs, flags);
        } catch (RuntimeException e) {
            releaseCodecLocked();
        }
    }

    private void startOutputThread(final MediaCodec c) {
        outputRunning = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                raisePriority();
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                while (outputRunning) {
                    try {
                        int index = c.dequeueOutputBuffer(info, 10000);
                        if (index < 0) {
                            continue;
                        }
                        // Frames that arrive together (after a hiccup in the wifi, say): only the
                        // newest goes on screen, the rest are decoded and left out.
                        long pts = info.presentationTimeUs;
                        int newer;
                        while ((newer = c.dequeueOutputBuffer(info, 0)) >= 0) {
                            c.releaseOutputBuffer(index, false);
                            stats.skipped(pts);
                            index = newer;
                            pts = info.presentationTimeUs;
                        }
                        // Stamped with the current time, in the display's clock: if another frame
                        // comes before the next refresh, the display shows that one and drops this
                        // one. With the stream's own timestamps (counted from 0) the display takes
                        // them as "no time" and shows every queued frame in turn, one per refresh,
                        // so a backlog never clears. Moonlight renders the same way.
                        c.releaseOutputBuffer(index, System.nanoTime());
                        stats.rendered(pts);
                        listener.onFrameRendered();
                    } catch (RuntimeException e) {
                        return;
                    }
                }
            }
        }, "video-output");
        t.setDaemon(true);
        outputThread = t;
        t.start();
    }

    private void releaseCodecLocked() {
        outputRunning = false;
        Thread t = outputThread;
        outputThread = null;
        if (t != null) {
            try {
                t.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        MediaCodec c = codec;
        codec = null;
        if (c != null) {
            try {
                c.stop();
            } catch (RuntimeException ignored) {
                // already stopped or in error state
            }
            releaseQuietly(c);
        }
    }

    /** The display's own priority, so other work on the phone does not delay a frame. */
    private static void raisePriority() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
        } catch (RuntimeException ignored) {
            // the default priority works too
        }
    }

    private static void releaseQuietly(MediaCodec c) {
        if (c != null) {
            try {
                c.release();
            } catch (RuntimeException ignored) {
                // nothing else to do
            }
        }
    }
}

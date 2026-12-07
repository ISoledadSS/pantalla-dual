// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.video;

import java.util.Locale;

/**
 * Numbers for the statistics overlay: frames shown per second, how long each frame spends
 * inside the decoder (from queueInputBuffer to the decoded picture being ready), the bitrate
 * and the decoded frames that were skipped because a newer one was already waiting. The
 * decoder time is the part this app can change; it is also where hidden frame reordering
 * shows up, as a constant delay of whole frames.
 */
public class VideoStats {

    private static final int RING = 128;

    private final long[] pts = new long[RING];
    private final long[] queuedAt = new long[RING];
    private int head;

    /** Starts with the first frame (no clock calls in the constructor: tests replace now()). */
    private long windowStart = Long.MIN_VALUE;
    private int frames;
    private int skipped;
    private long bytes;
    private long latencySumNs;
    private long latencyMaxNs;
    private int latencyCount;

    private volatile String decoderName = "";
    private volatile String lowLatencyMode = "";
    private volatile String spsState = "";

    public void setDecoder(String name, String mode) {
        decoderName = name;
        lowLatencyMode = mode;
    }

    public void setSpsState(String state) {
        spsState = state;
    }

    public synchronized void queued(long ptsUs, int size) {
        long t = now();
        startWindow(t);
        pts[head] = ptsUs;
        queuedAt[head] = t;
        head = (head + 1) % RING;
        bytes += size;
    }

    /** A decoded frame that goes on screen. */
    public synchronized void rendered(long ptsUs) {
        decoded(ptsUs);
        frames++;
    }

    /** A decoded frame left out because a newer one was ready at the same time. */
    public synchronized void skipped(long ptsUs) {
        decoded(ptsUs);
        skipped++;
    }

    private void decoded(long ptsUs) {
        long t = now();
        startWindow(t);
        for (int i = 1; i <= RING; i++) {
            int k = (head - i + RING) % RING;
            if (queuedAt[k] != 0 && pts[k] == ptsUs) {
                long d = t - queuedAt[k];
                queuedAt[k] = 0;
                latencySumNs += d;
                latencyMaxNs = Math.max(latencyMaxNs, d);
                latencyCount++;
                break;
            }
        }
    }

    /** Text for the overlay; starts a new measuring window. */
    public synchronized String snapshot() {
        long t = now();
        startWindow(t);
        double seconds = Math.max(0.001, (t - windowStart) / 1e9);
        String line1 = String.format(Locale.ROOT, "%.0f fps · decodificar %s · %.1f Mbit/s",
                frames / seconds,
                latencyCount == 0 ? "-" : String.format(Locale.ROOT, "%.0f ms (máx %.0f)",
                        latencySumNs / 1e6 / latencyCount, latencyMaxNs / 1e6),
                bytes * 8 / seconds / 1e6);
        if (skipped > 0) {
            line1 += " · " + skipped + (skipped == 1 ? " cuadro saltado" : " cuadros saltados");
        }
        windowStart = t;
        frames = 0;
        skipped = 0;
        bytes = 0;
        latencySumNs = 0;
        latencyMaxNs = 0;
        latencyCount = 0;
        StringBuilder line2 = new StringBuilder(decoderName);
        if (!lowLatencyMode.isEmpty()) {
            line2.append(" · ").append(lowLatencyMode);
        }
        if (!spsState.isEmpty()) {
            line2.append(" · ").append(spsState);
        }
        return line2.length() == 0 ? line1 : line1 + "\n" + line2;
    }

    private void startWindow(long t) {
        if (windowStart == Long.MIN_VALUE) {
            windowStart = t;
        }
    }

    long now() {
        return System.nanoTime();
    }
}

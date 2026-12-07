// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.util.Locale;

/**
 * Time from a WRTE to the device's OKAY on one stream: the network's round trip plus adbd
 * handing the bytes to the socket. For a control stream that is roughly twice the delay of a
 * button press, and its maximum shows the wifi's hiccups.
 */
public final class RoundTripMeter {

    private long sumNs;
    private long maxNs;
    private int count;

    synchronized void add(long ns) {
        if (ns < 0) {
            return;
        }
        sumNs += ns;
        maxNs = Math.max(maxNs, ns);
        count++;
    }

    /** "6 ms (máx 21)" for the samples since the last call, or null if there were none. */
    public synchronized String takeSummary() {
        if (count == 0) {
            return null;
        }
        String s = String.format(Locale.ROOT, "%.0f ms (máx %.0f)", sumNs / 1e6 / count, maxNs / 1e6);
        sumNs = 0;
        maxNs = 0;
        count = 0;
        return s;
    }
}

// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
//
// Replaces org.conscrypt.metrics.StatsLogImpl of Conscrypt (Apache 2.0, The Android Open Source
// Project). The original sends TLS statistics to statsd, only on Android 11 and later, and uses
// a lambda that dx cannot convert for minSdk 24. This one keeps the same entry point and logs
// nothing: Platform.getStatsLog() is the only caller.

package org.conscrypt.metrics;

/** No metrics: always the no-op logger. */
public final class StatsLogImpl {

    private StatsLogImpl() {
    }

    public static StatsLog getInstance() {
        return NoopStatsLog.getInstance();
    }
}

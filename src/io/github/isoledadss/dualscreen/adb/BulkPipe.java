// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.IOException;

/** A pair of USB bulk endpoints, one transfer at a time. */
public interface BulkPipe {

    /**
     * One IN transfer of at most {@code length} bytes. USB completes it when the buffer is full
     * or when the device ends its transfer with a short or zero-length packet, so it may return
     * fewer bytes than asked, or 0 for a zero-length packet.
     */
    int readTransfer(byte[] buffer, int offset, int length) throws IOException;

    /** One OUT transfer; {@code length} 0 sends a zero-length packet. */
    void writeTransfer(byte[] buffer, int offset, int length) throws IOException;

    int maxPacketSize();

    void close();
}

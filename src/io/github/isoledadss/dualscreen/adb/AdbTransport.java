// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.Closeable;
import java.io.IOException;

/** Byte-level link to adbd: USB bulk endpoints on Android, a socket in the tests. */
public interface AdbTransport extends Closeable {

    /** Blocks until exactly {@code length} bytes have been read. */
    void readFully(byte[] buffer, int offset, int length) throws IOException;

    /** Writes one ADB message (header, then payload) atomically with respect to other writers. */
    void write(byte[] header, byte[] payload, int offset, int length) throws IOException;
}

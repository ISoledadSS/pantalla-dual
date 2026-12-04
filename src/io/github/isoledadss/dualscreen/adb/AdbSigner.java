// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.security.GeneralSecurityException;

/** RSA identity of this phone, as adbd on the main phone sees it. */
public interface AdbSigner {

    /**
     * PKCS#1 v1.5 signature of the 20-byte AUTH token, treating the token as a SHA-1 digest
     * (adbd verifies it with RSA_verify(NID_sha1, token, ...)).
     */
    byte[] signToken(byte[] token) throws GeneralSecurityException;

    /** Payload for AUTH(RSAPUBLICKEY): base64 of the mincrypt key, a space, a name and a NUL. */
    byte[] publicKeyPayload() throws GeneralSecurityException;
}

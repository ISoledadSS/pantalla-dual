// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.security.PrivateKey;
import java.security.cert.X509Certificate;

/**
 * The identity this phone shows in wireless debugging: an RSA key, the certificate that carries
 * it in TLS and the same key written the way adbd stores it. adbd only compares public keys, so
 * the certificate can be self-signed.
 */
public interface AdbTlsIdentity {

    PrivateKey privateKey();

    X509Certificate certificate();

    /** "BASE64 name", as in adb_keys: what pairing sends so that adbd remembers us. */
    String publicKeyString();
}

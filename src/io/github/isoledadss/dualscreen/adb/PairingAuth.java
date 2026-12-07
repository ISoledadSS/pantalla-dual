// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The key agreement of wireless debugging pairing, as AOSP's pairing_auth: SPAKE2 with the names
 * "adb pair client" and "adb pair server" (with their NUL), then AES-128-GCM keyed by
 * HKDF-SHA256 of the SPAKE2 key, with a 64-bit counter per direction as the nonce.
 */
public final class PairingAuth {

    static final byte[] CLIENT_NAME = "adb pair client\0".getBytes(StandardCharsets.US_ASCII);
    static final byte[] SERVER_NAME = "adb pair server\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HKDF_INFO = "adb pairing_auth aes-128-gcm key".getBytes(StandardCharsets.US_ASCII);
    private static final int GCM_TAG_BITS = 128;

    private final Spake2 spake;
    private final byte[] message;
    private SecretKeySpec key;
    private long encryptSequence;
    private long decryptSequence;

    private PairingAuth(Spake2.Role role, byte[] password, byte[] random64) {
        boolean client = role == Spake2.Role.ALICE;
        spake = new Spake2(role, client ? CLIENT_NAME : SERVER_NAME, client ? SERVER_NAME : CLIENT_NAME);
        message = random64 == null ? spake.generateMessage(password) : spake.generateMessage(password, random64);
    }

    /** The side of this phone ("adb pair"). {@code password}: the code, then the TLS exporter bytes. */
    public static PairingAuth client(byte[] password) {
        return new PairingAuth(Spake2.Role.ALICE, password, null);
    }

    /** adbd's side, for the tests. */
    public static PairingAuth server(byte[] password) {
        return new PairingAuth(Spake2.Role.BOB, password, null);
    }

    static PairingAuth withRandom(Spake2.Role role, byte[] password, byte[] random64) {
        return new PairingAuth(role, password, random64);
    }

    /** Our SPAKE2 message (32 bytes). */
    public byte[] message() {
        return message.clone();
    }

    /** Fails if the peer's message is malformed; a wrong code only shows up when decrypting. */
    public void initCipher(byte[] theirMessage) throws GeneralSecurityException {
        if (key != null) {
            throw new IllegalStateException("cipher already initialized");
        }
        byte[] material = spake.processMessage(theirMessage);
        byte[] k = hkdfSha256(material, HKDF_INFO, 16);
        Arrays.fill(material, (byte) 0);
        key = new SecretKeySpec(k, "AES");
        Arrays.fill(k, (byte) 0);
    }

    public byte[] encrypt(byte[] plain) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, requireKey(), new GCMParameterSpec(GCM_TAG_BITS, nonce(encryptSequence)));
        byte[] out = c.doFinal(plain);
        encryptSequence++;
        return out;
    }

    /** Throws (AEADBadTagException) if the peer used another code. */
    public byte[] decrypt(byte[] sealed) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, requireKey(), new GCMParameterSpec(GCM_TAG_BITS, nonce(decryptSequence)));
        byte[] out = c.doFinal(sealed);
        decryptSequence++;
        return out;
    }

    private SecretKeySpec requireKey() {
        if (key == null) {
            throw new IllegalStateException("cipher not initialized");
        }
        return key;
    }

    /** 12 bytes: the counter in little-endian (a memcpy of a uint64 in AOSP), then zeros. */
    static byte[] nonce(long sequence) {
        byte[] n = new byte[12];
        for (int i = 0; i < 8; i++) {
            n[i] = (byte) (sequence >>> (8 * i));
        }
        return n;
    }

    /** RFC 5869 with an empty salt (HMAC treats it as HashLen zeros). */
    static byte[] hkdfSha256(byte[] ikm, byte[] info, int length) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] out = new byte[length];
        byte[] t = new byte[0];
        int done = 0;
        for (int i = 1; done < length; i++) {
            mac.update(t);
            mac.update(info);
            mac.update((byte) i);
            t = mac.doFinal();
            int n = Math.min(t.length, length - done);
            System.arraycopy(t, 0, out, done, n);
            done += n;
        }
        Arrays.fill(prk, (byte) 0);
        return out;
    }
}

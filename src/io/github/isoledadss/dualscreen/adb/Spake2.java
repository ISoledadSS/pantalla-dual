// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
//
// The protocol follows BoringSSL's crypto/curve25519/spake25519.cc (Apache 2.0, The BoringSSL
// Authors), which is what adbd uses for wireless debugging pairing. The curve arithmetic is the
// textbook one from RFC 8032, section 5.1.

package io.github.isoledadss.dualscreen.adb;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * SPAKE2 over edwards25519, byte compatible with BoringSSL's SPAKE2_* functions: the same M and
 * N points, the same "password scalar" correction and the same transcript hash. It turns the
 * short pairing code into a 64-byte shared key without revealing the code to an eavesdropper.
 *
 * <p>This is not constant time (BigInteger). Pairing happens once, on the local network, with a
 * code that dies with the dialog that shows it; the private scalar is fresh for every attempt.
 */
public final class Spake2 {

    public enum Role {
        /** The side that sends first: the adb client ("adb pair"). */
        ALICE,
        /** The side that answers: adbd's pairing server. */
        BOB
    }

    public static final int MESSAGE_SIZE = 32;
    public static final int KEY_SIZE = 64;

    static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    static final BigInteger L = BigInteger.ONE.shiftLeft(252)
            .add(new BigInteger("27742317777372353535851937790883648493"));
    private static final BigInteger D = BigInteger.valueOf(-121665)
            .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger TWO_D = D.shiftLeft(1).mod(P);
    private static final BigInteger SQRT_M1 = BigInteger.valueOf(2)
            .modPow(P.subtract(BigInteger.ONE).shiftRight(2), P);
    private static final BigInteger TWO = BigInteger.valueOf(2);

    /** The standard base point (y = 4/5, x even). */
    static final Point B = Point.decode(hex("5866666666666666666666666666666666666666666666666666666666666666"));
    /** BoringSSL's M and N: hashes of "edwards25519 point generation seed (M)" and "(N)". */
    static final Point M = Point.decode(hex("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"));
    static final Point N = Point.decode(hex("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"));

    private final Role role;
    private final byte[] myName;
    private final byte[] theirName;
    private BigInteger privateScalar;
    private BigInteger passwordScalar;
    private byte[] passwordHash;
    private byte[] myMessage;
    private boolean done;

    public Spake2(Role role, byte[] myName, byte[] theirName) {
        this.role = role;
        this.myName = myName.clone();
        this.theirName = theirName.clone();
    }

    /** Our message for the peer, with a fresh random private scalar. */
    public byte[] generateMessage(byte[] password) {
        byte[] random = new byte[64];
        new SecureRandom().nextBytes(random);
        return generateMessage(password, random);
    }

    /** Same, with the 64 random bytes given (tests compare against BoringSSL with fixed ones). */
    byte[] generateMessage(byte[] password, byte[] random64) {
        if (myMessage != null) {
            throw new IllegalStateException("SPAKE2: message already generated");
        }
        // Reduce, then multiply by the cofactor so the peer's small-order component cancels out.
        privateScalar = littleEndian(random64).mod(L).shiftLeft(3);
        Point pub = B.multiply(privateScalar);

        passwordHash = sha512(password);
        // BoringSSL adds multiples of the order until the scalar is a multiple of 8: same point
        // modulo the prime-order subgroup, without leaking the low bits of the password hash.
        BigInteger s = littleEndian(passwordHash).mod(L);
        if (s.testBit(0)) {
            s = s.add(L);
        }
        if (s.testBit(1)) {
            s = s.add(L.shiftLeft(1));
        }
        if (s.testBit(2)) {
            s = s.add(L.shiftLeft(2));
        }
        passwordScalar = s;

        Point mask = (role == Role.ALICE ? M : N).multiply(passwordScalar);
        myMessage = pub.add(mask).encode();
        Arrays.fill(random64, (byte) 0);
        return myMessage.clone();
    }

    /** The 64-byte shared key, or an exception if the peer's message is not a curve point. */
    public byte[] processMessage(byte[] theirMessage) throws java.security.GeneralSecurityException {
        if (myMessage == null || done) {
            throw new IllegalStateException("SPAKE2: wrong state");
        }
        done = true;
        if (theirMessage.length != MESSAGE_SIZE) {
            throw new java.security.GeneralSecurityException("SPAKE2: mensaje de tamaño inválido");
        }
        Point qStar = Point.decode(theirMessage);
        if (qStar == null) {
            throw new java.security.GeneralSecurityException("SPAKE2: el otro mensaje no es un punto de la curva");
        }
        Point peersMask = (role == Role.ALICE ? N : M).multiply(passwordScalar);
        Point q = qStar.add(peersMask.negate());
        byte[] shared = q.multiply(privateScalar).encode();
        privateScalar = null;

        MessageDigest sha = sha512Digest();
        if (role == Role.ALICE) {
            withLength(sha, myName);
            withLength(sha, theirName);
            withLength(sha, myMessage);
            withLength(sha, theirMessage);
        } else {
            withLength(sha, theirName);
            withLength(sha, myName);
            withLength(sha, theirMessage);
            withLength(sha, myMessage);
        }
        withLength(sha, shared);
        withLength(sha, passwordHash);
        Arrays.fill(passwordHash, (byte) 0);
        return sha.digest();
    }

    private static void withLength(MessageDigest sha, byte[] data) {
        long n = data.length;
        byte[] le = new byte[8];
        for (int i = 0; i < 8; i++) {
            le[i] = (byte) (n >>> (8 * i));
        }
        sha.update(le);
        sha.update(data);
    }

    // ------------------------------------------------------------------ edwards25519

    /** A point in extended coordinates (X:Y:Z:T), x = X/Z, y = Y/Z, xy = T/Z. */
    static final class Point {
        static final Point ZERO = new Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO);

        final BigInteger x;
        final BigInteger y;
        final BigInteger z;
        final BigInteger t;

        Point(BigInteger x, BigInteger y, BigInteger z, BigInteger t) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.t = t;
        }

        Point add(Point q) {
            BigInteger a = y.subtract(x).multiply(q.y.subtract(q.x)).mod(P);
            BigInteger b = y.add(x).multiply(q.y.add(q.x)).mod(P);
            BigInteger c = t.multiply(TWO_D).multiply(q.t).mod(P);
            BigInteger d = z.multiply(TWO).multiply(q.z).mod(P);
            BigInteger e = b.subtract(a);
            BigInteger f = d.subtract(c);
            BigInteger g = d.add(c);
            BigInteger h = b.add(a);
            return new Point(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P),
                    e.multiply(h).mod(P));
        }

        Point negate() {
            return new Point(P.subtract(x).mod(P), y, z, P.subtract(t).mod(P));
        }

        /** Plain double-and-add over every bit of {@code k} (k may exceed the group order). */
        Point multiply(BigInteger k) {
            Point result = ZERO;
            Point addend = this;
            for (int i = 0; i < k.bitLength(); i++) {
                if (k.testBit(i)) {
                    result = result.add(addend);
                }
                addend = addend.add(addend);
            }
            return result;
        }

        byte[] encode() {
            BigInteger zInv = z.modInverse(P);
            BigInteger ax = x.multiply(zInv).mod(P);
            BigInteger ay = y.multiply(zInv).mod(P);
            byte[] out = toLittleEndian(ay, 32);
            if (ax.testBit(0)) {
                out[31] |= (byte) 0x80;
            }
            return out;
        }

        /** RFC 8032 decoding; null if the bytes are not a point. */
        static Point decode(byte[] s) {
            if (s.length != 32) {
                return null;
            }
            byte[] copy = s.clone();
            int sign = (copy[31] >> 7) & 1;
            copy[31] &= 0x7f;
            BigInteger py = littleEndian(copy);
            if (py.compareTo(P) >= 0) {
                return null;
            }
            BigInteger yy = py.multiply(py).mod(P);
            BigInteger x2 = yy.subtract(BigInteger.ONE).multiply(D.multiply(yy).add(BigInteger.ONE).modInverse(P)).mod(P);
            BigInteger px;
            if (x2.signum() == 0) {
                if (sign == 1) {
                    return null;
                }
                px = BigInteger.ZERO;
            } else {
                px = x2.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P);
                if (!px.multiply(px).subtract(x2).mod(P).equals(BigInteger.ZERO)) {
                    px = px.multiply(SQRT_M1).mod(P);
                }
                if (!px.multiply(px).subtract(x2).mod(P).equals(BigInteger.ZERO)) {
                    return null;
                }
                if ((px.testBit(0) ? 1 : 0) != sign) {
                    px = P.subtract(px);
                }
            }
            return new Point(px, py, BigInteger.ONE, px.multiply(py).mod(P));
        }
    }

    // ------------------------------------------------------------------ helpers

    static BigInteger littleEndian(byte[] le) {
        byte[] be = new byte[le.length + 1];
        for (int i = 0; i < le.length; i++) {
            be[be.length - 1 - i] = le[i];
        }
        return new BigInteger(be);
    }

    static byte[] toLittleEndian(BigInteger v, int size) {
        byte[] be = v.toByteArray();
        byte[] out = new byte[size];
        for (int i = 0; i < size && i < be.length; i++) {
            out[i] = be[be.length - 1 - i];
        }
        return out;
    }

    private static MessageDigest sha512Digest() {
        try {
            return MessageDigest.getInstance("SHA-512");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] sha512(byte[] data) {
        return sha512Digest().digest(data);
    }

    static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }
}

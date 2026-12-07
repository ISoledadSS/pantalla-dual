// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** ADB wire format: constants, message headers and the public key encoding adbd expects. */
public final class AdbProtocol {

    public static final int A_SYNC = 0x434e5953;
    public static final int A_CNXN = 0x4e584e43;
    public static final int A_OPEN = 0x4e45504f;
    public static final int A_OKAY = 0x59414b4f;
    public static final int A_CLSE = 0x45534c43;
    public static final int A_WRTE = 0x45545257;
    public static final int A_AUTH = 0x48545541;
    public static final int A_STLS = 0x534c5453;
    /** Version in STLS: the only one adbd knows. */
    public static final int A_STLS_VERSION = 0x01000000;

    /** Protocol version that lets both sides skip payload checksums. */
    public static final int A_VERSION = 0x01000001;

    /** Largest payload we accept from the device (announced in our CNXN). */
    public static final int MAX_PAYLOAD_IN = 256 * 1024;
    /** Largest payload we send; small enough for one bulk transfer on old Android versions. */
    public static final int MAX_PAYLOAD_OUT = 16 * 1024;
    /** Sanity limit when parsing headers. */
    public static final int MAX_ACCEPTED_PAYLOAD = 1024 * 1024;

    public static final int AUTH_TOKEN = 1;
    public static final int AUTH_SIGNATURE = 2;
    public static final int AUTH_RSAPUBLICKEY = 3;

    public static final int HEADER_SIZE = 24;

    /** DER prefix of a SHA-1 DigestInfo: adbd treats the AUTH token as a SHA-1 digest. */
    public static final byte[] SHA1_DIGEST_INFO_PREFIX = {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private static final int RSA_WORDS = 64; // 2048-bit modulus, in 32-bit words

    private static final char[] BASE64 =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    private AdbProtocol() {
    }

    public static final class Header {
        public final int command;
        public final int arg0;
        public final int arg1;
        public final int length;

        Header(int command, int arg0, int arg1, int length) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.length = length;
        }
    }

    public static byte[] encodeHeader(int command, int arg0, int arg1, byte[] payload, int offset, int length) {
        ByteBuffer b = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(command);
        b.putInt(arg0);
        b.putInt(arg1);
        b.putInt(length);
        b.putInt(checksum(payload, offset, length));
        b.putInt(~command);
        return b.array();
    }

    public static int checksum(byte[] payload, int offset, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += payload[offset + i] & 0xff;
        }
        return sum;
    }

    public static Header decodeHeader(byte[] h) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(h, 0, HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        int command = b.getInt();
        int arg0 = b.getInt();
        int arg1 = b.getInt();
        int length = b.getInt();
        b.getInt(); // checksum, not required since protocol 0x01000001
        int magic = b.getInt();
        if (magic != ~command) {
            throw new IOException("ADB: encabezado inválido");
        }
        if (length < 0 || length > MAX_ACCEPTED_PAYLOAD) {
            throw new IOException("ADB: tamaño de mensaje inválido (" + length + ")");
        }
        return new Header(command, arg0, arg1, length);
    }

    /**
     * Android's mincrypt RSAPublicKey struct (little-endian): word count, -1/n mod 2^32,
     * modulus words, R^2 mod n words (R = 2^2048) and the public exponent.
     */
    public static byte[] encodeMincryptKey(BigInteger modulus, BigInteger exponent) {
        if (modulus.bitLength() > RSA_WORDS * 32 || !modulus.testBit(0)) {
            throw new IllegalArgumentException("Se requiere una llave RSA de 2048 bits");
        }
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(modulus.mod(r32).modInverse(r32)).mod(r32);
        BigInteger rr = BigInteger.ONE.shiftLeft(RSA_WORDS * 32 * 2).mod(modulus);

        ByteBuffer b = ByteBuffer.allocate(4 + 4 + RSA_WORDS * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(RSA_WORDS);
        b.putInt(n0inv.intValue());
        putWords(b, modulus);
        putWords(b, rr);
        b.putInt(exponent.intValue());
        return b.array();
    }

    private static void putWords(ByteBuffer b, BigInteger value) {
        BigInteger mask = BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE);
        for (int i = 0; i < RSA_WORDS; i++) {
            b.putInt(value.shiftRight(32 * i).and(mask).intValue());
        }
    }

    public static byte[] publicKeyPayload(BigInteger modulus, BigInteger exponent, String name) {
        byte[] bytes = publicKeyString(modulus, exponent, name).getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[bytes.length + 1]; // trailing NUL, as the adb host sends it
        System.arraycopy(bytes, 0, out, 0, bytes.length);
        return out;
    }

    /** "BASE64 name": one line of adb_keys, and what wireless pairing sends. */
    public static String publicKeyString(BigInteger modulus, BigInteger exponent, String name) {
        return base64(encodeMincryptKey(modulus, exponent)) + " " + name;
    }

    public static String base64(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        int i = 0;
        while (i + 2 < data.length) {
            int v = ((data[i] & 0xff) << 16) | ((data[i + 1] & 0xff) << 8) | (data[i + 2] & 0xff);
            sb.append(BASE64[(v >>> 18) & 63]).append(BASE64[(v >>> 12) & 63])
                    .append(BASE64[(v >>> 6) & 63]).append(BASE64[v & 63]);
            i += 3;
        }
        int rest = data.length - i;
        if (rest == 1) {
            int v = (data[i] & 0xff) << 16;
            sb.append(BASE64[(v >>> 18) & 63]).append(BASE64[(v >>> 12) & 63]).append("==");
        } else if (rest == 2) {
            int v = ((data[i] & 0xff) << 16) | ((data[i + 1] & 0xff) << 8);
            sb.append(BASE64[(v >>> 18) & 63]).append(BASE64[(v >>> 12) & 63])
                    .append(BASE64[(v >>> 6) & 63]).append('=');
        }
        return sb.toString();
    }
}

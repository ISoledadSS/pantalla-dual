// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

import io.github.isoledadss.dualscreen.adb.AdbProtocol;
import io.github.isoledadss.dualscreen.adb.AdbTlsIdentity;

/**
 * A software RSA identity with a self-signed X.509 certificate written by hand in DER, for the
 * tests (the app keeps its key in the Android Keystore, which makes the certificate itself).
 */
final class TestIdentity implements AdbTlsIdentity {

    final KeyPair keys;
    private final X509Certificate cert;
    private final String name;

    TestIdentity(String name) throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        keys = g.generateKeyPair();
        this.name = name;
        cert = selfSigned(keys, "CN=" + name);
    }

    @Override
    public PrivateKey privateKey() {
        return keys.getPrivate();
    }

    @Override
    public X509Certificate certificate() {
        return cert;
    }

    @Override
    public String publicKeyString() {
        RSAPublicKey pub = (RSAPublicKey) keys.getPublic();
        return AdbProtocol.publicKeyString(pub.getModulus(), pub.getPublicExponent(), name);
    }

    // ------------------------------------------------------------------ minimal DER

    static X509Certificate selfSigned(KeyPair keys, String cn) throws GeneralSecurityException {
        byte[] sha256WithRsa = seq(oid("1.2.840.113549.1.1.11"), new byte[] {0x05, 0x00});
        byte[] nameDer = seq(set(seq(oid("2.5.4.3"), tlv(0x0c, cn.substring(3).getBytes(StandardCharsets.UTF_8)))));
        long now = System.currentTimeMillis();
        byte[] validity = seq(utcTime(new Date(now - 86400000L)), utcTime(new Date(now + 3650L * 86400000L)));
        byte[] tbs = seq(
                tlv(0xa0, tlv(0x02, new byte[] {2})),    // v3
                tlv(0x02, new byte[] {1}),               // serial
                sha256WithRsa, nameDer, validity, nameDer,
                keys.getPublic().getEncoded());          // SubjectPublicKeyInfo as is
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(keys.getPrivate());
        s.update(tbs);
        byte[] sig = s.sign();
        byte[] bits = new byte[sig.length + 1];
        System.arraycopy(sig, 0, bits, 1, sig.length);
        byte[] der = seq(tbs, sha256WithRsa, tlv(0x03, bits));
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
    }

    private static byte[] utcTime(Date d) {
        SimpleDateFormat f = new SimpleDateFormat("yyMMddHHmmss'Z'");
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return tlv(0x17, f.format(d).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] oid(String dotted) {
        String[] p = dotted.split("\\.");
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(Integer.parseInt(p[0]) * 40 + Integer.parseInt(p[1]));
        for (int i = 2; i < p.length; i++) {
            long v = Long.parseLong(p[i]);
            byte[] tmp = new byte[10];
            int n = 0;
            do {
                tmp[n++] = (byte) (v & 0x7f);
                v >>>= 7;
            } while (v > 0);
            for (int j = n - 1; j >= 0; j--) {
                b.write(tmp[j] | (j > 0 ? 0x80 : 0));
            }
        }
        return tlv(0x06, b.toByteArray());
    }

    private static byte[] seq(byte[]... parts) {
        return tlv(0x30, concat(parts));
    }

    private static byte[] set(byte[]... parts) {
        return tlv(0x31, concat(parts));
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            b.write(p, 0, p.length);
        }
        return b.toByteArray();
    }

    private static byte[] tlv(int tag, byte[] value) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(tag);
        int n = value.length;
        if (n < 0x80) {
            b.write(n);
        } else if (n < 0x100) {
            b.write(0x81);
            b.write(n);
        } else {
            b.write(0x82);
            b.write(n >> 8);
            b.write(n & 0xff);
        }
        b.write(value, 0, value.length);
        return b.toByteArray();
    }
}

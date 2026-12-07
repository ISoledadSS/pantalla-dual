// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks of wireless debugging pairing that need package-private access; called from SelfTest.
 *
 * <p>The vectors come from BoringSSL's own SPAKE2 (spake25519.cc with RAND_bytes replaced by the
 * fixed bytes below) and from AOSP's Aes128Gcm (pairing_auth/aes_128_gcm.cpp) over the key it
 * produced: the same bytes adbd computes. See tools/cruce_aosp.
 */
public final class PairingChecks {

    public interface Check {
        void check(boolean condition, String what);
    }

    private PairingChecks() {
    }

    public static void run(Check c) throws Exception {
        boringSslVectors(c);
        roundTrips(c);
        curve(c);
        mdns(c);
    }

    private static void boringSslVectors(Check c) throws Exception {
        // password: "123456" followed by 64 bytes 0xab (in pairing: the code, then the TLS exporter)
        StringBuilder pw = new StringBuilder("313233343536");
        for (int i = 0; i < 64; i++) {
            pw.append("ab");
        }
        byte[] password = Spake2.hex(pw.toString());
        byte[] ra = new byte[64];
        byte[] rb = new byte[64];
        for (int i = 0; i < 64; i++) {
            ra[i] = (byte) i;
            rb[i] = (byte) (255 - i);
        }
        PairingAuth alice = PairingAuth.withRandom(Spake2.Role.ALICE, password, ra);
        PairingAuth bob = PairingAuth.withRandom(Spake2.Role.BOB, password, rb);
        c.check(hex(alice.message()).equals("041837c823843776aec3dd0134b87b9641964c7a269e622199dd8b0a7f512697"),
                "SPAKE2 (cliente) igual a BoringSSL");
        c.check(hex(bob.message()).equals("079a4af7417c78f7bc6c35c30807fe83e0b1ff195d0abad028e51a33febce000"),
                "SPAKE2 (servidor) igual a BoringSSL");
        alice.initCipher(bob.message());
        bob.initCipher(alice.message());

        byte[] info = new byte[8192];
        info[0] = 1;
        byte[] guid = "adb-R5CX12345-AbCdEf".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(guid, 0, info, 1, guid.length);
        byte[] sealed = alice.encrypt(info);
        c.check(sealed.length == 8208, "PeerInfo cifrado: 8192 + 16 de etiqueta");
        c.check(hex(MessageDigest.getInstance("SHA-256").digest(sealed))
                        .equals("c541976c30760eec81dcef7e88ed6725da41627074cc37dfab5687ce6172d06b"),
                "AES-128-GCM con la llave de HKDF igual a AOSP (secuencia 0)");
        c.check(hex(alice.encrypt("hola".getBytes(StandardCharsets.US_ASCII)))
                        .equals("c7665d0145d0f68f2a662a201cb2c1c9bf5c9209"),
                "segundo mensaje con el nonce de la secuencia 1, igual a AOSP");
        byte[] opened = bob.decrypt(sealed);
        c.check(opened.length == 8192 && opened[0] == 1, "el otro lado descifra el PeerInfo");
    }

    private static void roundTrips(Check c) throws Exception {
        byte[] right = "839201".getBytes(StandardCharsets.US_ASCII);
        PairingAuth a = PairingAuth.client(right);
        PairingAuth b = PairingAuth.server(right);
        a.initCipher(b.message());
        b.initCipher(a.message());
        c.check(new String(b.decrypt(a.encrypt("x".getBytes(StandardCharsets.US_ASCII))),
                StandardCharsets.US_ASCII).equals("x"), "mismo código: los dos lados se entienden");

        PairingAuth x = PairingAuth.client(right);
        PairingAuth y = PairingAuth.server("839202".getBytes(StandardCharsets.US_ASCII));
        x.initCipher(y.message());
        y.initCipher(x.message());
        boolean rejected = false;
        try {
            y.decrypt(x.encrypt("x".getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            rejected = true;
        }
        c.check(rejected, "código distinto: el descifrado falla");

        PairingAuth z = PairingAuth.client(right);
        boolean bad = false;
        try {
            z.initCipher(new byte[31]);
        } catch (GeneralSecurityException e) {
            bad = true;
        }
        c.check(bad, "mensaje SPAKE2 de tamaño inválido rechazado");

        byte[] notOnCurve = Spake2.hex("0200000000000000000000000000000000000000000000000000000000000000");
        boolean offCurve = false;
        try {
            PairingAuth.client(right).initCipher(notOnCurve);
        } catch (GeneralSecurityException e) {
            offCurve = true;
        }
        c.check(offCurve, "un punto fuera de la curva se rechaza");
    }

    private static void curve(Check c) {
        // [L]B is the neutral element; B, M and N decode; 8 * small-order stuff vanishes.
        c.check(hex(Spake2.B.multiply(Spake2.L).encode())
                        .equals("0100000000000000000000000000000000000000000000000000000000000000"),
                "el orden del subgrupo anula la base");
        c.check(Spake2.M != null && Spake2.N != null, "M y N de BoringSSL son puntos de la curva");
        byte[] b = Spake2.B.encode();
        c.check(hex(b).equals("5866666666666666666666666666666666666666666666666666666666666666"),
                "la base se codifica como en RFC 8032");
        c.check(hex(PairingAuth.nonce(0x0102030405060708L)).equals("080706050403020100000000"),
                "nonce: secuencia en little-endian y ceros");
    }

    private static void mdns(Check c) throws Exception {
        // An answer as adbd's mDNS sends it: PTR plus SRV, TXT and A in additionals, with compression.
        ByteArrayOutputStream m = new ByteArrayOutputStream();
        short16(m, 0);
        short16(m, 0x8400);
        short16(m, 0);
        short16(m, 1);
        short16(m, 0);
        short16(m, 3);
        int typeOffset = m.size();
        MdnsBrowser.writeName(m, "_adb-tls-connect._tcp.local");
        short16(m, MdnsBrowser.TYPE_PTR);
        short16(m, 1);
        int32(m, 120);
        ByteArrayOutputStream instance = new ByteArrayOutputStream();
        byte[] label = "adb-R5CX12345-AbCdEf".getBytes(StandardCharsets.US_ASCII);
        instance.write(label.length);
        instance.write(label, 0, label.length);
        instance.write(0xc0 | (typeOffset >> 8));
        instance.write(typeOffset & 0xff);
        short16(m, instance.size());
        int instanceOffset = m.size();
        m.write(instance.toByteArray(), 0, instance.size());

        m.write(0xc0 | (instanceOffset >> 8));
        m.write(instanceOffset & 0xff);
        short16(m, MdnsBrowser.TYPE_SRV);
        short16(m, 0x8001);
        int32(m, 120);
        ByteArrayOutputStream srv = new ByteArrayOutputStream();
        short16(srv, 0);
        short16(srv, 0);
        short16(srv, 37123);
        MdnsBrowser.writeName(srv, "Android-7.local");
        short16(m, srv.size());
        m.write(srv.toByteArray(), 0, srv.size());

        m.write(0xc0 | (instanceOffset >> 8));
        m.write(instanceOffset & 0xff);
        short16(m, 16);
        short16(m, 0x8001);
        int32(m, 120);
        short16(m, 7);
        m.write(6);
        m.write("api=37".getBytes(StandardCharsets.US_ASCII), 0, 6);

        MdnsBrowser.writeName(m, "Android-7.local");
        short16(m, MdnsBrowser.TYPE_A);
        short16(m, 0x8001);
        int32(m, 120);
        short16(m, 4);
        m.write(new byte[] {(byte) 192, (byte) 168, 43, 107}, 0, 4);

        MdnsBrowser.Collector col = new MdnsBrowser.Collector(MdnsBrowser.ADB_TLS_CONNECT);
        col.add(m.toByteArray(), InetAddress.getByName("192.168.43.107"));
        List<MdnsBrowser.Service> found = col.resolved();
        c.check(found.size() == 1, "mDNS: un servicio encontrado");
        MdnsBrowser.Service s = found.get(0);
        c.check(s.instance.equals("adb-R5CX12345-AbCdEf"), "mDNS: nombre de la instancia (el GUID)");
        c.check(s.port == 37123, "mDNS: puerto del SRV");
        c.check(s.address.getHostAddress().equals("192.168.43.107"), "mDNS: dirección del registro A");
        c.check(col.done("ADB-r5cx12345-abcdef") && !col.done("adb-otro"), "mDNS: búsqueda por GUID sin mayúsculas");

        // Without SRV yet: the next query asks for it.
        MdnsBrowser.Collector partial = new MdnsBrowser.Collector(MdnsBrowser.ADB_TLS_CONNECT);
        byte[] onlyPtr = java.util.Arrays.copyOf(m.toByteArray(), instanceOffset + instance.size());
        onlyPtr[11] = 0; // additional count 0
        partial.add(onlyPtr, null);
        c.check(partial.resolved().isEmpty() && partial.missingSrv().size() == 1, "mDNS: falta el SRV y se pide");

        List<Object[]> q = new ArrayList<Object[]>();
        q.add(new Object[] {MdnsBrowser.ADB_TLS_PAIRING, MdnsBrowser.TYPE_PTR});
        byte[] query = MdnsBrowser.query(q);
        int[] pos = {12};
        c.check(MdnsBrowser.readName(query, pos).equals(MdnsBrowser.ADB_TLS_PAIRING) && query.length == pos[0] + 4,
                "mDNS: la pregunta se escribe y se lee igual");
    }

    private static void short16(ByteArrayOutputStream b, int v) {
        b.write((v >> 8) & 0xff);
        b.write(v & 0xff);
    }

    private static void int32(ByteArrayOutputStream b, int v) {
        short16(b, v >>> 16);
        short16(b, v & 0xffff);
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            s.append(String.format("%02x", x & 0xff));
        }
        return s.toString();
    }
}

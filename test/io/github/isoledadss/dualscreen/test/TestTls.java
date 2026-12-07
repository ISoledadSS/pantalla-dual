// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.test;

import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

import org.conscrypt.Conscrypt;

/** The device side of TLS in the tests, with Conscrypt like adbd uses BoringSSL. */
final class TestTls {

    private TestTls() {
    }

    /**
     * A server context presenting {@code identity}; clients must send a certificate, and if
     * {@code authorized} is not null its key must be that one (what adbd checks against adb_keys).
     */
    static SSLContext server(final TestIdentity identity, final PublicKey authorized) throws GeneralSecurityException {
        SSLContext ctx = SSLContext.getInstance("TLSv1.3", Conscrypt.newProvider());
        KeyManager km = new X509ExtendedKeyManager() {
            @Override
            public String[] getClientAliases(String keyType, Principal[] issuers) {
                return new String[] {"d"};
            }

            @Override
            public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket socket) {
                return "d";
            }

            @Override
            public String[] getServerAliases(String keyType, Principal[] issuers) {
                return new String[] {"d"};
            }

            @Override
            public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
                return "d";
            }

            @Override
            public String chooseEngineServerAlias(String keyType, Principal[] issuers, SSLEngine engine) {
                return "d";
            }

            @Override
            public X509Certificate[] getCertificateChain(String alias) {
                return new X509Certificate[] {identity.certificate()};
            }

            @Override
            public PrivateKey getPrivateKey(String alias) {
                return identity.privateKey();
            }
        };
        TrustManager tm = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (authorized != null && !Arrays.equals(authorized.getEncoded(), chain[0].getPublicKey().getEncoded())) {
                    throw new CertificateException("llave desconocida");
                }
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("solo servidor");
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
        ctx.init(new KeyManager[] {km}, new TrustManager[] {tm}, new SecureRandom());
        return ctx;
    }

    static SSLSocket accept(SSLContext ctx, Socket raw) throws java.io.IOException {
        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(raw, raw.getInetAddress().getHostAddress(),
                raw.getPort(), true);
        s.setUseClientMode(false);
        s.setNeedClientAuth(true);
        s.setEnabledProtocols(new String[] {"TLSv1.3"});
        s.startHandshake();
        return s;
    }
}

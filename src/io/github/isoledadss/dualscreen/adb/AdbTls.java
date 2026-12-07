// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0

package io.github.isoledadss.dualscreen.adb;

import java.io.IOException;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

import org.conscrypt.Conscrypt;

/**
 * TLS 1.3 the way adbd speaks it, through Conscrypt (BoringSSL): Android before 10 has no TLS 1.3
 * of its own. We always present our certificate, which is how the main phone recognizes us.
 *
 * <p>The main phone's certificate is not checked, and cannot be: adbd makes a new random key for
 * it every time it starts, and AOSP's own adb accepts any. Authentication goes one way only.
 */
public final class AdbTls {

    private static final String LABEL = "adb-label\0"; // with its NUL, as sizeof() in AOSP
    private static volatile Provider provider;

    private AdbTls() {
    }

    /** Conscrypt as a provider of our own, not installed for the rest of the app. */
    static Provider provider() {
        Provider p = provider;
        if (p == null) {
            synchronized (AdbTls.class) {
                p = provider;
                if (p == null) {
                    p = Conscrypt.newProvider();
                    provider = p;
                }
            }
        }
        return p;
    }

    /**
     * Turns a connected socket into the TLS client side, handshake included. Closing the result
     * closes {@code socket} too.
     */
    public static SSLSocket client(Socket socket, AdbTlsIdentity identity) throws IOException {
        try {
            SSLContext ctx = SSLContext.getInstance("TLSv1.3", provider());
            ctx.init(new KeyManager[] {new IdentityKeyManager(identity)},
                    new TrustManager[] {new AnyServerTrustManager()}, new SecureRandom());
            String host = socket.getInetAddress() != null ? socket.getInetAddress().getHostAddress() : "adb";
            SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(socket, host, socket.getPort(), true);
            s.setUseClientMode(true);
            s.setEnabledProtocols(new String[] {"TLSv1.3"});
            Conscrypt.setUseSessionTickets(s, false);
            s.startHandshake();
            return s;
        } catch (GeneralSecurityException e) {
            throw new IOException("No se pudo preparar TLS: " + e.getMessage(), e);
        }
    }

    /** The 64 bytes that pairing mixes into the code, so the pairing cannot be relayed. */
    static byte[] exportedKey(SSLSocket socket) throws IOException {
        return Conscrypt.exportKeyingMaterial(socket, LABEL, null, 64);
    }

    // ------------------------------------------------------------------ key and trust managers

    /** Always our one identity, whatever issuers adbd lists (it lists its known keys). */
    static final class IdentityKeyManager extends X509ExtendedKeyManager {
        private static final String ALIAS = "adb";
        private final AdbTlsIdentity identity;

        IdentityKeyManager(AdbTlsIdentity identity) {
            this.identity = identity;
        }

        @Override
        public String[] getClientAliases(String keyType, Principal[] issuers) {
            return new String[] {ALIAS};
        }

        @Override
        public String chooseClientAlias(String[] keyTypes, Principal[] issuers, Socket socket) {
            return ALIAS;
        }

        @Override
        public String chooseEngineClientAlias(String[] keyTypes, Principal[] issuers, SSLEngine engine) {
            return ALIAS;
        }

        @Override
        public String[] getServerAliases(String keyType, Principal[] issuers) {
            return new String[] {ALIAS};
        }

        @Override
        public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
            return ALIAS;
        }

        @Override
        public String chooseEngineServerAlias(String keyType, Principal[] issuers, SSLEngine engine) {
            return ALIAS;
        }

        @Override
        public X509Certificate[] getCertificateChain(String alias) {
            return new X509Certificate[] {identity.certificate()};
        }

        @Override
        public PrivateKey getPrivateKey(String alias) {
            return identity.privateKey();
        }
    }

    /**
     * Accepts the main phone's certificate whatever it is (see the class comment). Plain
     * X509TrustManager: the extended one is API 24 and the build compiles against API 23.
     */
    static final class AnyServerTrustManager implements X509TrustManager {
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            if (chain == null || chain.length == 0) {
                throw new CertificateException("El teléfono principal no envió su certificado");
            }
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("solo cliente");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}

// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
// The TLS step of adbd: CNXN in clear, STLS both ways, TLS 1.3 server with AOSP's TlsConnection,
// client accepted only if its public key modulus is the one given; then CNXN inside TLS.
#include <adb/tls/tls_connection.h>
#include <adb/crypto/key.h>
#include <adb/crypto/x509_generator.h>
#include <openssl/rsa.h>
#include <openssl/bn.h>
#include <openssl/x509.h>
#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

static const uint32_t A_CNXN = 0x4e584e43, A_STLS = 0x534c5453;
static std::string g_modulus_hex;

static bool read_all(int fd, void* b, size_t n) { uint8_t* p = (uint8_t*)b; while (n) { ssize_t r = read(fd, p, n); if (r <= 0) return false; p += r; n -= r; } return true; }
static std::vector<uint8_t> packet(uint32_t cmd, uint32_t a0, uint32_t a1, const std::string& payload) {
  uint32_t h[6] = {cmd, a0, a1, (uint32_t)payload.size(), 0, cmd ^ 0xffffffff};
  std::vector<uint8_t> v((uint8_t*)h, (uint8_t*)h + 24); v.insert(v.end(), payload.begin(), payload.end()); return v;
}

int main(int argc, char** argv) {
  if (argc != 3) { fprintf(stderr, "uso: adbd_tls <puerto> <modulo hex autorizado>\n"); return 2; }
  int port = atoi(argv[1]); g_modulus_hex = argv[2];
  bssl::UniquePtr<RSA> rsa(RSA_new()); bssl::UniquePtr<BIGNUM> e(BN_new()); BN_set_word(e.get(), RSA_F4);
  RSA_generate_key_ex(rsa.get(), 2048, e.get(), nullptr);
  bssl::UniquePtr<EVP_PKEY> pkey(EVP_PKEY_new()); EVP_PKEY_set1_RSA(pkey.get(), rsa.get());
  auto cert = adb::crypto::GenerateX509Certificate(pkey.get());
  std::string cert_pem = adb::crypto::X509ToPEMString(cert.get()), key_pem = adb::crypto::Key::ToPEMString(pkey.get());

  int ls = socket(AF_INET, SOCK_STREAM, 0); int one = 1; setsockopt(ls, SOL_SOCKET, SO_REUSEADDR, &one, sizeof(one));
  sockaddr_in a{}; a.sin_family = AF_INET; a.sin_port = htons(port); a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
  if (bind(ls, (sockaddr*)&a, sizeof(a)) != 0 || listen(ls, 1) != 0) { perror("bind"); return 1; }
  printf("LISTO\n"); fflush(stdout);
  int fd = accept(ls, nullptr, nullptr); close(ls);

  uint32_t h[6];
  if (!read_all(fd, h, 24) || h[0] != A_CNXN) { printf("SIN_CNXN\n"); return 1; }
  std::vector<uint8_t> banner(h[3]); read_all(fd, banner.data(), banner.size());
  auto stls = packet(A_STLS, 0x01000000, 0, ""); write(fd, stls.data(), stls.size());
  if (!read_all(fd, h, 24) || h[0] != A_STLS || h[1] != 0x01000000) { printf("SIN_STLS\n"); return 1; }

  auto tls = adb::tls::TlsConnection::Create(adb::tls::TlsConnection::Role::Server, cert_pem, key_pem, fd);
  tls->SetCertVerifyCallback([](X509_STORE_CTX* ctx) {
    X509* c = X509_STORE_CTX_get0_cert(ctx);
    bssl::UniquePtr<EVP_PKEY> k(X509_get_pubkey(c));
    const RSA* r = EVP_PKEY_get0_RSA(k.get());
    char* hex = r ? BN_bn2hex(RSA_get0_n(r)) : nullptr;
    bool ok = hex && strcasecmp(hex, g_modulus_hex.c_str()) == 0;
    printf("cliente presenta llave %s\n", ok ? "autorizada" : "DESCONOCIDA"); fflush(stdout);
    OPENSSL_free(hex);
    return ok ? 1 : 0;
  });
  if (tls->DoHandshake() != adb::tls::TlsConnection::TlsError::Success) { printf("HANDSHAKE_RECHAZADO\n"); return 3; }
  printf("HANDSHAKE_OK\n"); fflush(stdout);
  auto cnxn = packet(A_CNXN, 0x01000001, 1024 * 1024, std::string("device::ro.product.model=SM-S921B;\0", 34));
  tls->WriteFully(std::string_view((const char*)cnxn.data(), cnxn.size()));
  auto next = tls->ReadFully(24);
  printf("despues de CNXN el cliente %s\n", next.empty() ? "cerró" : "envió un mensaje");
  return 0;
}

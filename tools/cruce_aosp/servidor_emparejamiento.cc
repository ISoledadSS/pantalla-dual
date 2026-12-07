// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
// AOSP's own pairing server code (pairing_connection.cpp + tls_connection.cpp + pairing_auth.cpp),
// one connection, to check the app's client against the real thing.
#include <adb/pairing/pairing_connection.h>
#include <adb/crypto/key.h>
#include <adb/crypto/x509_generator.h>
#include <openssl/rsa.h>
#include <openssl/bn.h>
#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>
#include <condition_variable>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>

struct Waiter { std::mutex m; std::condition_variable cv; bool done = false; bool ok = false; PeerInfo info; };

static void OnResult(const PeerInfo* p, int, void* opaque) {
  auto* w = static_cast<Waiter*>(opaque);
  std::lock_guard<std::mutex> lock(w->m);
  w->done = true; w->ok = p != nullptr; if (p) memcpy(&w->info, p, sizeof(PeerInfo));
  w->cv.notify_all();
}

int main(int argc, char** argv) {
  if (argc != 3) { fprintf(stderr, "uso: servidor <puerto> <codigo>\n"); return 2; }
  int port = atoi(argv[1]); std::string code = argv[2];
  bssl::UniquePtr<RSA> rsa(RSA_new()); bssl::UniquePtr<BIGNUM> e(BN_new()); BN_set_word(e.get(), RSA_F4);
  RSA_generate_key_ex(rsa.get(), 2048, e.get(), nullptr);
  bssl::UniquePtr<EVP_PKEY> pkey(EVP_PKEY_new()); EVP_PKEY_set1_RSA(pkey.get(), rsa.get());
  auto cert = adb::crypto::GenerateX509Certificate(pkey.get());
  std::string cert_pem = adb::crypto::X509ToPEMString(cert.get());
  std::string key_pem = adb::crypto::Key::ToPEMString(pkey.get());

  int ls = socket(AF_INET, SOCK_STREAM, 0); int one = 1; setsockopt(ls, SOL_SOCKET, SO_REUSEADDR, &one, sizeof(one));
  sockaddr_in a{}; a.sin_family = AF_INET; a.sin_port = htons(port); a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
  if (bind(ls, (sockaddr*)&a, sizeof(a)) != 0 || listen(ls, 1) != 0) { perror("bind"); return 1; }
  printf("LISTO\n"); fflush(stdout);
  int fd = accept(ls, nullptr, nullptr); close(ls);

  PeerInfo mine = {}; mine.type = ADB_DEVICE_GUID; const char* guid = "adb-R5CX12345-AbCdEf"; memcpy(mine.data, guid, strlen(guid));
  auto* ctx = pairing_connection_server_new(reinterpret_cast<const uint8_t*>(code.data()), code.size(), &mine,
      reinterpret_cast<const uint8_t*>(cert_pem.data()), cert_pem.size(),
      reinterpret_cast<const uint8_t*>(key_pem.data()), key_pem.size());
  Waiter w;
  if (!pairing_connection_start(ctx, fd, OnResult, &w)) { printf("NO_ARRANCA\n"); return 1; }
  std::unique_lock<std::mutex> lock(w.m); w.cv.wait(lock, [&] { return w.done; });
  if (w.ok) printf("OK tipo=%d datos=%s\n", w.info.type, reinterpret_cast<const char*>(w.info.data));
  else printf("FALLO\n");
  fflush(stdout);
  lock.unlock();
  pairing_connection_destroy(ctx);
  return w.ok ? 0 : 3;
}

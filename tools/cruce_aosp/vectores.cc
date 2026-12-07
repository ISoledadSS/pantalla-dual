// Copyright 2026 ISoledadSS
// SPDX-License-Identifier: Apache-2.0
// Fixed-randomness SPAKE2 vectors from BoringSSL's own code, plus AOSP's Aes128Gcm on the key.
#include <openssl/curve25519.h>
#include <openssl/sha.h>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>
#include "adb/pairing/aes_128_gcm.h"

static std::vector<uint8_t> g_rand;
void det_random(uint8_t* out, size_t len) { memcpy(out, g_rand.data(), len); }

SPAKE2_CTX* DET_SPAKE2_CTX_new(enum spake2_role_t, const uint8_t*, size_t, const uint8_t*, size_t);
void DET_SPAKE2_CTX_free(SPAKE2_CTX*);
int DET_SPAKE2_generate_msg(SPAKE2_CTX*, uint8_t*, size_t*, size_t, const uint8_t*, size_t);
int DET_SPAKE2_process_msg(SPAKE2_CTX*, uint8_t*, size_t*, size_t, const uint8_t*, size_t);

static std::vector<uint8_t> unhex(const char* s) {
  std::vector<uint8_t> v; for (size_t i = 0; s[i] && s[i + 1]; i += 2) { unsigned b; sscanf(s + i, "%2x", &b); v.push_back(b); } return v;
}
static void hex(const char* label, const uint8_t* p, size_t n) {
  printf("%s=", label); for (size_t i = 0; i < n; i++) printf("%02x", p[i]); printf("\n");
}

int main(int argc, char** argv) {
  if (argc != 4) { fprintf(stderr, "uso: vectores <password hex> <alice rand64 hex> <bob rand64 hex>\n"); return 2; }
  std::vector<uint8_t> pw = unhex(argv[1]), ra = unhex(argv[2]), rb = unhex(argv[3]);
  static const uint8_t kClient[] = "adb pair client";
  static const uint8_t kServer[] = "adb pair server";
  SPAKE2_CTX* a = DET_SPAKE2_CTX_new(spake2_role_alice, kClient, sizeof(kClient), kServer, sizeof(kServer));
  SPAKE2_CTX* b = DET_SPAKE2_CTX_new(spake2_role_bob, kServer, sizeof(kServer), kClient, sizeof(kClient));
  uint8_t ma[32], mb[32], ka[64], kb[64]; size_t n;
  g_rand = ra; if (!DET_SPAKE2_generate_msg(a, ma, &n, sizeof(ma), pw.data(), pw.size())) return 1;
  g_rand = rb; if (!DET_SPAKE2_generate_msg(b, mb, &n, sizeof(mb), pw.data(), pw.size())) return 1;
  if (!DET_SPAKE2_process_msg(a, ka, &n, sizeof(ka), mb, sizeof(mb)) || n != 64) return 1;
  if (!DET_SPAKE2_process_msg(b, kb, &n, sizeof(kb), ma, sizeof(ma)) || n != 64) return 1;
  hex("alice_msg", ma, 32); hex("bob_msg", mb, 32); hex("alice_key", ka, 64); hex("bob_key", kb, 64);
  // AOSP's cipher over that key: two messages with sequence 0 and 1.
  adb::pairing::Aes128Gcm enc(ka, sizeof(ka));
  std::vector<uint8_t> info(8192, 0); info[0] = 1; const char* guid = "adb-R5CX12345-AbCdEf"; memcpy(&info[1], guid, strlen(guid));
  std::vector<uint8_t> out(enc.EncryptedSize(info.size()));
  auto sz = enc.Encrypt(info.data(), info.size(), out.data(), out.size());
  uint8_t d[32]; SHA256(out.data(), *sz, d); printf("cipher0_len=%zu\n", *sz); hex("cipher0_sha256", d, 32); hex("cipher0_tail", out.data() + *sz - 32, 32);
  std::vector<uint8_t> small = {'h', 'o', 'l', 'a'};
  std::vector<uint8_t> out2(enc.EncryptedSize(small.size()));
  auto sz2 = enc.Encrypt(small.data(), small.size(), out2.data(), out2.size());
  hex("cipher1", out2.data(), *sz2);
  return 0;
}

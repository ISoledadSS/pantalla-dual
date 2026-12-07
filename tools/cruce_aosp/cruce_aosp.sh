#!/usr/bin/env bash
# Copyright 2026 ISoledadSS
# SPDX-License-Identifier: Apache-2.0
#
# Checks the app's wireless debugging against the real code: BoringSSL's SPAKE2 and AOSP's adb
# pairing and TLS (pairing_auth, pairing_connection, tls). Builds them from source at fixed
# commits, then: SPAKE2 vectors with fixed randomness must equal the ones in PairingChecks; the
# app's client pairs with AOSP's pairing server (and fails with a wrong code); ADB inside TLS
# works with an authorized key and is refused with an unknown one. Needs git, cmake, ninja, g++.
# Slow (BoringSSL takes a few minutes), so it is not part of every build.
set -euo pipefail
cd "$(dirname "$0")/../.."
HERE=tools/cruce_aosp
W=build/cruce
BORINGSSL_COMMIT=7cab6966a0e9a601555f55ff0d84fc57e10b9c6b
ADB_COMMIT=f83360242ba6a66ae7570e126009ab530eeef120   # packages/modules/adb, LineageOS mirror of AOSP
mkdir -p "$W"

checkout() { # url dir commit
  if [ ! -d "$2/.git" ]; then
    git init -q "$2"
    git -C "$2" remote add origin "$1"
  fi
  git -C "$2" fetch -q --depth 1 origin "$3"
  git -C "$2" checkout -q FETCH_HEAD
}
checkout https://github.com/google/boringssl.git "$W/boringssl" "$BORINGSSL_COMMIT"
checkout https://github.com/LineageOS/android_packages_modules_adb.git "$W/adb" "$ADB_COMMIT"

B="$W/boringssl"
A="$W/adb"
if [ ! -f "$B/build/libssl.a" ]; then
  cmake -S "$B" -B "$B/build" -GNinja -DCMAKE_BUILD_TYPE=Release -DBUILD_TESTING=OFF > /dev/null
  ninja -C "$B/build" crypto ssl > /dev/null
fi

# BoringSSL's SPAKE2 with RAND_bytes replaced by fixed bytes, under other names.
sed -e 's/RAND_bytes(private_tmp, sizeof(private_tmp));/det_random(private_tmp, sizeof(private_tmp));/' \
    -e 's/\bSPAKE2_CTX_new\b/DET_SPAKE2_CTX_new/g; s/\bSPAKE2_CTX_free\b/DET_SPAKE2_CTX_free/g' \
    -e 's/\bSPAKE2_generate_msg\b/DET_SPAKE2_generate_msg/g; s/\bSPAKE2_process_msg\b/DET_SPAKE2_process_msg/g' \
    -e 's/^using namespace bssl;$/using namespace bssl;\nvoid det_random(uint8_t *out, size_t len);\nvoid DET_SPAKE2_CTX_free(SPAKE2_CTX *ctx);/' \
    "$B/crypto/curve25519/spake25519.cc" > "$B/crypto/curve25519/spake25519_det.cc"

INC="-I $HERE/stubs -I $A/pairing_auth/include -I $A/pairing_connection/include -I $A/tls/include -I $A/crypto/include -I $B/include -I $B"
O="$W/obj"
mkdir -p "$O"
CXX="g++ -std=c++20 -O1 -w -include cstring $INC"
$CXX -c "$B/crypto/curve25519/spake25519_det.cc" -o "$O/spake_det.o"
for f in pairing_auth/aes_128_gcm pairing_auth/pairing_auth pairing_connection/pairing_connection \
         tls/tls_connection crypto/x509_generator crypto/key; do
  $CXX -c "$A/$f.cpp" -o "$O/$(basename $f).o"
done
LIBS="$B/build/libssl.a $B/build/libcrypto.a -lpthread"
$CXX "$HERE/vectores.cc" "$O/spake_det.o" "$O/aes_128_gcm.o" $LIBS -o "$W/vectores"
$CXX "$HERE/servidor_emparejamiento.cc" "$O/pairing_connection.o" "$O/tls_connection.o" "$O/pairing_auth.o" \
  "$O/aes_128_gcm.o" "$O/x509_generator.o" "$O/key.o" $LIBS -o "$W/servidor_emparejamiento"
$CXX "$HERE/adbd_tls.cc" "$O/tls_connection.o" "$O/x509_generator.o" "$O/key.o" $LIBS -o "$W/adbd_tls"

echo "== vectores de BoringSSL"
PW=313233343536$(printf 'ab%.0s' $(seq 64))
RA=$(for i in $(seq 0 63); do printf '%02x' $i; done)
RB=$(for i in $(seq 0 63); do printf '%02x' $((255 - i)); done)
OUT=$("$W/vectores" "$PW" "$RA" "$RB")
echo "$OUT"
for v in 041837c823843776aec3dd0134b87b9641964c7a269e622199dd8b0a7f512697 \
         079a4af7417c78f7bc6c35c30807fe83e0b1ff195d0abad028e51a33febce000 \
         c541976c30760eec81dcef7e88ed6725da41627074cc37dfab5687ce6172d06b \
         c7665d0145d0f68f2a662a201cb2c1c9bf5c9209; do
  grep -q "$v" <<< "$OUT" || { echo "FALLA: BoringSSL/AOSP ya no dan $v (ver PairingChecks)"; exit 1; }
done

echo "== cliente de la app contra AOSP"
./tools/deps.sh > /dev/null
CP=build/deps/conscrypt-openjdk-uber-2.10.0.jar
mkdir -p "$W/java"
javac -nowarn -cp "$CP" -d "$W/java" $(find src/io/github/isoledadss/dualscreen/adb -name '*.java') \
  test/io/github/isoledadss/dualscreen/test/TestIdentity.java "$HERE/CruceAosp.java"
RUN="java -cp $W/java:$CP io.github.isoledadss.dualscreen.test.CruceAosp"
$RUN emparejar "$W/servidor_emparejamiento" 47311 482916 482916
$RUN emparejar "$W/servidor_emparejamiento" 47312 482916 482917
$RUN tls "$W/adbd_tls" 47313 si
$RUN tls "$W/adbd_tls" 47314 no
echo "OK: el cliente de la app y el código de AOSP/BoringSSL se entienden"

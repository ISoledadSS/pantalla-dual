#!/usr/bin/env bash
# Copyright 2026 ISoledadSS
# SPDX-License-Identifier: Apache-2.0
#
# Downloads the only third-party code that goes into the app, Conscrypt (TLS 1.3 for wireless
# debugging; Android before 10 has none), and its desktop build for the JVM tests. Both from
# Maven Central, accepted only with the SHA-256 written here. Result in build/deps/.
set -euo pipefail
cd "$(dirname "$0")/.."

CONSCRYPT_VERSION=2.10.0
ANDROID_SHA256=ac0f6c1b6ae6625603b8f68bb1dd5b9120115d97f2428e98679bf97c3e520551
OPENJDK_SHA256=69bf993353dd86d493b3bf07152aa124a5de0adad92bec11ee77c10f9d78e59b
MAVEN=https://repo1.maven.org/maven2/org/conscrypt
DEPS=build/deps
mkdir -p "$DEPS"

fetch() { # url file sha256
  if [ -f "$2" ] && echo "$3  $2" | sha256sum -c --status; then
    return 0
  fi
  curl -fsSL --retry 6 --retry-all-errors --retry-delay 5 -o "$2.tmp" "$1"
  if ! echo "$3  $2.tmp" | sha256sum -c --status; then
    rm -f "$2.tmp"
    echo "La huella SHA-256 de $(basename "$2") no coincide: no se usa." >&2
    exit 1
  fi
  mv "$2.tmp" "$2"
}

AAR="$DEPS/conscrypt-android-$CONSCRYPT_VERSION.aar"
JAR="$DEPS/conscrypt-openjdk-uber-$CONSCRYPT_VERSION.jar"
fetch "$MAVEN/conscrypt-android/$CONSCRYPT_VERSION/conscrypt-android-$CONSCRYPT_VERSION.aar" "$AAR" "$ANDROID_SHA256"
if [ "${1:-}" != "--solo-android" ]; then
  fetch "$MAVEN/conscrypt-openjdk-uber/$CONSCRYPT_VERSION/conscrypt-openjdk-uber-$CONSCRYPT_VERSION.jar" "$JAR" "$OPENJDK_SHA256"
fi

# Android: the classes without StatsLogImpl (see third_party/conscrypt), and the native code for
# phones (arm64-v8a, armeabi-v7a).
OUT="$DEPS/conscrypt-android"
if [ ! -f "$OUT/.listo-$CONSCRYPT_VERSION" ]; then
  rm -rf "$OUT"
  mkdir -p "$OUT"
  unzip -q -o "$AAR" classes.jar 'jni/arm64-v8a/*' 'jni/armeabi-v7a/*' -d "$OUT"
  mv "$OUT/classes.jar" "$OUT/conscrypt.jar"
  zip -q -d "$OUT/conscrypt.jar" 'org/conscrypt/metrics/StatsLogImpl.class' 'org/conscrypt/metrics/StatsLogImpl$1.class'
  touch "$OUT/.listo-$CONSCRYPT_VERSION"
fi

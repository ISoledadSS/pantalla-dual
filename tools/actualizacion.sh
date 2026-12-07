#!/usr/bin/env bash
# Copyright 2026 ISoledadSS
# SPDX-License-Identifier: Apache-2.0
#
# Writes actualizacion.txt, what the app reads to offer a new version: a few key=value lines,
# a blank line and the release notes. Every release uploads it under that same name, so the
# newest one is always at releases/latest/download/actualizacion.txt.
#
#   tools/actualizacion.sh PantallaDual-v0.7.apk v0.7 > actualizacion.txt
set -euo pipefail

if [ $# -ne 2 ]; then
  echo "Uso: $0 PantallaDual-vX.Y.apk vX.Y" >&2
  exit 2
fi
APK="$1"
TAG="$2"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
manifest() {
  sed -n "s/.*android:$1=\"\([^\"]*\)\".*/\1/p" "$ROOT/AndroidManifest.xml"
}
NAME=$(manifest versionName)
CODE=$(manifest versionCode)
MINSDK=$(manifest minSdkVersion)

if [ "v$NAME" != "$TAG" ]; then
  echo "AndroidManifest.xml dice versionName=$NAME, pero la versión es $TAG." >&2
  exit 1
fi
if [ "$(basename "$APK")" != "PantallaDual-$TAG.apk" ]; then
  echo "El APK debe llamarse PantallaDual-$TAG.apk." >&2
  exit 1
fi

printf 'version=%s\ncode=%s\ntag=%s\napk=%s\nsize=%s\nsha256=%s\nminsdk=%s\n\n' \
  "$NAME" "$CODE" "$TAG" "$(basename "$APK")" "$(stat -c %s "$APK")" \
  "$(sha256sum "$APK" | cut -d' ' -f1)" "$MINSDK"
if [ -f "$ROOT/notas/$TAG.md" ]; then
  cat "$ROOT/notas/$TAG.md"
fi

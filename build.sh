#!/usr/bin/env bash
# Copyright 2026 ISoledadSS
# SPDX-License-Identifier: Apache-2.0
#
# Builds Pantalla Dual without Gradle: aapt, javac, dx, zipalign, apksigner (Ubuntu packages).
# The one dependency, Conscrypt (TLS 1.3 for wireless debugging), comes from tools/deps.sh,
# checked against its SHA-256.
#
# Signing: keystore/release.jks with its password in keystore/pass.txt, or the paths in
# KEYSTORE and KEYSTORE_PASS_FILE. Without them, a local test key is created in
# keystore/debug.jks: fine for trying the app, useless for releases (an APK signed with
# another key cannot update it). keystore/ is in .gitignore: never commit it.
set -euo pipefail
cd "$(dirname "$0")"
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
OUT=build/apk
KS="${KEYSTORE:-keystore/release.jks}"
KS_PASS="${KEYSTORE_PASS_FILE:-keystore/pass.txt}"

if [ ! -f "$KS" ]; then
  KS=keystore/debug.jks
  KS_PASS=keystore/debug-pass.txt
  if [ ! -f "$KS" ]; then
    echo "Sin llave de publicación: creo una llave de prueba en $KS (no sirve para publicar)."
    mkdir -p keystore
    chmod 700 keystore
    (umask 077 && head -c 24 /dev/urandom | base64 > "$KS_PASS")
    keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias prueba -keyalg RSA -keysize 3072 \
      -validity 9125 -dname "CN=Pantalla Dual (prueba)" \
      -storepass:file "$KS_PASS" -keypass:file "$KS_PASS" 2>&1 | grep -v '^Picked up' || true
    chmod 600 "$KS"
  fi
fi

./tools/deps.sh --solo-android
CONSCRYPT=build/deps/conscrypt-android

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/stubs" "$OUT/assets/licencias" "$OUT/lib"

# Licenses travel inside the APK, next to the fonts and the native code they cover.
cp -r assets/. "$OUT/assets/"
cp licencias/* NOTICE "$OUT/assets/licencias/"
# So do this version's notes: the app shows them once, after updating.
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)
if [ -f "notas/v$VERSION.md" ]; then
  cp "notas/v$VERSION.md" "$OUT/assets/novedades.md"
fi

aapt package -f -m -J "$OUT/gen" -M AndroidManifest.xml -S res -A "$OUT/assets" -I "$AJ" -F "$OUT/resources.apk"
# Newer classes the app uses only where the phone has them (the Bluetooth gamepad, Android 9):
# declarations in stubs/ to compile against, never packaged, so the phone's own classes are used.
javac -Xlint:all -Xlint:-options -Werror -source 8 -target 8 -bootclasspath "$AJ" \
  -d "$OUT/stubs" $(find stubs -name '*.java') 2>&1 | grep -v '^Picked up' || true
test -f "$OUT/stubs/android/bluetooth/BluetoothHidDevice.class"
javac -Xlint:all -Xlint:-options -Werror -source 8 -target 8 -bootclasspath "$AJ" \
  -cp "$CONSCRYPT/conscrypt.jar:$OUT/stubs" \
  -d "$OUT/classes" $(find src third_party "$OUT/gen" -name '*.java') 2>&1 | grep -v '^Picked up' || true
test -f "$OUT/classes/io/github/isoledadss/dualscreen/android/MainActivity.class"
if [ -d "$OUT/classes/android" ]; then
  echo "Una declaración de stubs/ terminó en el APK." >&2
  exit 1
fi
dalvik-exchange --dex --min-sdk-version=24 --output="$OUT/classes.dex" "$OUT/classes" "$CONSCRYPT/conscrypt.jar" \
  2>&1 | grep -v '^Picked up' || true
test -f "$OUT/classes.dex"
cp -r "$CONSCRYPT/jni/." "$OUT/lib/"
cp "$OUT/resources.apk" "$OUT/unsigned.apk"
(cd "$OUT" && aapt add unsigned.apk classes.dex lib/arm64-v8a/libconscrypt_jni.so \
  lib/armeabi-v7a/libconscrypt_jni.so > /dev/null)
zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
apksigner sign --ks "$KS" --ks-pass "file:$KS_PASS" --min-sdk-version 24 \
  --out "$OUT/PantallaDual.apk" "$OUT/aligned.apk" 2>&1 | grep -v '^Picked up' || true
apksigner verify -v --min-sdk-version 24 "$OUT/PantallaDual.apk" 2>&1 | grep -E "Verifies|v[123] scheme|DOES NOT|ERROR" || true
echo "APK: $OUT/PantallaDual.apk (firmado con $KS)"

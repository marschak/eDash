#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
ANDROID_HOME="${ANDROID_HOME:-$PWD/.build/sdk}"
USB_SERIAL_SRC="${USB_SERIAL_SRC:-$ANDROID_HOME/usb-serial-for-android-3.9.0}"
if [[ ! -f "$ANDROID_HOME/platforms/android-35/android.jar" || ! -d "$USB_SERIAL_SRC/usbSerialForAndroid/src/main/java" ]]; then
  echo "Set ANDROID_HOME and USB_SERIAL_SRC as described in README.md" >&2
  exit 1
fi
tools="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
out="$PWD/build"
manifest=AndroidManifest.xml
apk=E36-eDash.apk
export TZ=Europe/Kirov
build_date="$(date '+%d.%m.%Y %H:%M:%S')"
version_name="1.3 · $build_date"
version_code="$(( $(date +%s) - 1735689600 ))"
if [[ "${1:-}" == obd2 ]]; then
  version_name="1.1 · $build_date"
  out="$PWD/build/obd2"
  manifest=AndroidManifest.obd2.xml
  apk=eDash-OBD2.apk
fi
mkdir -p "$out/classes" "$out/dex" "$out/compile-only/androidx/annotation"
cat > "$out/compile-only/androidx/annotation/IntDef.java" <<'JAVA'
package androidx.annotation;
@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.SOURCE)
public @interface IntDef { long[] value() default {}; }
JAVA
mkdir -p "$out/compile-only/com/hoho/android/usbserial"
cat > "$out/compile-only/com/hoho/android/usbserial/BuildConfig.java" <<'JAVA'
package com.hoho.android.usbserial;
public final class BuildConfig { public static final boolean DEBUG = false; }
JAVA
find src "$USB_SERIAL_SRC/usbSerialForAndroid/src/main/java" "$out/compile-only" -name '*.java' -print > "$out/sources"
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 8 -classpath "$platform" -d "$out/classes" @"$out/sources"
"${JAVA_HOME:+$JAVA_HOME/bin/}jar" cf "$out/classes.jar" -C "$out/classes" local -C "$out/classes" com
"$tools/d8" --min-api 29 --lib "$platform" --output "$out/dex" "$out/classes.jar"
"$tools/aapt2" compile --dir res -o "$out/resources.zip"
"$tools/aapt2" link -I "$platform" -R "$out/resources.zip" --manifest "$manifest" --version-name "$version_name" --version-code "$version_code" -o "$out/unsigned.apk"
(cd "$out/dex" && zip -q "$out/unsigned.apk" classes.dex)
"$tools/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
if [[ ! -f "$out/debug.keystore" ]]; then
  "${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -genkeypair -keystore "$out/debug.keystore" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Android Debug"
fi
"$tools/apksigner" sign --ks "$out/debug.keystore" --ks-pass pass:android --out "$out/$apk" "$out/aligned.apk"
"$tools/apksigner" verify "$out/$apk"

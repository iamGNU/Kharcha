#!/usr/bin/env bash
# Builds Kharcha without Gradle or internet: just the Android SDK build tools and a JDK.
#   ./build.sh        your own app, Kharcha.apk: phone-only or synced with fin.py on this laptop
#   ./build.sh play   the Google Play bundle, Kharcha-play.aab: phone-only, no network access at all.
#                     Needs the package id in play-package.txt (see PLAN-release.md) and bundletool.
set -euo pipefail
cd "$(dirname "$0")"
FLAVOR="${1:-own}"
case "$FLAVOR" in own|play) ;; *) echo "Usage: ./build.sh [play]"; exit 1 ;; esac

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
JDK="${JAVA_HOME:-}"
if [ -z "$JDK" ]; then
  if command -v javac >/dev/null; then JDK="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
  else JDK="$(dirname "$(dirname "$(find "$HOME/.local/share" "$HOME/android-studio" /opt -path '*/bin/javac' 2>/dev/null | head -1)")")"; fi
fi
[ -x "$JDK/bin/javac" ] || { echo "No JDK found. Install one (sudo apt install openjdk-21-jdk) or set JAVA_HOME."; exit 1; }
export JAVA_HOME="$JDK" PATH="$JDK/bin:$PATH"

VERSION_CODE=11
VERSION_NAME=4.5
TARGET_SDK=36          # Google Play: new apps and updates must target Android 16 from 31 Aug 2026
OUT=build
rm -rf "$OUT"; mkdir -p "$OUT/gen/app/fin/sms" "$OUT/classes" "$OUT/dex"

MANIFEST=AndroidManifest.xml
if [ "$FLAVOR" = play ]; then
  PLAY_ID="${PLAY_PACKAGE:-$(cat play-package.txt 2>/dev/null || true)}"
  [ -n "$PLAY_ID" ] || { echo "Put the Google Play package id in android/play-package.txt first (it can never change)."; exit 1; }
  BUNDLETOOL="${BUNDLETOOL:-$(ls "$HOME"/.local/share/bundletool/bundletool-all-*.jar 2>/dev/null | sort -V | tail -1)}"
  [ -f "$BUNDLETOOL" ] || { echo "bundletool not found. Put bundletool-all-<version>.jar from github.com/google/bundletool/releases in ~/.local/share/bundletool/"; exit 1; }
  # No laptop sync in the Play build: drop the network permissions, so it can't send anything anywhere.
  MANIFEST="$OUT/AndroidManifest.xml"
  sed -e '/Talk to the laptop/d' -e '/android.permission.INTERNET/d' -e '/android.permission.ACCESS_NETWORK_STATE/d' \
      -e '/usesCleartextTraffic/d' AndroidManifest.xml > "$MANIFEST"
  ! grep -q 'permission\.\(INTERNET\|[A-Z_]*SMS\)' "$MANIFEST" ||{ echo "Play manifest still asks for network or SMS access"; exit 1; }
fi
LAPTOP=$([ "$FLAVOR" = own ] && echo true || echo false)
cat > "$OUT/gen/app/fin/sms/Flavor.java" <<JAVA
package app.fin.sms;

/** Written by build.sh. LAPTOP: whether this build can sync with fin.py on a laptop. */
final class Flavor {
    private Flavor() {}
    static final boolean LAPTOP = $LAPTOP;
}
JAVA

echo "• resources ($FLAVOR)"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$PLATFORM" --manifest "$MANIFEST" \
  --java "$OUT/gen" --min-sdk-version 29 --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" "$OUT/res.zip"

echo "• compile"
javac --release 17 -nowarn -encoding UTF-8 -cp "$PLATFORM" -d "$OUT/classes" \
  $(find src "$OUT/gen" -name '*.java')

echo "• dex"
"$BT/d8" --release --min-api 29 --lib "$PLATFORM" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

if [ "$FLAVOR" = play ]; then
  echo "• bundle"
  "$BT/aapt2" link --proto-format -o "$OUT/proto.apk" -I "$PLATFORM" --manifest "$MANIFEST" \
    --min-sdk-version 29 --target-sdk-version "$TARGET_SDK" --rename-manifest-package "$PLAY_ID" \
    --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" "$OUT/res.zip"
  mkdir -p "$OUT/module/manifest" "$OUT/module/dex"
  (cd "$OUT/module" && unzip -q ../proto.apk && mv AndroidManifest.xml manifest/)
  cp "$OUT/dex/classes.dex" "$OUT/module/dex/"
  (cd "$OUT/module" && zip -q -r ../module.zip .)
  java -jar "$BUNDLETOOL" build-bundle --modules="$OUT/module.zip" --output="$OUT/unsigned.aab"
  # The upload key: Google re-signs for phones (Play App Signing). Keep signing/ safe and private.
  mkdir -p signing
  if [ ! -f signing/upload.keystore ]; then
    echo "• creating your Google Play upload key (one time)"
    head -c 24 /dev/urandom | base64 | tr -d '/+=' > signing/upload-password.txt
    chmod 600 signing/upload-password.txt
    keytool -genkeypair -keystore signing/upload.keystore -alias upload -keyalg RSA -keysize 4096 \
      -validity 36500 -dname "CN=Kharcha upload" -storepass:file signing/upload-password.txt \
      -keypass:file signing/upload-password.txt >/dev/null 2>&1
    chmod 600 signing/upload.keystore
  fi
  jarsigner -sigalg SHA256withRSA -digestalg SHA-256 -keystore signing/upload.keystore \
    -storepass:file signing/upload-password.txt -signedjar Kharcha-play.aab "$OUT/unsigned.aab" upload >/dev/null
  jarsigner -verify Kharcha-play.aab >/dev/null
  echo "✓ Built $(pwd)/Kharcha-play.aab ($(du -h Kharcha-play.aab | cut -f1)) for $PLAY_ID, version $VERSION_NAME ($VERSION_CODE)"
  exit 0
fi

echo "• package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# Your own signing key, made once. Keep the signing/ folder: updates must use the same key.
mkdir -p signing
if [ ! -f signing/fin.keystore ]; then
  echo "• creating your signing key (one time)"
  head -c 24 /dev/urandom | base64 | tr -d '/+=' > signing/password.txt
  chmod 600 signing/password.txt
  keytool -genkeypair -keystore signing/fin.keystore -alias fin -keyalg RSA -keysize 3072 \
    -validity 36500 -dname "CN=Kharcha" -storepass:file signing/password.txt \
    -keypass:file signing/password.txt >/dev/null 2>&1
  chmod 600 signing/fin.keystore
fi
"$BT/apksigner" sign --ks signing/fin.keystore --ks-key-alias fin \
  --ks-pass file:signing/password.txt \
  --out Kharcha.apk "$OUT/aligned.apk"
"$BT/apksigner" verify Kharcha.apk
echo "✓ Built $(pwd)/Kharcha.apk ($(du -h Kharcha.apk | cut -f1))"

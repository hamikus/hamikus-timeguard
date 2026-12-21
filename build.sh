#!/usr/bin/env bash
set -euo pipefail

export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk}"
export PATH="$JAVA_HOME/bin:/opt/homebrew/bin:/opt/homebrew/sbin:$PATH"

DIR="$(cd "$(dirname "$0")" && pwd)"
BT="${ANDROID_BUILD_TOOLS:-/opt/homebrew/share/android-commandlinetools/build-tools/34.0.0}"
PLATFORM="${ANDROID_PLATFORM_JAR:-/opt/homebrew/share/android-commandlinetools/platforms/android-34/android.jar}"
OUT="$DIR/build"

# Store signing keystore OUTSIDE the repository directory so it is never committed to GitHub.
DEFAULT_KS="$HOME/.config/hamikus/timeguard-signing.keystore"
if [ ! -f "$DEFAULT_KS" ]; then
  DEFAULT_KS="$HOME/.android/timeguard-local.keystore"
fi
KS="${KEYSTORE_PATH:-$DEFAULT_KS}"
KS_PASS="${KEYSTORE_PASS:-android}"
KS_ALIAS="${KEYSTORE_ALIAS:-timeguard}"

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$(dirname "$KS")"

# 1. Compile Java sources (target 1.8 for Android 9 / API 28 compatibility, -g:none strips local debug paths)
javac -g:none -source 1.8 -target 1.8 -bootclasspath "$PLATFORM" -cp "$PLATFORM" -d "$OUT/classes" \
  "$DIR"/src/ru/hamikus/timeguard/*.java

# 2. Dex with d8
(cd "$OUT/classes" && "$BT/d8" --release --min-api 26 --lib "$PLATFORM" --output "$OUT/dex" ru/hamikus/timeguard/*.class)

# 3. Package manifest + resources with aapt2
"$BT/aapt2" compile --dir "$DIR/res" -o "$OUT/res.zip"
"$BT/aapt2" link \
  -o "$OUT/unsigned.apk" \
  --manifest "$DIR/AndroidManifest.xml" \
  -I "$PLATFORM" \
  --min-sdk-version 26 \
  --target-sdk-version 28 \
  --version-code 4 \
  --version-name 1.0.3 \
  "$OUT/res.zip"

# 4. Add classes.dex to APK
(cd "$OUT/dex" && zip -q -u "$OUT/unsigned.apk" classes.dex)

# 5. Zipalign
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# 6. Keystore & sign (v1 + v2)
if [ ! -f "$KS" ]; then
  keytool -genkeypair -v -keystore "$KS" -storepass "$KS_PASS" -alias "$KS_ALIAS" \
    -keypass "$KS_PASS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=HamiKus TimeGuard,O=HamiKus,C=RU" >/dev/null 2>&1
  chmod 600 "$KS"
fi

"$BT/apksigner" sign --ks "$KS" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v4-signing-enabled false \
  --out "$DIR/HamikusTimeGuard.apk" "$OUT/aligned.apk"

# Clean intermediate build directory so repo folder stays clean
rm -rf "$OUT"

"$BT/apksigner" verify "$DIR/HamikusTimeGuard.apk"
shasum -a 256 "$DIR/HamikusTimeGuard.apk"
ls -lh "$DIR/HamikusTimeGuard.apk"

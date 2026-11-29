#!/usr/bin/env bash
# Replaces scripts/fetch-patch-files.sh.
#
# The old script downloaded topjohnwu's official, prebuilt Magisk release and used it
# unmodified. This script instead BUILDS Magisk from its own source with two values
# changed, so that after a device is patched and rebooted, THIS app (Root Index) is the
# one magiskd trusts as the manager -- not a separate "Magisk" app:
#
#   - native/src/include/consts.rs: APP_PACKAGE_NAME -> com.rootindex.app
#   - the signing certificate magiskd checks (TRUSTED_CERT) -> Root Index's own
#     debug.keystore certificate (build.py bakes this in automatically from the
#     keyStore/keyAlias/keyPass given in config.prop below)
#
# HOW THE TWO HALVES FIT TOGETHER:
# This script produces the native half (magiskinit/magisk/magiskboot/init-ld) with the
# new identity baked in. The app half is the Superuser screen (ui/SuperuserScreen.kt and
# data/su/SuPolicies.kt). Since Magisk v31.1 there is no "allow this app?" pop-up: the
# daemon only answers apps that were allowed ahead of time, and it always answers its
# manager (the app with the baked-in package name and signing certificate). So on a
# patched phone Root Index gets root by itself, and uses it to switch other apps on.
# Neither half has been tested on a real phone yet. Do not flash this to a phone you
# care about until that has been done on a spare one.
#
# Needs: JDK 17+, Python 3, and whatever build.py's own "ndk" step needs (internet
# access to fetch the NDK -- this runs fine in GitHub Actions; it will NOT run inside a
# sandboxed CI-less environment with no outbound network).
set -euo pipefail

MAGISK_REF="v31.1" # pin a tag so a future Magisk change can't silently alter this build
PACKAGE_NAME="com.rootindex.app" # must match app/build.gradle.kts applicationId

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ASSETS="$ROOT/app/src/main/assets/patch"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
KEYSTORE="$ROOT/app/debug.keystore"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "== Cloning Magisk $MAGISK_REF =="
git clone --depth 1 --branch "$MAGISK_REF" https://github.com/topjohnwu/Magisk "$TMP/magisk"
cd "$TMP/magisk"

echo "== Rebranding consts.rs =="
CONSTS="native/src/include/consts.rs"
grep -q 'com\.topjohnwu\.magisk' "$CONSTS"
sed -i "s/com\\.topjohnwu\\.magisk/$PACKAGE_NAME/" "$CONSTS"
grep -q "$PACKAGE_NAME" "$CONSTS"

echo "== Writing config.prop (signs with Root Index's own debug.keystore) =="
cat > config.prop <<EOF
abiList=arm64-v8a
keyStore=$KEYSTORE
keyStorePass=android
keyAlias=androiddebugkey
keyPass=android
EOF

echo "== Setting up the Magisk NDK (downloads it; needs real internet, not just GitHub) =="
python3 scripts/env.py ./build.py -v ndk

echo "== Building native binaries, release mode, arm64 only =="
python3 scripts/env.py ./build.py -vr native magisk magiskinit magiskboot

OUT="native/out/arm64-v8a"
test -f "$OUT/magiskinit"
test -f "$OUT/magisk"
test -f "$OUT/magiskboot"
test -f "$OUT/init-ld"

mkdir -p "$ASSETS" "$JNI"

# Executed on the host phone -> must ship as a native library (see BootPatcher.kt).
cp "$OUT/magiskboot" "$JNI/libbootimg.so"

# Never executed on the host; only written into the TARGET's patched image.
cp "$OUT/magiskinit" "$ASSETS/magiskinit"
cp "$OUT/magisk"     "$ASSETS/magisk"
cp "$OUT/init-ld"    "$ASSETS/init-ld"

cp scripts/boot_patch.sh     "$ASSETS/boot_patch.sh"
cp scripts/util_functions.sh "$ASSETS/util_functions.sh"

echo "== Done. Built from our own source, not the official release. =="
echo "Package baked into these binaries as the trusted manager: $PACKAGE_NAME"
echo "No separate manager app was produced. Root Index itself is the manager; it picks"
echo "which apps may use root in Settings > Superuser (see NOTICE.md)."

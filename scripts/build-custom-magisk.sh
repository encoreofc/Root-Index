#!/usr/bin/env bash
# Replaces scripts/fetch-patch-files.sh.
#
# The old script downloaded topjohnwu's official, prebuilt Magisk release and used it
# unmodified. This script instead BUILDS Magisk from its own source with two values
# changed, so that after a device is patched and rebooted, THIS app (HermesSU) is the
# one magiskd trusts as the manager -- not a separate "Magisk" app:
#
#   - native/src/include/consts.rs: APP_PACKAGE_NAME -> com.hermessu.app
#   - the signing certificate magiskd checks (TRUSTED_CERT) -> the certificate of the key chosen
#     by scripts/signing-env.sh (build.py bakes it in automatically from the
#     keyStore/keyAlias/keyPass given in config.prop below). A real build uses the PRIVATE release
#     key (HERMESSU_MODE=release); without it this is a DEV build signed with the public debug key.
#
# HOW THE TWO HALVES FIT TOGETHER:
# This script produces the native half (magiskinit/magisk/magiskboot/init-ld) with the
# new identity baked in. The app half is the Superuser screen (ui/SuperuserScreen.kt and
# data/su/SuPolicies.kt). Since Magisk v31.1 there is no "allow this app?" pop-up: the
# daemon only answers apps that were allowed ahead of time, and it always answers its
# manager (the app with the baked-in package name and signing certificate). So on a
# patched phone HermesSU gets root by itself, and uses it to switch other apps on.
# Neither half has been tested on a real phone yet. Do not flash this to a phone you
# care about until that has been done on a spare one.
#
# Needs: JDK 17+, Python 3, and whatever build.py's own "ndk" step needs (internet
# access to fetch the NDK -- this runs fine in GitHub Actions; it will NOT run inside a
# sandboxed CI-less environment with no outbound network).
set -euo pipefail

MAGISK_REF="v31.1" # pin a tag so a future Magisk change can't silently alter this build
PACKAGE_NAME="com.hermessu.app" # must match app/build.gradle.kts applicationId
# The daemon reports this name. data/su/MagiskSetup.kt looks for the "-hermessu" ending before it
# touches /data/adb/magisk, so it never overwrites another root solution's files.
VERSION_NAME="31.1-hermessu"
VERSION_CODE=31100 # must match magisk.versionCode in Magisk's own app/gradle.properties

# The same busybox build Magisk's own app bundles (app/build-logic/.../Setup.kt in MAGISK_REF).
BUSYBOX_URL="https://github.com/topjohnwu/magisk-files/releases/download/files/busybox-1.36.1.1.zip"
BUSYBOX_SHA256="b4d0551feabaf314e53c79316c980e8f66432e9fb91a69dbbf10a93564b40951"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ASSETS="$ROOT/app/src/main/assets/patch"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
# Picks the signing key (release or dev) and prints a warning for a dev build.
# shellcheck source=signing-env.sh
source "$ROOT/scripts/signing-env.sh"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "== Cloning Magisk $MAGISK_REF =="
git clone --depth 1 --branch "$MAGISK_REF" https://github.com/topjohnwu/Magisk "$TMP/magisk"
cd "$TMP/magisk"

# Magisk keeps parts of itself (cxx-rs, libcxx, selinux, ...) as git submodules. A plain clone
# leaves them empty and the native build then fails, so fetch them too.
echo "== Fetching Magisk's submodules =="
git submodule update --init --recursive --depth 1 || git submodule update --init --recursive
test -f native/src/external/cxx-rs/Cargo.toml

echo "== Rebranding consts.rs =="
CONSTS="native/src/include/consts.rs"
grep -q 'com\.topjohnwu\.magisk' "$CONSTS"
sed -i "s/com\\.topjohnwu\\.magisk/$PACKAGE_NAME/" "$CONSTS"
grep -q "$PACKAGE_NAME" "$CONSTS"

echo "== Writing config.prop (signing mode: $SIGNING_MODE) =="
grep -qx "magisk.versionCode=$VERSION_CODE" app/gradle.properties
# config.prop holds the key password. It lives only in the temporary clone, which the trap deletes.
umask 077
cat > config.prop <<EOF
version=$VERSION_NAME
abiList=arm64-v8a
keyStore=$KEYSTORE
keyStorePass=$KS_PASS
keyAlias=$KEY_ALIAS
keyPass=$KEY_PASS
EOF
umask 022

# build.py puts Magisk's own NDK under $ANDROID_HOME/ndk/magisk. The runner's SDK folder is
# not always writable, so fall back to a fresh folder of our own when it is not.
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] || ! mkdir -p "$SDK/ndk" 2>/dev/null || [ ! -w "$SDK/ndk" ]; then
  SDK="$TMP/android-sdk"
  mkdir -p "$SDK"
fi
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK"
echo "Using SDK folder: $SDK"

# Run Magisk's own build script directly, the same way Magisk's own CI does.
bp() { python3 build.py "$@"; }

echo "== Setting up the Magisk NDK (downloads it; needs real internet, not just GitHub) =="
if ! bp -v ndk; then
  echo "!! NDK setup failed. Details to help find out why:"
  echo "--- SDK folder"; ls -la "$SDK" "$SDK/ndk" 2>&1 | head -20
  echo "--- build.py help"; bp -h 2>&1 | head -30
  echo "--- where build.py checks the NDK"; grep -n -B12 -A3 "Unmatched NDK" build.py | head -60
  echo "--- scripts/"; ls scripts
  exit 1
fi

echo "== Building native binaries, release mode, arm64 only =="
if ! bp -vr native magisk magiskinit magiskboot magiskpolicy; then
  echo "!! Native build failed. Details to help find out why:"
  echo "--- native action help"; bp native -h 2>&1 | head -30
  echo "--- config.prop (passwords hidden)"; sed 's/Pass=.*/Pass=***/' config.prop
  echo "--- native/out"; find native/out -maxdepth 3 2>&1 | head -40
  exit 1
fi

echo "--- files that were built"
find native/out -maxdepth 2 2>&1 | head -40

# Remember what this daemon will demand of the manager APK; the workflow checks the APK against it.
python3 "$ROOT/scripts/apk_trust.py" export native/out/generated/flags.rs "$ROOT/build/magisk-trust"

OUT="native/out/arm64-v8a"
# init-ld is built as a shared library, so on disk it is called libinit-ld.so.
for f in magiskinit magisk magiskboot magiskpolicy libinit-ld.so; do
  if [ ! -f "$OUT/$f" ]; then
    echo "!! The build did not produce $OUT/$f"
    exit 1
  fi
done

mkdir -p "$ASSETS" "$JNI"

# Executed on the host phone -> must ship as a native library (see BootPatcher.kt).
cp "$OUT/magiskboot" "$JNI/libbootimg.so"

# Never executed on the host; only written into the TARGET's patched image.
cp "$OUT/magiskinit" "$ASSETS/magiskinit"
cp "$OUT/magisk"     "$ASSETS/magisk"
cp "$OUT/libinit-ld.so" "$ASSETS/init-ld"

cp scripts/boot_patch.sh     "$ASSETS/boot_patch.sh"
cp scripts/util_functions.sh "$ASSETS/util_functions.sh"
# Magisk's own app build fills this line in; modules read these two values when they are installed.
grep -qx '#MAGISK_VERSION_STUB' "$ASSETS/util_functions.sh"
sed -i "s/^#MAGISK_VERSION_STUB$/MAGISK_VER='$VERSION_NAME'\\nMAGISK_VER_CODE=$VERSION_CODE/" "$ASSETS/util_functions.sh"
grep -qx "MAGISK_VER_CODE=$VERSION_CODE" "$ASSETS/util_functions.sh"

# Only used by "Finish setup" on an already rooted phone (data/su/MagiskSetup.kt).
cp "$OUT/magiskpolicy" "$ASSETS/magiskpolicy"
echo "== Fetching busybox =="
curl -fsSL --retry 3 -o "$TMP/busybox.zip" "$BUSYBOX_URL"
echo "$BUSYBOX_SHA256  $TMP/busybox.zip" | sha256sum -c -
unzip -p "$TMP/busybox.zip" arm64-v8a/libbusybox.so > "$ASSETS/busybox"
test -s "$ASSETS/busybox"

echo "== Done. Built from our own source, not the official release. =="
echo "Package baked into these binaries as the trusted manager: $PACKAGE_NAME"
echo "Signing mode of these binaries: $SIGNING_MODE"
echo "No separate manager app was produced. HermesSU itself is the manager; it picks"
echo "which apps may use root in Settings > Superuser (see NOTICE.md)."

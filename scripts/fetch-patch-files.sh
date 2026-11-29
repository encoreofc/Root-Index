#!/usr/bin/env bash
# Fetches the pinned third-party patch files at build time (see NOTICE.md).
set -euo pipefail

VERSION="v31.1"
SHA256="89cefac0a318afa39fb3880c45c87b036c05bc1ebf02a7a715b7f8d7c26ac6e7"
URL="https://github.com/topjohnwu/Magisk/releases/download/$VERSION/Magisk-$VERSION.apk"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ASSETS="$ROOT/app/src/main/assets/patch"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

curl -fsSL --retry 3 -o "$TMP/source.apk" "$URL"
echo "$SHA256  $TMP/source.apk" | sha256sum -c -

mkdir -p "$ASSETS" "$JNI"

# extract <path inside the APK> <destination>
extract() {
  unzip -p "$TMP/source.apk" "$1" > "$2"
  [ -s "$2" ] || { echo "Missing or empty: $1" >&2; exit 1; }
}

# Executed on the host phone, so it must be packaged as a native library.
extract lib/arm64-v8a/libmagiskboot.so "$JNI/libbootimg.so"

# Never executed on the host: these are only written into the target's image.
extract lib/arm64-v8a/libmagiskinit.so "$ASSETS/magiskinit"
extract lib/arm64-v8a/libmagisk.so     "$ASSETS/magisk"
extract lib/arm64-v8a/libinit-ld.so    "$ASSETS/init-ld"

extract assets/boot_patch.sh      "$ASSETS/boot_patch.sh"
extract assets/util_functions.sh  "$ASSETS/util_functions.sh"

# The matching manager app, bundled unmodified so it can be installed on the target phone.
cp "$TMP/source.apk" "$ASSETS/manager.apk"

echo "Patch files ready ($VERSION)."

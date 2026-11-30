#!/usr/bin/env bash
# Chooses the signing key for a build. Meant to be SOURCED (not run):
#
#   ROOT=/path/to/repo source scripts/signing-env.sh
#
# It sets KEYSTORE, KS_PASS, KEY_ALIAS, KEY_PASS and SIGNING_MODE ("release" or "dev").
#
# WHY THIS EXISTS
# The root daemon baked into a patched phone trusts exactly ONE certificate as its manager.
# If that certificate comes from a key that is public (app/debug.keystore is committed, its
# password is "android"), anyone can build an app with the same package name and the same key
# and be treated as the manager: blanket root on every phone patched with that build.
# So a build meant for real use must be signed with a private release key.
#
#   HERMESSU_MODE=release   needs HERMESSU_KEYSTORE, HERMESSU_KEYSTORE_PASS,
#                            HERMESSU_KEY_ALIAS, HERMESSU_KEY_PASS (private key; refuses the public one)
#   anything else (default)  dev build: signed with the PUBLIC debug key, for testing only
#
# Passwords must use only letters and digits (scripts/make-release-key.sh generates such a password).

# Sourced on purpose: a failure here must stop the build that sourced this file.
_signing_fail() {
  echo "!! $*" >&2
  exit 1
}

: "${ROOT:?signing-env.sh needs ROOT (the repository folder)}"
DEBUG_KEYSTORE="$ROOT/app/debug.keystore"

SIGNING_MODE="${HERMESSU_MODE:-dev}"

if [ "$SIGNING_MODE" = "release" ]; then
  KEYSTORE="${HERMESSU_KEYSTORE:-}"
  KS_PASS="${HERMESSU_KEYSTORE_PASS:-}"
  KEY_ALIAS="${HERMESSU_KEY_ALIAS:-}"
  KEY_PASS="${HERMESSU_KEY_PASS:-}"
  [ -n "$KEYSTORE" ]  || _signing_fail "release build: HERMESSU_KEYSTORE is not set"
  [ -n "$KS_PASS" ]   || _signing_fail "release build: HERMESSU_KEYSTORE_PASS is not set"
  [ -n "$KEY_ALIAS" ] || _signing_fail "release build: HERMESSU_KEY_ALIAS is not set"
  [ -n "$KEY_PASS" ]  || _signing_fail "release build: HERMESSU_KEY_PASS is not set"
  [ -f "$KEYSTORE" ]  || _signing_fail "release build: keystore file not found: $KEYSTORE"
  if cmp -s "$KEYSTORE" "$DEBUG_KEYSTORE"; then
    _signing_fail "release build refuses the public debug keystore"
  fi
  case "$KS_PASS$KEY_PASS$KEY_ALIAS" in
    *[!A-Za-z0-9._-]*) _signing_fail "release build: alias and passwords may use only letters, digits, '.', '_' and '-'" ;;
  esac
  # Magisk's build runs from another folder, so the path must be absolute.
  KEYSTORE="$(cd "$(dirname "$KEYSTORE")" && pwd)/$(basename "$KEYSTORE")"
  echo "== Signing mode: RELEASE (private key, alias $KEY_ALIAS) =="
else
  SIGNING_MODE="dev"
  KEYSTORE="$DEBUG_KEYSTORE"
  KS_PASS="android"
  KEY_ALIAS="androiddebugkey"
  KEY_PASS="android"
  echo "###################################################################"
  echo "# DEV build: signed with the PUBLIC debug key (password: android). #"
  echo "# Anyone can sign an app this build's daemon will trust as manager. #"
  echo "# Use only on a spare test phone. Never publish this build.        #"
  echo "###################################################################"
fi
export SIGNING_MODE KEYSTORE KS_PASS KEY_ALIAS KEY_PASS

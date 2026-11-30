#!/usr/bin/env bash
# একবারই চালাবে: HermesSU-এর নিজস্ব গোপন (private) release key বানায়।
#
# কেন: patch করা ফোনের root daemon শুধু এই key-র সার্টিফিকেটকে manager মানে। key গোপন না হলে
# যে কেউ একই package name + key দিয়ে অ্যাপ বানিয়ে ওই ফোনে root পেয়ে যেতে পারে।
#
# Termux-এ আগে: pkg install openjdk-17
# চালাও:        bash scripts/make-release-key.sh
#
# ❗ এই key repo-র ভেতরে রাখবে না, GitHub-এ push করবে না। হারিয়ে ফেললে নতুন key বানাতে হবে
#    এবং আগে patch করা সব ফোন আবার patch করতে হবে (পুরোনো key ফেরানো যায় না)।
set -euo pipefail

if ! command -v keytool >/dev/null 2>&1; then
  echo "keytool নেই। Termux-এ চালাও:  pkg install openjdk-17" >&2
  exit 1
fi

OUT="${1:-$HOME/hermessu-release-key}"
ALIAS="hermessu-release"
STORE="$OUT/hermessu-release.p12"
SECRETS="$OUT/github-secrets.txt"

# repo-র ভেতরে key রাখা নিষেধ (ভুল করে commit হয়ে যাবে)
mkdir -p "$OUT"
if git -C "$OUT" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "!! $OUT একটা git repo-র ভেতরে। repo-র বাইরের ফোল্ডার দাও, যেমন: bash $0 \$HOME/hermessu-release-key" >&2
  exit 1
fi
if [ -e "$STORE" ]; then
  echo "!! $STORE আগে থেকেই আছে। পুরোনো key মুছে ফেলার আগে ভাবো: সেটা হারালে সব ফোন আবার patch করতে হবে।" >&2
  exit 1
fi
chmod 700 "$OUT"
umask 077

# শুধু অক্ষর-সংখ্যার পাসওয়ার্ড: build script আর config.prop এতে ঝামেলা করে না
PASS="$(head -c 8192 /dev/urandom | LC_ALL=C tr -dc 'A-Za-z0-9' | head -c 32)"
if [ "${#PASS}" -ne 32 ]; then
  echo "!! পাসওয়ার্ড বানানো যায়নি" >&2
  exit 1
fi

echo "key বানানো হচ্ছে (RSA 4096, কয়েক সেকেন্ড লাগে)..."
keytool -genkeypair \
  -storetype PKCS12 -keystore "$STORE" \
  -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 36500 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=HermesSU release key, O=HermesSU" >/dev/null

# যাচাই: পাসওয়ার্ড দিয়ে খুলছে কিনা
keytool -list -keystore "$STORE" -storepass "$PASS" -alias "$ALIAS" >/dev/null

B64="$(base64 < "$STORE" | tr -d '\n')"
{
  echo "GitHub repo → Settings → Secrets and variables → Actions → New repository secret"
  echo "এই তিনটা secret বানাও (নাম হুবহু এভাবে):"
  echo
  echo "RELEASE_KEY_ALIAS"
  echo "$ALIAS"
  echo
  echo "RELEASE_KEY_PASSWORD"
  echo "$PASS"
  echo
  echo "RELEASE_KEYSTORE_B64"
  echo "$B64"
} > "$SECRETS"
chmod 600 "$STORE" "$SECRETS"

echo
echo "তৈরি হয়েছে:"
echo "  key ফাইল      : $STORE"
echo "  secret-এর তালিকা: $SECRETS   (এখান থেকে কপি করে GitHub-এ বসাও)"
echo
echo "সার্টিফিকেট fingerprint (এটা কোথাও লিখে রাখো; পরে APK মিলিয়ে দেখা যাবে):"
keytool -list -keystore "$STORE" -storepass "$PASS" -alias "$ALIAS" | grep -i "SHA-256" || true
echo
echo "এরপর:"
echo "  1. $SECRETS থেকে তিনটা secret GitHub-এ বসাও।"
echo "  2. $STORE আর $SECRETS দুটোরই কপি অফলাইনে (পাসওয়ার্ড ম্যানেজার বা আলাদা জায়গায়) রাখো। হারালে আর ফেরত আসবে না।"

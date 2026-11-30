#!/usr/bin/env python3
"""Makes sure the root daemon will accept the HermesSU APK as its manager.

Magisk v31.1 (native/src/core/package.rs) accepts a manager APK only when BOTH are true:
  1. the APK's zip comment has a line `versionCode=N`, with N at least the daemon's own version code;
  2. the first certificate in the APK's v2 signature block equals the one compiled into the daemon.
If either fails, a release-build daemon UNINSTALLS the app. A normal Gradle build has no such comment.

  apk_trust.py export <flags.rs> <dir>   save what the freshly built daemon expects
  apk_trust.py stamp  <apk> <dir>        write the zip comment (the APK must be signed again after this)
  apk_trust.py check  <apk> <dir>        repeat the daemon's two tests on the finished APK
  apk_trust.py forbid-public <apk> <dir> fail if the APK or the daemon trusts the PUBLIC debug key

A manager certificate that comes from a public key lets anyone build an app the daemon trusts as its
manager (blanket root). Real builds must therefore be signed with a private release key.
"""
import hashlib
import re
import struct
import sys
from pathlib import Path

EOCD_MAGIC = b"PK\x05\x06"
EOCD_SIZE = 22
SIG_BLOCK_MAGIC = b"APK Sig Block 42"
V2_ID = 0x7109871A

# SHA-256 of the certificate in app/debug.keystore (password "android"), which is committed to the repository.
# Anyone can sign with it, so a release must never trust it.
PUBLIC_CERT_SHA256 = {
    "0dc9c95f7aa3c8d9902b78ade5fad3841adc520dd0b4d94278a8ef5431800ead",
}


class Problem(Exception):
    pass


def find_eocd(data: bytes) -> int:
    """Offset of the zip's end record, searched from the end the same way the daemon does it."""
    for comment_len in range(0x10000):
        at = len(data) - EOCD_SIZE - comment_len
        if at < 0:
            break
        if data[at:at + 4] == EOCD_MAGIC and struct.unpack_from("<H", data, at + 20)[0] == comment_len:
            return at
    raise Problem("not a zip file: no end record found")


def comment_version(data: bytes) -> int:
    at = find_eocd(data)
    for line in data[at + EOCD_SIZE:].decode("utf-8", "replace").splitlines():
        key, sep, value = line.partition("=")
        if sep and key.strip() == "versionCode" and value.strip().isdigit():
            return int(value.strip())
    return 0


def v2_certificate(data: bytes) -> bytes:
    eocd = find_eocd(data)
    central_dir = struct.unpack_from("<I", data, eocd + 16)[0]
    if central_dir < 32 or data[central_dir - 16:central_dir] != SIG_BLOCK_MAGIC:
        raise Problem("the APK has no v2/v3 signing block")
    size = struct.unpack_from("<Q", data, central_dir - 24)[0]
    start = central_dir - size - 8
    if start < 0 or struct.unpack_from("<Q", data, start)[0] != size:
        raise Problem("the APK signing block is damaged")
    at = start + 8
    while at + 12 <= central_dir - 24:
        length, block_id = struct.unpack_from("<QI", data, at)
        if block_id == V2_ID:
            p = at + 12 + 12  # signers length, first signer length, signed data length
            digests = struct.unpack_from("<I", data, p)[0]
            p += 4 + digests + 4  # digests, then certificates length
            cert_len = struct.unpack_from("<I", data, p)[0]
            return data[p + 4:p + 4 + cert_len]
        at += 8 + length
    raise Problem("the APK has no v2 signature (the daemon reads only v2)")


def export(flags_rs: Path, out: Path) -> None:
    text = flags_rs.read_text(encoding="utf-8")
    version = re.search(r"MAGISK_VER_CODE: i32 = (\d+);", text)
    cert = re.search(r"TRUSTED_CERT: &\[u8\] = &\[([^\]]*)\];", text)
    if not version or not cert:
        raise Problem(f"{flags_rs} does not look as expected")
    cert_bytes = bytes(int(x, 16) for x in cert.group(1).split(",") if x.strip())
    if not cert_bytes:
        # build.py silently leaves this empty if keytool fails, and the daemon then trusts ANY signer.
        raise Problem("no certificate was compiled into the daemon; check the keystore settings")
    out.mkdir(parents=True, exist_ok=True)
    (out / "version-code").write_text(version.group(1) + "\n", encoding="ascii")
    (out / "trusted-cert.der").write_bytes(cert_bytes)
    print(f"Daemon expects version code >= {version.group(1)} and a {len(cert_bytes)}-byte certificate")


def expected_version(info: Path) -> int:
    return int((info / "version-code").read_text(encoding="ascii").strip())


def stamp(apk: Path, info: Path) -> None:
    data = apk.read_bytes()
    comment = f"versionCode={expected_version(info)}\n".encode("ascii")
    at = find_eocd(data)
    apk.write_bytes(data[:at + 20] + struct.pack("<H", len(comment)) + comment)
    print(f"Wrote the version comment into {apk.name}; it must now be signed again")


def check(apk: Path, info: Path) -> None:
    data = apk.read_bytes()
    need = expected_version(info)
    have = comment_version(data)
    if have < need:
        raise Problem(f"zip comment says versionCode={have}, the daemon needs at least {need}")
    if v2_certificate(data) != (info / "trusted-cert.der").read_bytes():
        raise Problem("the APK is signed with a different certificate than the daemon trusts")
    print(f"OK: the daemon will accept {apk.name} (versionCode={have}, certificate matches)")


def forbid_public(apk: Path, info: Path) -> None:
    """Release guard: neither the finished APK nor the daemon may trust a publicly known certificate."""
    for label, cert in (
        ("the APK is signed with", v2_certificate(apk.read_bytes())),
        ("the daemon trusts", (info / "trusted-cert.der").read_bytes()),
    ):
        digest = hashlib.sha256(cert).hexdigest()
        if digest in PUBLIC_CERT_SHA256:
            raise Problem(f"{label} the PUBLIC debug certificate ({digest[:16]}...); a release needs a private key")
    print(f"OK: {apk.name} and the daemon use a private certificate")


def main(argv: list) -> int:
    actions = {"export": export, "stamp": stamp, "check": check, "forbid-public": forbid_public}
    if len(argv) != 3 or argv[0] not in actions:
        print(__doc__, file=sys.stderr)
        return 2
    try:
        actions[argv[0]](Path(argv[1]), Path(argv[2]))
    except (Problem, OSError, ValueError, struct.error) as e:
        print(f"!! {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

#!/usr/bin/env python3
"""Self-test for apk_trust.py. No Android SDK needed: it builds tiny fake APKs that have a zip
structure plus a v2 signing block, which is all apk_trust.py reads. Run: python3 scripts/test_apk_trust.py
"""
import hashlib
import struct
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import apk_trust as at  # noqa: E402


def fake_apk(path: Path, cert: bytes, comment: bytes = b"") -> None:
    """A zip with a v2 signing block (holding `cert`) placed right before the central directory."""
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("classes.dex", b"dex")
        z.comment = comment
    data = path.read_bytes()
    eocd = at.find_eocd(data)
    central_dir = struct.unpack_from("<I", data, eocd + 16)[0]

    digests = b"\x00" * 8
    v2 = (
        struct.pack("<III", 0, 0, 0)          # signers / signer / signed-data lengths (not read)
        + struct.pack("<I", len(digests)) + digests
        + struct.pack("<I", 0)                # certificates length (not read)
        + struct.pack("<I", len(cert)) + cert
    )
    pair = struct.pack("<QI", 4 + len(v2), at.V2_ID) + v2
    size = len(pair) + 8 + len(at.SIG_BLOCK_MAGIC)
    block = struct.pack("<Q", size) + pair + struct.pack("<Q", size) + at.SIG_BLOCK_MAGIC

    out = bytearray(data[:central_dir] + block + data[central_dir:])
    new_eocd = eocd + len(block)
    struct.pack_into("<I", out, new_eocd + 16, central_dir + len(block))
    path.write_bytes(bytes(out))


class TrustTests(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.info = self.tmp / "info"
        self.info.mkdir()
        (self.info / "version-code").write_text("31100\n", encoding="ascii")
        self.cert = b"private-certificate-bytes"
        (self.info / "trusted-cert.der").write_bytes(self.cert)
        self.apk = self.tmp / "app.apk"

    def test_reads_certificate_from_v2_block(self):
        fake_apk(self.apk, self.cert)
        self.assertEqual(at.v2_certificate(self.apk.read_bytes()), self.cert)

    def test_stamp_then_check_passes(self):
        fake_apk(self.apk, self.cert)
        with self.assertRaises(at.Problem):          # no comment yet
            at.check(self.apk, self.info)
        at.stamp(self.apk, self.info)
        # stamping rewrites the zip end record; the signing block must still be found
        at.check(self.apk, self.info)

    def test_check_fails_for_other_certificate(self):
        fake_apk(self.apk, b"some-other-certificate", comment=b"versionCode=31100\n")
        with self.assertRaises(at.Problem):
            at.check(self.apk, self.info)

    def test_check_fails_for_old_version_comment(self):
        fake_apk(self.apk, self.cert, comment=b"versionCode=31000\n")
        with self.assertRaises(at.Problem):
            at.check(self.apk, self.info)

    def test_forbid_public_accepts_private_certificate(self):
        fake_apk(self.apk, self.cert)
        at.forbid_public(self.apk, self.info)

    def test_forbid_public_rejects_public_apk_certificate(self):
        public = b"pretend-public-debug-certificate"
        old = set(at.PUBLIC_CERT_SHA256)
        at.PUBLIC_CERT_SHA256.add(hashlib.sha256(public).hexdigest())
        try:
            fake_apk(self.apk, public)
            with self.assertRaises(at.Problem):
                at.forbid_public(self.apk, self.info)
        finally:
            at.PUBLIC_CERT_SHA256.clear()
            at.PUBLIC_CERT_SHA256.update(old)

    def test_forbid_public_rejects_public_daemon_certificate(self):
        public = b"pretend-public-debug-certificate-2"
        (self.info / "trusted-cert.der").write_bytes(public)
        old = set(at.PUBLIC_CERT_SHA256)
        at.PUBLIC_CERT_SHA256.add(hashlib.sha256(public).hexdigest())
        try:
            fake_apk(self.apk, self.cert)
            with self.assertRaises(at.Problem):
                at.forbid_public(self.apk, self.info)
        finally:
            at.PUBLIC_CERT_SHA256.clear()
            at.PUBLIC_CERT_SHA256.update(old)

    def test_real_public_fingerprint_is_listed(self):
        self.assertIn("0dc9c95f7aa3c8d9902b78ade5fad3841adc520dd0b4d94278a8ef5431800ead", at.PUBLIC_CERT_SHA256)


if __name__ == "__main__":
    unittest.main(verbosity=2)

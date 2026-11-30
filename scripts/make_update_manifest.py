#!/usr/bin/env python3
"""Write dist/update.json, the file the in-app updater reads from the latest GitHub release.

usage: make_update_manifest.py <apk> <repo owner/name> <tag> [notes-file]

versionCode comes from HERMESSU_VERSION_CODE (the same value Gradle used); versionName from
app/build.gradle.kts. SHA-256 and size come from the APK itself, and the signing certificate
SHA-256 from the <apk-name>.cert-sha256.txt that the workflow writes next to it.
"""
import hashlib, json, os, re, sys


def main(argv):
    if len(argv) < 4:
        sys.exit(__doc__)
    apk, repo, tag = argv[1], argv[2], argv[3]
    notes = open(argv[4], encoding="utf-8").read().strip() if len(argv) > 4 else ""

    code = os.environ.get("HERMESSU_VERSION_CODE", "")
    if not code.isdigit():
        sys.exit("HERMESSU_VERSION_CODE must be a number")

    gradle = open(os.path.join(os.path.dirname(__file__), "..", "app", "build.gradle.kts"), encoding="utf-8").read()
    m = re.search(r'versionName\s*=\s*"([^"]+)"', gradle)
    if not m:
        sys.exit("versionName not found in app/build.gradle.kts")

    data = open(apk, "rb").read()
    cert_file = apk[:-4] + ".cert-sha256.txt"
    cert = re.search(r"(?i)SHA-256 digest:\s*([0-9a-f]{64})", open(cert_file, encoding="utf-8").read())
    if not cert:
        sys.exit("certificate SHA-256 not found in " + cert_file)

    name = os.path.basename(apk)
    manifest = {
        "versionCode": int(code),
        "versionName": m.group(1),
        "apkUrl": f"https://github.com/{repo}/releases/download/{tag}/{name}",
        "sha256": hashlib.sha256(data).hexdigest(),
        "size": len(data),
        "certSha256": cert.group(1).lower(),
        "notes": notes,
    }
    out = os.path.join(os.path.dirname(apk), "update.json")
    with open(out, "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2)
        f.write("\n")
    print(json.dumps(manifest, indent=2))


if __name__ == "__main__":
    main(sys.argv)

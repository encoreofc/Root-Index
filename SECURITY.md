# Security

HermesSU gives other apps root access, so its trust model matters more than most apps'.

## Who is trusted, and why the signing key is critical

On a phone patched by HermesSU, the root daemon (a build of Magisk) answers one app without asking: the
app with the package name `com.hermessu.app` **and** the signing certificate compiled into the daemon.
That app is the manager and can allow or deny every other app.

Whoever holds the private key for that certificate can build an app the daemon will trust. Therefore:

- **Release builds are signed with a private key** that is never committed. In CI it comes from GitHub secrets
  (`RELEASE_KEYSTORE_B64`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`). Create it once with
  `scripts/make-release-key.sh`, outside the repository, and keep an offline backup.
- **Dev builds use the public `app/debug.keystore`** (password `android`). They are named `HermesSU-DEV-INSECURE`,
  show a red warning on the Home screen and carry a `-dev` version suffix. Use them on a spare test phone only.
- CI checks that a release trusts a private certificate, both in the APK and in the daemon
  (`scripts/apk_trust.py forbid-public`), and fails otherwise. Each build also publishes the APK's SHA-256 and the
  signing certificate's SHA-256, so a file can be compared with what the build made.
- Losing the release key means every phone patched with it must be patched again with a new key. A leaked key
  must be treated as a compromise: create a new key, publish a notice, and ask users to re-patch.

## Reporting a vulnerability

Please do **not** open a public issue for a security problem. Use GitHub's "Report a vulnerability"
(Security tab of the repository) so it can be fixed before details are public.

Useful to include: the version (Settings shows it), the phone model and Android version, and the steps.

## Scope notes

- The app talks to other phones only over the USB cable. Its one network use is the self-updater: it reads
  `update.json` from this repo's latest GitHub release and downloads the APK from this repo's release downloads,
  nothing else. An update is installed only if its size, SHA-256 and package match, its versionCode is newer, and it
  is signed with the same key as the running app. A DEV build (public key) never updates itself. There is no
  analytics and no crash reporting.
- `QUERY_ALL_PACKAGES` is needed only to list installed apps in Settings > Superuser, so each can be allowed or denied.
- Known open items are listed in `HANDOFF.md`.

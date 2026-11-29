# Third-party notice

Root Index is distributed under the GNU General Public License v3.0 (see `LICENSE`).

The boot image patching step uses files from **Magisk** by topjohnwu and
contributors, licensed under GPL-3.0.

- Version: v31.1
- Source: https://github.com/topjohnwu/Magisk/tree/v31.1
- Files are fetched unmodified from the official release at build time by
  `scripts/fetch-patch-files.sh` (one native library is renamed when packaged).
- The complete release APK is also bundled, unmodified, as `manager.apk`, so the
  app can install it on the target phone.

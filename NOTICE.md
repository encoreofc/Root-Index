# Third-party notice

HermesSU is distributed under the GNU General Public License v3.0 (see `LICENSE`).

The boot image patching step builds and bundles a **modified derivative of Magisk**
by topjohnwu and contributors, licensed under GPL-3.0 (this project's own license is
also GPL-3.0, so this is compliant).

- Upstream version: v31.1
- Source: https://github.com/topjohnwu/Magisk/tree/v31.1
- Built from source at CI time by `scripts/build-custom-magisk.sh`, with one source
  change from upstream: `native/src/include/consts.rs` has `APP_PACKAGE_NAME` changed
  from `com.topjohnwu.magisk` to `com.hermessu.app`, so that the native daemon trusts
  HermesSU itself as the manager app instead of the official Magisk app. The
  certificate it trusts (`TRUSTED_CERT`) is derived automatically, at build time, from
  the signing key of this project's own build (a private release key for real builds, the public `app/debug.keystore` for dev builds; see `SECURITY.md`) -- not from Magisk's.
- The APK is given a `versionCode` zip comment and signed again after the Gradle build
  (`scripts/apk_trust.py`), because the unchanged upstream daemon requires it of its manager.
- The version name compiled into the daemon is `31.1-hermessu`, and the same two version values are
  written into `util_functions.sh`.
- `busybox` 1.36.1.1 (GPL-2.0), the build published by topjohnwu in `magisk-files` and bundled by
  Magisk's own app, is downloaded at CI time, checked against a pinned SHA-256, and shipped unmodified.
  Source: https://github.com/topjohnwu/ndk-busybox
- One native library is renamed when packaged (`magiskboot` -> `libbootimg.so`), same
  as upstream Magisk itself does, so Android will let it run.
- Unlike upstream, no separate manager app is bundled or installed. HermesSU itself is
  the manager: on a phone patched with these binaries the daemon trusts it by package
  name and signing certificate. Since upstream Magisk v31.1 there is no pop-up asking
  an app for root; access is chosen ahead of time. HermesSU's own Superuser screen
  (Settings > Superuser) does that by running the daemon's own `magisk --sqlite`
  command through `su`, to edit the list of allowed apps. The Superuser screen and its
  helper are new code written for this project, not copied from Magisk.


## SukiSU Nova (manager user interface)

The user interface of HermesSU (everything under `app/src/main/java/com/hermessu/app/manager/`, its
resources, translations and the Theme Store client) is derived from the manager app of **SukiSU Nova**,
a fork of SukiSU-Ultra and KernelSU, licensed under GPL-3.0.

- Source: https://github.com/SukiSU-Nova/SukiSU-Nova
- Changes: package renamed, the kernel JNI layer replaced by `Natives.kt` / `RootEngine.kt` on top of
  this project's own Magisk-based root code, module and superuser back ends mapped to `MagiskModules`
  and `SuPolicies`, upstream self-update disabled, branding removed. Kernel-only features (KPM, SuSFS,
  kernel flashing) are inert here.
- The Theme Store talks to its upstream server; the file format and protocol identifiers are kept
  unchanged for that reason.
- The floating tab bar in `ui/Components.kt` (`BottomNav`, `FloatingNavItem`) follows the same design.
- Other bundled libraries keep their own licenses: miuix, Kyant0/AndroidLiquidGlass (Apache-2.0), libsu,
  Coil, OkHttp, commonmark and others, as listed in `gradle/libs.versions.toml`.
- This project is GPL-3.0 as well, so the licenses are compatible.

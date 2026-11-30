# HermesSU

Unlock the bootloader and root a phone from a second Android phone and a USB cable. No PC, no Termux.

## Status

All seven wizard steps are in place: connect over USB, read the device, unlock the bootloader, get the stock boot image, patch it, flash it, restart and verify root.
**Not yet tested on a real phone.**

### Boot image step

The app first works out which partition needs patching (`init_boot` on phones that have one, otherwise `boot`). It then tries to read that partition straight from the phone with the fastboot `fetch` command. Many bootloaders only allow `fetch` for `vendor_boot`, so when the phone declines, the app asks for the stock image file instead.
Either way the image is checked before it is accepted: Android boot image header, header version, size against the phone's partition, and boot versus init_boot. The Android version and patch level found inside the image are shown so they can be compared with the phone's firmware.

### Patch step

The checked image is patched on the host phone; nothing is written to the target. Both host and target must be arm64. See `NOTICE.md` for the third-party patch files.

### Flash step

Only `boot` / `init_boot` can be written. Right before writing, the app re-checks the lock state, the active slot, the partition size and the file's hash. The stock image can be written back from the same screen: keep a saved copy of it. If the app was closed, pick that copy again in the Boot image step.

#### Optional: verified boot (vbmeta)

Some phones only start with a modified boot image once verified boot is switched off in their `vbmeta` partition. Below the flash buttons, choose the `vbmeta.img` from the phone's own firmware. "Turn verification off" writes a copy with the same two flag bits that `fastboot --disable-verity --disable-verification flash vbmeta` sets (flags field at byte 120 of the header); nothing else in the image changes. "Put the stock vbmeta back" writes the file you chose, unchanged. The phone may erase its data on the next start. Only needed if the phone does not start with the patched image.

### Reboot & verify step

On the started target phone:

1. Turn on Developer options and USB debugging, connect the cable and allow debugging.
2. Press "Install the root manager app". This installs HermesSU itself on the target phone: the patched boot image trusts exactly this package name and signing key, so HermesSU is the root manager there. No separate manager app is used.
3. Open HermesSU on the target phone, go to Settings, then Superuser, and switch on Shell.
4. On the host, press "Check root".

Per-app Allow/Deny is handled in Superuser on the target phone. On a freshly patched phone press "Finish setup" there once and restart.

### Console

Read and restart commands for both fastboot mode and a started phone, as buttons, plus a raw log of what went over the cable. Serial numbers and unlock tokens are hidden in the log. Locking, erasing and formatting are left out on purpose.

## Build

The patch files are not committed. Build them before a local build with `bash scripts/build-custom-magisk.sh` (CI does this for you).

1. Push everything to the `main` branch of the GitHub repo.
2. Actions tab -> "Build APK" -> download the `HermesSU-debug` artifact.

Local build: `gradle assembleDebug` (Gradle 8.10+, JDK 17).

### Signing: release build vs dev build

The root daemon on a patched phone trusts exactly one signing certificate as its manager. If that key were public, anyone could sign an app that the daemon trusts. So there are two kinds of build:

- **Release** (`HermesSU-release`): signed with a **private** key. In CI this needs three repository secrets (`RELEASE_KEYSTORE_B64`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`); create the key once with `bash scripts/make-release-key.sh`.
- **Dev** (`HermesSU-DEV-INSECURE`): signed with the public `app/debug.keystore` (password `android`). It is built automatically when the secrets are missing (forks, local builds). The app shows a red warning on Home. Spare test phone only.

A phone patched by one kind of build does not trust the other. If the key ever changes, phones must be patched again. Details and how to report problems: `SECURITY.md`.

## Screens

Home shows this phone (model, Android, kernel, bootloader, verified boot, slot, SELinux) and whether root works, with two choices: Temporary (start once with root, gone after restart) and Permanent. The steps open only after a choice. Terminal is a tab: shell, root shell, fastboot and ADB. Settings has Light / Dark / System.

## Using it

1. Power off the phone you want to root and boot it into fastboot (bootloader) mode.
2. Connect it to the phone running HermesSU with a USB cable. If nothing is detected, put a USB OTG adapter on the host phone and plug the cable into that.
3. Allow USB access when Android asks.

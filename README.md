# Root Index

Unlock the bootloader and root a phone from a second Android phone and a USB cable. No PC, no Termux.

## Status

Steps 1-4 of the wizard: connect over USB, read the device (product, serial, bootloader version, lock state), unlock the bootloader, get the stock boot image.
Next: patch, flash, verify.

### Boot image step

The app first works out which partition needs patching (`init_boot` on phones that have one, otherwise `boot`). It then tries to read that partition straight from the phone with the fastboot `fetch` command. Many bootloaders only allow `fetch` for `vendor_boot`, so when the phone declines, the app asks for the stock image file instead.
Either way the image is checked before it is accepted: Android boot image header, header version, size against the phone's partition, and boot versus init_boot. The Android version and patch level found inside the image are shown so they can be compared with the phone's firmware.

## Build

1. Push everything to the `main` branch of the GitHub repo.
2. Actions tab -> "Build APK" -> download the `RootIndex-debug` artifact.

Local build: `gradle assembleDebug` (Gradle 8.10+, JDK 17).

`app/debug.keystore` is committed on purpose: a fixed signing key means each new build installs over the last one.

## Using it

1. Power off the phone you want to root and boot it into fastboot (bootloader) mode.
2. Connect it to the phone running Root Index with a USB cable. If nothing is detected, put a USB OTG adapter on the host phone and plug the cable into that.
3. Allow USB access when Android asks.

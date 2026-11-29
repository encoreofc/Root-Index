# Root Index

Unlock the bootloader and root a phone from a second Android phone and a USB cable. No PC, no Termux.

## Status

Steps 1-3 of the wizard: connect over USB, read the device (product, serial, bootloader version, lock state), unlock the bootloader.
Next: boot image, patch, flash, verify.

## Build

1. Push everything to the `main` branch of the GitHub repo.
2. Actions tab -> "Build APK" -> download the `RootIndex-debug` artifact.

Local build: `gradle assembleDebug` (Gradle 8.10+, JDK 17).

`app/debug.keystore` is committed on purpose: a fixed signing key means each new build installs over the last one.

## Using it

1. Power off the phone you want to root and boot it into fastboot (bootloader) mode.
2. Connect it to the phone running Root Index with a USB cable. If nothing is detected, put a USB OTG adapter on the host phone and plug the cable into that.
3. Allow USB access when Android asks.

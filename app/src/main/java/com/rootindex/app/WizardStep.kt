package com.rootindex.app

/** The seven stages of the root flow, in order. Every stage runs over the USB cable. */
enum class WizardStep(val label: String) {
    CONNECT("Connect"),
    DEVICE("Device info"),
    UNLOCK("Unlock"),
    BOOT_IMAGE("Boot image"),
    PATCH("Patch"),
    FLASH("Flash"),
    VERIFY("Reboot & verify")
}

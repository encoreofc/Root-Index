package com.hermessu.app.data.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastbootLineTest {

    private fun send(line: String) = (FastbootLine.parse(line) as FastbootLine.Parsed.Send).wire

    @Test
    fun getvarBecomesColonForm() {
        assertEquals("getvar:all", send("getvar all"))
        assertEquals("getvar:product", send("fastboot getvar product"))
    }

    @Test
    fun rawProtocolFormPassesThrough() {
        assertEquals("getvar:all", send("getvar:all"))
    }

    @Test
    fun rebootVariants() {
        assertEquals("reboot", send("reboot"))
        assertEquals("reboot-bootloader", send("reboot bootloader"))
        assertEquals("reboot-fastboot", send("reboot fastboot"))
        assertEquals("reboot-recovery", send("reboot recovery"))
        assertTrue(FastbootLine.parse("reboot sideways") is FastbootLine.Parsed.Refuse)
    }

    @Test
    fun oemAndFlashingKeepTheirSpaces() {
        assertEquals("flashing unlock", send("flashing unlock"))
        assertEquals("oem device-info", send("oem device-info"))
    }

    @Test
    fun eraseAndSetActive() {
        assertEquals("erase:userdata", send("erase userdata"))
        assertEquals("set_active:b", send("set_active b"))
    }

    @Test
    fun commandsThatNeedAFileAreRefused() {
        assertTrue(FastbootLine.parse("flash boot boot.img") is FastbootLine.Parsed.Refuse)
        assertTrue(FastbootLine.parse("boot patched.img") is FastbootLine.Parsed.Refuse)
        assertTrue(FastbootLine.parse("fetch:vendor_boot") is FastbootLine.Parsed.Refuse)
    }

    @Test
    fun missingArgumentsAreRefused() {
        assertTrue(FastbootLine.parse("") is FastbootLine.Parsed.Refuse)
        assertTrue(FastbootLine.parse("fastboot") is FastbootLine.Parsed.Refuse)
        assertTrue(FastbootLine.parse("getvar") is FastbootLine.Parsed.Refuse)
        assertTrue(FastbootLine.parse("erase") is FastbootLine.Parsed.Refuse)
    }
}

class DangerTest {

    @Test
    fun fastbootDangerousCommandsWarn() {
        assertNotNull(Danger.check(true, "erase userdata"))
        assertNotNull(Danger.check(true, "flashing unlock"))
        assertNotNull(Danger.check(true, "flashing lock"))
        assertNotNull(Danger.check(true, "set_active b"))
        assertNotNull(Danger.check(true, "oem unlock"))
    }

    @Test
    fun fastbootRoutineCommandsDoNot() {
        assertNull(Danger.check(true, "getvar all"))
        assertNull(Danger.check(true, "reboot bootloader"))
        assertNull(Danger.check(true, "oem device-info"))
    }

    @Test
    fun shellDangerousCommandsWarn() {
        assertNotNull(Danger.check(false, "rm -rf /system"))
        assertNotNull(Danger.check(false, "dd if=/sdcard/a.img of=/dev/block/by-name/boot"))
        assertNotNull(Danger.check(false, "echo x > /dev/block/sda1"))
        assertNotNull(Danger.check(false, "mkfs.ext4 /dev/block/sda5"))
        assertNotNull(Danger.check(false, "setenforce 0"))
    }

    @Test
    fun shellRoutineCommandsDoNot() {
        assertNull(Danger.check(false, "ls /sdcard"))
        assertNull(Danger.check(false, "getprop ro.product.model"))
        assertNull(Danger.check(false, "rm -rf /sdcard/test"))
        assertNull(Danger.check(false, "setenforce 1"))
    }
}

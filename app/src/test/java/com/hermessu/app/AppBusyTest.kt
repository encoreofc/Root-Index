package com.hermessu.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppBusyTest {

    @Test
    fun idleWhenNothingIsRegistered() {
        assertNull(AppBusy.reason())
    }

    @Test
    fun reportsTheFirstProbeThatHasAReason() {
        val idle: () -> String? = { null }
        val flashing: () -> String? = { "flashing" }
        val extracting: () -> String? = { "extracting partitions" }
        AppBusy.register(idle)
        AppBusy.register(flashing)
        AppBusy.register(extracting)
        try {
            assertEquals("flashing", AppBusy.reason())
            AppBusy.unregister(flashing)
            assertEquals("extracting partitions", AppBusy.reason())
        } finally {
            AppBusy.unregister(idle)
            AppBusy.unregister(flashing)
            AppBusy.unregister(extracting)
        }
        assertNull(AppBusy.reason())
    }

    @Test
    fun registeringTwiceKeepsOneProbe() {
        val probe: () -> String? = { "busy" }
        AppBusy.register(probe)
        AppBusy.register(probe)
        AppBusy.unregister(probe)
        assertNull(AppBusy.reason())
    }
}

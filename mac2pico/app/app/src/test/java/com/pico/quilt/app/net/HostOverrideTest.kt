package com.pico.quilt.app.net

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * HostOverrideTest — pure resolution of the sender-host override
 * (QuiltController.resolveHostOverride, real-device wiring PLAN §7-47):
 * files/sender-host.txt holds the Mac's LAN address on physical headsets
 * (10.0.2.2 is emulator-only loopback); null/blank falls back to the
 * emulator default so emulator behaviour is unchanged without the file.
 */
class HostOverrideTest {

    private val D = QuiltController.DEFAULT_HOST

    @Test
    fun nullRawFallsBackToDefault() {
        assertEquals(D, QuiltController.resolveHostOverride(null, D))
    }

    @Test
    fun emptyAndBlankRawFallBackToDefault() {
        assertEquals(D, QuiltController.resolveHostOverride("", D))
        assertEquals(D, QuiltController.resolveHostOverride("   \n\t ", D))
    }

    @Test
    fun trimmedOverrideWins() {
        assertEquals("192.168.31.5", QuiltController.resolveHostOverride("192.168.31.5", D))
        // run-as echo leaves a trailing newline; push paths may add spaces
        assertEquals("192.168.31.5", QuiltController.resolveHostOverride("192.168.31.5\n", D))
        assertEquals("192.168.31.5", QuiltController.resolveHostOverride("  192.168.31.5  ", D))
    }

    @Test
    fun defaultIsEmulatorLoopback() {
        assertEquals("10.0.2.2", D)
        assertEquals("sender-host.txt", QuiltController.HOST_OVERRIDE_FILE)
    }
}
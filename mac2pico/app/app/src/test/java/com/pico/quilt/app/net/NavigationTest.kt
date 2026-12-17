package com.pico.quilt.app.net

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Design-pass navigation math (QuiltController.pickNextIndex): the transport
 * bar's ◁/▷ and the auto-play carousel share this pure index logic, so the
 * accepted sequential/shuffle semantics stay unit-tested without a device.
 */
class NavigationTest {

    private fun seq(current: Int, size: Int, delta: Int) =
        QuiltController.pickNextIndex(current, size, delta, shuffle = false) { -1 }

    @Test
    fun sequentialWrapsForwardAndBackward() {
        assertEquals(0, seq(2, 3, 1))
        assertEquals(2, seq(0, 3, -1))
        assertEquals(1, seq(0, 3, 1))
    }

    @Test
    fun sequentialFromUnknownCurrentStartsAtFirst() {
        assertEquals(1, seq(-1, 3, 1))
        assertEquals(2, seq(-1, 3, -1))
    }

    @Test
    fun emptyAlbumIsNoOp() {
        assertEquals(-1, seq(0, 0, 1))
        assertEquals(-1, QuiltController.pickNextIndex(0, 0, 1, shuffle = true) { 0 })
    }

    @Test
    fun shuffleNeverRepeatsCurrent() {
        // deterministic rand: always returns 5 (≠ current 4)
        val next = QuiltController.pickNextIndex(4, 10, 1, shuffle = true) { 5 }
        assertEquals(5, next)
    }

    @Test
    fun shuffleWithSingleEntryStaysPut() {
        assertEquals(0, QuiltController.pickNextIndex(0, 1, 1, shuffle = true) { 7 })
    }
}
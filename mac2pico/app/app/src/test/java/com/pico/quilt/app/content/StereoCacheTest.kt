package com.pico.quilt.app.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * StereoProbe stale-cache invalidation (2026-12-17 §1 fix): the module-level
 * composite/half caches are keyed by VIEW NUMBER only and survive a quilt
 * switch — the user-reported bug "切换 quilt 后立体视图不跟着换". The fix
 * adds [StereoProbe.invalidateCache] (called by the stage poll effect on
 * every quilt change) plus a cache-epoch guard so in-flight builds of the
 * PREVIOUS quilt cannot repopulate the caches or hand back a stale bitmap.
 *
 * These JVM tests cover the cache-state surface reachable without Android
 * bitmaps (invalidate + change-gate). The epoch race itself is verified on
 * device (logcat "stereo build discarded as stale" / "stereo cache
 * invalidated"), since seeding the caches needs real ImageBitmaps.
 */
class StereoCacheTest {

    @Test
    fun `invalidateCache leaves both caches empty and is idempotent`() {
        // Fresh object state: caches start empty.
        assertEquals(0 to 0, StereoProbe.cacheSizes())
        // Repeated invalidation (quilt switched many times) stays consistent.
        StereoProbe.invalidateCache()
        StereoProbe.invalidateCache()
        assertEquals(0 to 0, StereoProbe.cacheSizes())
    }

    @Test
    fun `pairChanged gates on integer pair identity`() {
        // First build (prev == null) must always pass — this is what lets the
        // stage reset stereoPair = null on quilt switch force a rebuild.
        assertTrue(StereoProbe.pairChanged(null, 27 to 28))
        assertTrue(StereoProbe.pairChanged(27 to 28, null))
        // Same pair ⇒ no rebuild (head oscillation within one cell pair).
        assertFalse(StereoProbe.pairChanged(27 to 28, 27 to 28))
        // Any component differing ⇒ rebuild (per-eye views moved).
        assertTrue(StereoProbe.pairChanged(27 to 28, 26 to 28))
        assertTrue(StereoProbe.pairChanged(27 to 28, 27 to 29))
    }
}

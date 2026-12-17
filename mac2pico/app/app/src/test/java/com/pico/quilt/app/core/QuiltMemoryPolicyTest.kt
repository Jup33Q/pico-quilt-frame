package com.pico.quilt.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QuiltMemoryPolicy unit tests (switch-speedup §1-6 prerequisite — the policy
 * existed WITHOUT tests until 2026-12-17; its KDoc falsely claimed this suite,
 * corrected in the same session's doc pass, CODE_REVIEW §7-2 D3).
 *
 * Covers the pure-Kotlin surface the renderer/controller wire into:
 * byte-budget admission/eviction arithmetic, the L0 album reference layer,
 * the prev/current/next window invariants, the prefetch gate, and the
 * memory-pressure degrade ladder. No SDK/Android types touched.
 */
class QuiltMemoryPolicyTest {

    private fun policy(
        decoded: Long = QuiltMemoryPolicy.DEFAULT_DECODED_BUDGET_BYTES,
        tex: Long = QuiltMemoryPolicy.DEFAULT_TEX_BUDGET_BYTES,
    ) = QuiltMemoryPolicy(decodedBudgetBytes = decoded, texBudgetBytes = tex)

    private fun ref(name: String, bytes: Long = 1024L) =
        QuiltMemoryPolicy.QuiltRef(name, bytes, "files/quilts/$name")

    // ── ByteBudget arithmetic ────────────────────────────────────────────────

    @Test
    fun `budget admission and release keep usage exact`() {
        val b = QuiltMemoryPolicy.ByteBudget(1000)
        assertEquals(0L, b.usedBytes)
        assertEquals(1000L, b.headroom())
        b.admit(400)
        b.admit(300)
        assertEquals(700L, b.usedBytes)
        assertEquals(300L, b.headroom())
        b.release(300)
        assertEquals(400L, b.usedBytes)
        // release beyond usage clamps at zero (never negative)
        b.release(10_000)
        assertEquals(0L, b.usedBytes)
    }

    @Test
    fun `evictionNeededFor tells the caller how much to drop first`() {
        val b = QuiltMemoryPolicy.ByteBudget(1000)
        b.admit(900)
        // admitting 200 more would overshoot by 100 ⇒ evict ≥100 bytes
        assertEquals(100L, b.evictionNeededFor(200))
        // small incoming fits in the headroom ⇒ nothing to evict
        assertEquals(0L, b.evictionNeededFor(100))
        // exactly-at-limit ⇒ still zero (coerceAtLeast)
        assertEquals(0L, b.evictionNeededFor(100))
    }

    @Test
    fun `eviction loop drains oldest-first until the incoming fits`() {
        // Mirrors the renderer's admitDecodedTileLocked loop: two 400-byte
        // entries in a 1000-byte budget (800 used); admitting a 500-byte tile
        // needs 300 bytes evicted ⇒ the eldest 400-byte entry goes (the loop
        // re-checks after each drop and stops as soon as it fits).
        val b = QuiltMemoryPolicy.ByteBudget(1000)
        b.admit(400); b.admit(400)
        val entries = ArrayDeque(listOf(400L, 400L)) // access order, eldest first
        val incoming = 500L
        var evicted = 0L
        var need = b.evictionNeededFor(incoming) // 300
        while (need > 0 && entries.isNotEmpty()) {
            val eldest = entries.removeFirst()
            b.release(eldest)
            evicted += eldest
            need = b.evictionNeededFor(incoming)
        }
        assertEquals(400L, evicted)
        b.admit(incoming)
        assertEquals(900L, b.usedBytes)
        // one eviction sufficed (need → 0 after the eldest 400 went); the
        // second entry stays — the loop stops as soon as it fits.
        assertEquals(1, entries.size)
    }

    // ── L0 album reference layer ─────────────────────────────────────────────

    @Test
    fun `L0 refs replace on setAlbum and lookup by name`() {
        val p = policy()
        p.setAlbum(listOf(ref("a"), ref("b"), ref("c")))
        assertEquals(3, p.albumRefCount())
        assertEquals("files/quilts/b", p.ref("b")?.path)
        assertNull(p.ref("missing"))
        p.setAlbum(listOf(ref("x")))
        assertEquals(1, p.albumRefCount())
        assertNull(p.ref("a")) // old refs gone
    }

    // ── window invariants ────────────────────────────────────────────────────

    @Test
    fun `onSwitch tracks prev-current-next with L0 refs`() {
        val p = policy()
        p.setAlbum(listOf(ref("q1"), ref("q2"), ref("q3")))
        val w = p.onSwitch("q2", "q1", "q3")
        assertEquals("q1", p.previousName)
        assertEquals("q2", p.currentName)
        assertEquals("q3", p.nextName)
        assertEquals("q1", w.previous?.name)
        assertEquals("q2", w.current?.name)
        assertEquals("q3", w.next?.name)
        // unknown names ⇒ refs stay null but names track (q9 never in L0)
        val w2 = p.onSwitch("q9", "q3", null)
        assertNull(w2.current) // not in L0
        assertEquals("q3", w2.previous?.name)
        assertEquals("q9", p.currentName)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `onSwitch rejects current equal to previous`() {
        policy().onSwitch("q1", "q1", null)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `onSwitch rejects current equal to next`() {
        policy().onSwitch("q1", null, "q1")
    }

    // ── prefetch gate ────────────────────────────────────────────────────────

    @Test
    fun `canPrefetch requires NORMAL level AND headroom`() {
        val p = policy(decoded = 1000)
        assertTrue(p.canPrefetch(600))
        p.decoded.admit(500) // headroom 500
        assertFalse(p.canPrefetch(600)) // not enough room
        assertTrue(p.canPrefetch(500)) // exactly fits
        p.degrade("test") // → NO_PREFETCH
        assertFalse(p.canPrefetch(100)) // level gate wins over headroom
    }

    // ── degrade ladder ───────────────────────────────────────────────────────

    @Test
    fun `degrade ladder walks NORMAL to RESET and shrinks budgets`() {
        val p = policy(decoded = 1000, tex = 2000)
        assertEquals(QuiltMemoryPolicy.Degrade.NORMAL, p.degradeLevel)
        assertEquals(1000L, p.decoded.limitBytes)
        assertEquals(QuiltMemoryPolicy.Degrade.NO_PREFETCH, p.degrade("step1"))
        assertEquals(QuiltMemoryPolicy.Degrade.SHRUNK, p.degrade("step2"))
        assertEquals(500L, p.decoded.limitBytes) // halved
        assertEquals(1000L, p.tex.limitBytes) // halved
        assertEquals(QuiltMemoryPolicy.Degrade.RESET, p.degrade("step3"))
        // RESET is idempotent (stays RESET)
        assertEquals(QuiltMemoryPolicy.Degrade.RESET, p.degrade("step4"))
    }

    @Test
    fun `recover restores full budgets and NORMAL level`() {
        val p = policy(decoded = 1000, tex = 2000)
        p.degrade("a"); p.degrade("b") // → SHRUNK (500/1000)
        p.recover()
        assertEquals(QuiltMemoryPolicy.Degrade.NORMAL, p.degradeLevel)
        assertEquals(1000L, p.decoded.limitBytes)
        assertEquals(2000L, p.tex.limitBytes)
        // recover at NORMAL is a no-op (idempotent)
        p.recover()
        assertEquals(QuiltMemoryPolicy.Degrade.NORMAL, p.degradeLevel)
    }
}

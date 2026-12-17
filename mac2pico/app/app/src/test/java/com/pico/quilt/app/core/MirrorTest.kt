package com.pico.quilt.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * MirrorTest — property/edge assertions mirroring the M0 JS core test logic
 * (m0-web-demo/quilt_frame/test/js/core.test.mjs) directly in Kotlin, for
 * behaviours that golden vectors cannot express (NaN, Math.round edge values,
 * exact error-message formats) and as a second independent net for the port.
 *
 * Read alongside GoldenVectorsTest: vectors prove input→output equality with
 * the JS core; mirrors prove the invariants the JS suite itself asserts.
 */
class MirrorTest {

    private val C = 7
    private val R = 8

    // ── clamp / round semantics ──────────────────────────────────────────────

    @Test
    fun clampPassesNaNThrough() {
        // quilt.js: v < lo ? lo : v > hi ? hi : v — both comparisons false for NaN.
        val v = QuiltCore.clamp(Double.NaN, 0.0, 10.0)
        assertTrue(v.isNaN())
    }

    @Test
    fun jsRoundMatchesMathRoundExactly() {
        // JS Math.round: ties toward +∞; no floor(x+0.5) artifact.
        val cases = mapOf(
            0.0 to 0.0,
            0.4 to 0.0,
            0.5 to 1.0,
            1.5 to 2.0,
            2.5 to 3.0,
            -0.4 to -0.0,
            -0.5 to -0.0,
            -1.5 to -1.0,
            -2.5 to -2.0,
            0.49999999999999994 to 0.0, // the classic floor(x+0.5) trap
            55.0 to 55.0,
        )
        for ((input, expected) in cases) {
            assertEquals("jsRound($input)", expected, ParallaxCore.jsRound(input), 0.0)
        }
        // ±0 preserved, NaN/Inf pass through
        assertTrue(ParallaxCore.jsRound(-0.0).equals(-0.0) && 1.0 / ParallaxCore.jsRound(-0.0) == Double.NEGATIVE_INFINITY)
        assertTrue(ParallaxCore.jsRound(Double.NaN).isNaN())
        assertTrue(ParallaxCore.jsRound(Double.POSITIVE_INFINITY).isInfinite())
    }

    // ── quilt.js messages ────────────────────────────────────────────────────

    @Test
    fun validateQuiltErrorMessagesMatchJsFormats() {
        // M0 evidence/08: 100×100 fake quilt rejected with these exact strings.
        val bad = QuiltCore.validateQuilt(100.0, 100.0, 7, 8)
        assertTrue(!bad.ok)
        assertEquals(
            listOf(
                "width 100 is not divisible by columns 7 (need a multiple of 7)",
                "height 100 is not divisible by rows 8 (need a multiple of 8)",
            ),
            bad.errors,
        )
        // tile dims floor() like JS when not divisible: floor(100/7)=14, floor(100/8)=12
        assertEquals(14.0, bad.tileWidth, 0.0)
        assertEquals(12.0, bad.tileHeight, 0.0)

        val ok = QuiltCore.validateQuilt(4032.0, 8192.0, 7, 8)
        assertTrue(ok.ok)
        assertTrue(ok.errors.isEmpty())
        assertEquals(576.0, ok.tileWidth, 0.0)
        assertEquals(1024.0, ok.tileHeight, 0.0)

        val big = QuiltCore.validateQuilt(6720.0, 13656.0, 7, 8)
        assertTrue(big.ok)
        assertEquals(960.0, big.tileWidth, 0.0)
        assertEquals(1707.0, big.tileHeight, 0.0)

        // non-integer image dimensions are rejected (Number.isInteger guard)
        val frac = QuiltCore.validateQuilt(4032.5, 8192.0, 7, 8)
        assertTrue(!frac.ok)
        assertTrue(frac.errors.any { it.startsWith("image width must be a positive integer") })
    }

    @Test
    fun aspectWarningMessageFormat() {
        // 576×768 = 0.75 vs filename 0.56 → 33.9% off (JS test asserts string-ness;
        // we pin the exact message the JS core would produce).
        val msg = QuiltCore.aspectWarning(0.56, 576.0, 768.0)
        assertTrue(msg != null)
        assertEquals("filename aspect A=0.56 differs from real tile aspect 0.7500 (33.9%)", msg)
        // real corpus tiles: no warning
        assertNull(QuiltCore.aspectWarning(0.56, 576.0, 1024.0))
        assertNull(QuiltCore.aspectWarning(0.56, 960.0, 1707.0))
        // tolerance boundary — verified 1:1 against the JS core:
        // 102/100 gives rel = 0.020000000000000018 > 0.02 (float artifact), so JS
        // warns here too; 101/100 is inside tolerance.
        val boundary = QuiltCore.aspectWarning(1.0, 102.0, 100.0)
        assertTrue(boundary != null)
        assertEquals("filename aspect A=1 differs from real tile aspect 1.0200 (2.0%)", boundary)
        assertNull(QuiltCore.aspectWarning(1.0, 101.0, 100.0))
        assertTrue(QuiltCore.aspectWarning(1.0, 102.001, 100.0) != null)
    }

    @Test
    fun parseQuiltFilenameCorpusNames() {
        // the real M0 sample filenames
        val names = listOf(
            "single-continuous-shot-same-s1057302219_qs7x8a0.56.jpg",
            "style-contract_qs7x8a0.56.jpg",
            "到末帧之间-s221918974_qs7x8a0.56.jpg",
            "十八条礁鱼保持原位-s4183097022_qs7x8a0.56.jpg",
        )
        for (name in names) {
            val g = QuiltCore.parseQuiltFilename(name)
            assertTrue("parse $name", g != null)
            assertEquals(7, g!!.cols)
            assertEquals(8, g.rows)
            assertEquals(0.56, g.aspect, 1e-12)
        }
    }

    // ── parallax invariants (mirroring core.test.mjs structure) ─────────────

    @Test
    fun dynamicNMaxNeverHardcoded() {
        assertEquals(55, ParallaxCore.nMax(7, 8))
        assertEquals(29, ParallaxCore.nMax(5, 6))
        assertEquals(5, ParallaxCore.nMax(3, 2))
        assertEquals(0, ParallaxCore.nMax(1, 1))
        assertEquals(27.5, ParallaxCore.centerViewNumber(7, 8), 1e-12)
        assertEquals(24.0, ParallaxCore.centerViewNumber(7, 7), 1e-12)
        assertEquals(0.0, ParallaxCore.centerViewNumber(1, 1), 1e-12)
    }

    @Test
    fun canonicalPlacementView0IsBottomLeft() {
        val v0 = ParallaxCore.viewNumberToRaster(0.0, C, R, null)
        assertEquals(0, v0.i)
        assertEquals(0, v0.j)
        assertEquals(0, v0.rc)
        assertEquals(7, v0.rr)
        val v55 = ParallaxCore.viewNumberToRaster(55.0, C, R, null)
        assertEquals(6, v55.i)
        assertEquals(7, v55.j)
        assertEquals(6, v55.rc)
        assertEquals(0, v55.rr)
        // both-flip = 180° variant = reversed playback
        val b0 = ParallaxCore.viewNumberToRaster(0.0, C, R, ParallaxCore.Flips.BOTH)
        assertEquals(6, b0.rc)
        assertEquals(0, b0.rr)
        assertEquals(55, ParallaxCore.rasterCellViewNumber(0, 7, C, R, ParallaxCore.Flips.BOTH))
        assertEquals(0, ParallaxCore.rasterCellViewNumber(6, 0, C, R, ParallaxCore.Flips.BOTH))
    }

    @Test
    fun verticalMotionCannotMoveN() {
        // poseToViewNumber must be invariant to any vertical input
        for (dx in listOf(-500.0, -123.0, 0.0, 77.0, 123.0, 500.0)) {
            val base = ParallaxCore.poseToViewNumber(
                ParallaxCore.PoseInput(dxRight = dx, canvasWidth = 1000.0, strength = 1.0, cols = C, rows = R),
            )
            for (dy in listOf(-9999.0, -300.0, 0.0, 999.0, 9999.0)) {
                val withVertical = ParallaxCore.poseToViewNumber(
                    ParallaxCore.PoseInput(
                        dxRight = dx,
                        canvasWidth = 1000.0,
                        strength = 1.0,
                        cols = C,
                        rows = R,
                        dyUp = dy,
                        canvasHeight = 800.0,
                    ),
                )
                assertEquals("dx=$dx dy=$dy", base, withVertical, 0.0)
            }
        }
    }

    @Test
    fun poseAndRollBehaviour() {
        val centre = ParallaxCore.poseToViewNumber(
            ParallaxCore.PoseInput(0.0, 1000.0, 1.0, C, R),
        )
        assertEquals(27.5, centre, 1e-12)
        assertEquals(
            55.0,
            ParallaxCore.poseToViewNumber(
                ParallaxCore.PoseInput(500.0, 1000.0, 1.0, C, R),
            ),
            1e-12,
        )
        assertEquals(
            0.0,
            ParallaxCore.poseToViewNumber(
                ParallaxCore.PoseInput(-500.0, 1000.0, 1.0, C, R),
            ),
            1e-12,
        )
        // roll: top edge +max, bottom −max, centre 0, linear, clamped
        assertEquals(0.0, ParallaxCore.rollFromPose(ParallaxCore.RollInput(0.0, 600.0, 3.0)), 1e-12)
        assertEquals(3.0, ParallaxCore.rollFromPose(ParallaxCore.RollInput(300.0, 600.0, 3.0)), 1e-12)
        assertEquals(-3.0, ParallaxCore.rollFromPose(ParallaxCore.RollInput(-300.0, 600.0, 3.0)), 1e-12)
        assertEquals(1.5, ParallaxCore.rollFromPose(ParallaxCore.RollInput(150.0, 600.0, 3.0)), 1e-12)
        assertEquals(3.0, ParallaxCore.rollFromPose(ParallaxCore.RollInput(9999.0, 600.0, 3.0)), 1e-12)
        assertEquals(-3.0, ParallaxCore.rollFromPose(ParallaxCore.RollInput(-9999.0, 600.0, 3.0)), 1e-12)
    }

    @Test
    fun blendWeightsSumToOneAndDominantValidEverywhere() {
        var n = 0.0
        while (n <= 55.0) {
            val s = ParallaxCore.blendAt(n, C, R, null)
            val sum = s.cells.sumOf { it.w }
            assertTrue("weights sum at n=$n", abs(sum - 1.0) < 1e-9)
            assertTrue(
                "dominant at n=$n",
                s.dominant.w >= 0.5 - 1e-9 &&
                    s.dominant.w >= s.cells[0].w &&
                    s.dominant.w >= s.cells[1].w,
            )
            // cells resolve inside the raster
            for (cell in s.cells) {
                assertTrue(cell.rc in 0 until C)
                assertTrue(cell.rr in 0 until R)
            }
            n += 0.13
        }
        // mid-blend 27.5: neighbours 27|28, rasters (6,4) and (0,3), weights 0.5
        val mid = ParallaxCore.blendAt(27.5, C, R, null)
        assertEquals(listOf(27, 28), mid.cells.map { it.n })
        assertEquals(listOf(0.5, 0.5), mid.cells.map { it.w })
        assertEquals(listOf(6 to 4, 0 to 3), mid.cells.map { it.rc to it.rr })
        // nMax: second cell duplicates first with weight 0
        val end = ParallaxCore.blendAt(55.0, C, R, null)
        assertEquals(end.cells[0].n, end.cells[1].n)
        assertEquals(0.0, end.cells[1].w, 0.0)
        assertEquals(1.0, end.dominant.w, 0.0)
        // out-of-range clamps
        assertEquals(0.0, ParallaxCore.blendAt(-1.0, C, R, null).n, 0.0)
        assertEquals(55.0, ParallaxCore.blendAt(99.0, C, R, null).n, 0.0)
    }

    @Test
    fun nearestAndSampleConsistency() {
        // nearest = round(n) single view, weight 1
        assertEquals(0, ParallaxCore.nearestAt(0.4, C, R, null).n)
        assertEquals(1, ParallaxCore.nearestAt(0.6, C, R, null).n)
        assertEquals(55, ParallaxCore.nearestAt(54.8, C, R, null).n)
        assertEquals(0, ParallaxCore.nearestAt(-5.0, C, R, null).n)
        assertEquals(55, ParallaxCore.nearestAt(99.0, C, R, null).n)
        assertEquals(1.0, ParallaxCore.nearestAt(12.0, C, R, null).w, 0.0)
        // sampleAt modes
        val bil = ParallaxCore.sampleAt(27.5, C, R, null, "bilinear")
        assertEquals(2, bil.cells.size)
        val near = ParallaxCore.sampleAt(27.5, C, R, null, "nearest")
        assertEquals(1, near.cells.size)
        assertEquals(28, near.dominant.n)
        // crosshair at integer n equals the dominant cell raster position
        val ch0 = ParallaxCore.crosshairAt(0.0, C, R, null)
        assertEquals(0.0, ch0.rc, 1e-12)
        assertEquals(7.0, ch0.rr, 1e-12)
        val chMid = ParallaxCore.crosshairAt(27.5, C, R, null)
        assertEquals(3.0, chMid.rc, 1e-12)
        assertEquals(3.5, chMid.rr, 1e-12)
    }
}

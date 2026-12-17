package com.pico.quilt.app.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan

/**
 * PerEyeParallaxTest — JVM tests for the P1 per-eye mapping (HMD yaw + IPD
 * geometric offset → n_left / n_right). The mapping reuses
 * [HeadPoseParallax.viewNumberFromYaw] (M0 read-only), so these tests pin
 * the per-eye LAYER ONLY: the ±α offsets, the sign convention, clamping
 * behaviour at the range edges, and the calibration-table magnitudes.
 */
class PerEyeParallaxTest {

    private val headCfg = HeadPoseParallax.Config() // ±18° yaw, strength 1
    private val eyeCfg = PerEyeParallax.Config()     // 65 mm IPD, 1.75 m, +1
    private val C = 7
    private val R = 8
    private val EPS = 1e-9

    @Test
    fun eyeOffsetMatchesIpdGeometry() {
        // α = atan((IPD/2)/D) — the calibration-table core number.
        val expected = atan((0.065 / 2.0) / 1.75)
        assertEquals(expected, PerEyeParallax.eyeOffsetRad(eyeCfg), 1e-12)
        // ~1.064° at the shipped defaults.
        assertEquals(1.064, Math.toDegrees(PerEyeParallax.eyeOffsetRad(eyeCfg)), 0.01)
    }

    @Test
    fun closerViewingIncreasesOffset() {
        val near = PerEyeParallax.Config(ipdMeters = 0.065, viewDistanceMeters = 1.0)
        assertTrue(
            "nearer frame ⇒ larger α",
            PerEyeParallax.eyeOffsetRad(near) > PerEyeParallax.eyeOffsetRad(eyeCfg),
        )
    }

    @Test
    fun forwardHeadGivesRightEyeHigherView() {
        // dyaw = 0 (head facing the frame): right eye (+IPD/2) ⇒ higher n,
        // left eye ⇒ lower n (sign convention, class KDoc).
        val v = PerEyeParallax.perEyeViews(0.0, C, R, headCfg, eyeCfg)
        val center = 27.5
        assertTrue("nRight > centre, got ${v.nRight}", v.nRight > center)
        assertTrue("nLeft < centre, got ${v.nLeft}", v.nLeft < center)
        assertTrue("spread positive, got ${v.nRight - v.nLeft}", v.nRight > v.nLeft)
    }

    @Test
    fun offsetsAreSymmetricAboutMonoView() {
        // n_right − centre == centre − n_left (the α·k offset is symmetric
        // around the mono mapping at the same dyaw). Dyaw values stay inside
        // the clamp-free window where mono, nLeft AND nRight are all unclamped:
        // |dyaw| ≤ 27.5/k − α ≈ ±7.9° at 7×8 (f spans [0,55] about 27.5).
        for (deg in doubleArrayOf(-7.0, -4.0, 0.0, 4.0, 7.0)) {
            val dyaw = Math.toRadians(deg)
            val v = PerEyeParallax.perEyeViews(dyaw, C, R, headCfg, eyeCfg)
            val mono = HeadPoseParallax.viewNumberFromYaw(dyaw, C, R, headCfg)
            assertEquals("symmetry at dyaw=$deg°", mono - v.nLeft, v.nRight - mono, 1e-9)
        }
    }

    @Test
    fun perEyeOffsetMagnitudeMatchesViewsPerDegree() {
        // Each eye sits α·k views from the mono view; k = nMax/yawHalfRange
        // (per RADIAN — α must stay in radians here).
        val k = headCfg.strength * 55.0 / headCfg.yawHalfRangeRad // 7×8: nMax=55
        val alphaViews = PerEyeParallax.eyeOffsetRad(eyeCfg) * k
        val v = PerEyeParallax.perEyeViews(0.0, C, R, headCfg, eyeCfg)
        val mono = HeadPoseParallax.viewNumberFromYaw(0.0, C, R, headCfg)
        assertEquals(alphaViews, v.nRight - mono, 1e-9)
        assertEquals(alphaViews, mono - v.nLeft, 1e-9)
        // ~3.25 views per eye at the shipped calibration table.
        assertEquals(3.25, alphaViews, 0.05)
    }

    @Test
    fun eyeSignFlipInvertsThePair() {
        val flipped = PerEyeParallax.Config(eyeSign = -1)
        val a = PerEyeParallax.perEyeViews(0.0, C, R, headCfg, eyeCfg)
        val b = PerEyeParallax.perEyeViews(0.0, C, R, headCfg, flipped)
        assertEquals(a.nLeft, b.nRight, 1e-12)
        assertEquals(a.nRight, b.nLeft, 1e-12)
    }

    @Test
    fun headRightShiftsBothEyesUpTogether() {
        // Head turning right moves the WHOLE pair up (the ±α offsets ride on
        // the same mono mapping) — until clamping takes over.
        val v0 = PerEyeParallax.perEyeViews(0.0, C, R, headCfg, eyeCfg)
        val v5 = PerEyeParallax.perEyeViews(Math.toRadians(5.0), C, R, headCfg, eyeCfg)
        assertTrue(v5.nRight > v0.nRight)
        assertTrue(v5.nLeft > v0.nLeft)
        assertEquals(v0.nRight - v0.nLeft, v5.nRight - v5.nLeft, 1e-9)
    }

    @Test
    fun clampedAtRangeEdgesStereoFadesToZero() {
        // Far beyond ±18° both eyes clamp to the same end view ⇒ spread 0.
        val right = PerEyeParallax.perEyeViews(
            Math.toRadians(90.0), C, R, headCfg, eyeCfg,
        )
        assertEquals(55.0, right.nLeft, EPS)
        assertEquals(55.0, right.nRight, EPS)
        assertEquals(0.0, PerEyeParallax.spreadViews(right), EPS)
        val left = PerEyeParallax.perEyeViews(
            Math.toRadians(-90.0), C, R, headCfg, eyeCfg,
        )
        assertEquals(0.0, left.nLeft, EPS)
        assertEquals(0.0, left.nRight, EPS)
    }

    @Test
    fun spreadIsBoundedByTwoTimesAlphaK() {
        // Mid-range: the binocular spread never exceeds 2·α·k views.
        val v = PerEyeParallax.perEyeViews(Math.toRadians(6.0), C, R, headCfg, eyeCfg)
        val k = headCfg.strength * 55.0 / headCfg.yawHalfRangeRad
        val maxSpread = 2.0 * PerEyeParallax.eyeOffsetRad(eyeCfg) * k
        assertTrue(PerEyeParallax.spreadViews(v) <= maxSpread + 1e-9)
        assertTrue(abs(PerEyeParallax.spreadViews(v) - maxSpread) < 1e-9)
    }

    @Test
    fun otherGridsStayValid() {
        // 5×6 grid (nMax 29): the same pure function must clamp and offset.
        val v = PerEyeParallax.perEyeViews(0.0, 5, 6, headCfg, eyeCfg)
        assertTrue(v.nRight > 14.5 && v.nLeft < 14.5)
        val edge = PerEyeParallax.perEyeViews(Math.toRadians(90.0), 5, 6, headCfg, eyeCfg)
        assertEquals(29.0, edge.nRight, EPS)
    }
}
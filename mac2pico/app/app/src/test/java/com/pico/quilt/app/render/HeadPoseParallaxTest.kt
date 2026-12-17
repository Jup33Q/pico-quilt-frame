package com.pico.quilt.app.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.cos

/**
 * HeadPoseParallaxTest — JVM tests for the M1.2 head-pose → n/roll mapping.
 * Mirrors the M0.1 invariants (horizontal moves n, vertical never does;
 * roll linear + clamped ±3°) plus the quaternion sign conventions that the
 * emulator head-injection verification (M1.2 acceptance) will confirm.
 */
class HeadPoseParallaxTest {

    private val cfg = HeadPoseParallax.Config() // ±18° yaw (2026-12-16 gain raise), ±25° pitch, ±3° roll, strength 1
    private val C = 7
    private val R = 8
    private val EPS = 1e-9

    // quaternion builders (unit quaternions)
    private fun qIdentity() = doubleArrayOf(0.0, 0.0, 0.0, 1.0)
    private fun qYawRight(deg: Double): DoubleArray {
        // head turned RIGHT = clockwise from above = negative rotation about +Y
        val h = Math.toRadians(deg) / 2
        return doubleArrayOf(0.0, -sin(h), 0.0, cos(h))
    }
    private fun qPitchUp(deg: Double): DoubleArray {
        val h = Math.toRadians(deg) / 2
        return doubleArrayOf(sin(h), 0.0, 0.0, cos(h))
    }

    // unpack helpers (fixed-parameter functions can't take a spread array)
    private fun dyaw(q: DoubleArray) = HeadPoseParallax.dyawRightFromQuat(q[0], q[1], q[2], q[3])
    private fun dup(q: DoubleArray) = HeadPoseParallax.dyUpFromQuat(q[0], q[1], q[2], q[3])
    private fun fwd(q: DoubleArray) = HeadPoseParallax.forwardFromQuat(q[0], q[1], q[2], q[3])

    @Test
    fun identityPoseIsCentreWithZeroRoll() {
        val q = qIdentity()
        assertEquals(0.0, dyaw(q), 1e-12)
        assertEquals(0.0, dup(q), 1e-12)
        val frame = HeadPoseParallax.fromHeadPose(0.0, 0.0, HeadPoseParallax.Calibration(), C, R, cfg)
        assertEquals(27.5, frame.n, EPS)
        assertEquals(0.0, frame.rollDeg, EPS)
    }

    @Test
    fun headRightMovesNUpHeadLeftMovesNDown() {
        // M0 alignment: pointer right ⇒ n increases. Head-right must too.
        val right = dyaw(qYawRight(10.0))
        assertTrue("head right ⇒ dyawRight > 0, got $right", right > 0)
        val left = dyaw(qYawRight(-10.0))
        assertTrue("head left ⇒ dyawRight < 0, got $left", left < 0)
        val nRight = HeadPoseParallax.viewNumberFromYaw(right, C, R, cfg)
        assertTrue(nRight > 27.5)
        val nLeft = HeadPoseParallax.viewNumberFromYaw(left, C, R, cfg)
        assertTrue(nLeft < 27.5)
    }

    @Test
    fun fullYawRangeReachesEndpoints() {
        // ±yawHalfRange (default ±18° since 2026-12-16 gain raise) at strength 1 ⇒ n = 0 / nMax
        val nLeft = HeadPoseParallax.viewNumberFromYaw(-cfg.yawHalfRangeRad, C, R, cfg)
        val nRight = HeadPoseParallax.viewNumberFromYaw(cfg.yawHalfRangeRad, C, R, cfg)
        assertEquals(0.0, nLeft, EPS)
        assertEquals(55.0, nRight, EPS)
        // beyond range clamps
        assertEquals(0.0, HeadPoseParallax.viewNumberFromYaw(-10.0, C, R, cfg), EPS)
        assertEquals(55.0, HeadPoseParallax.viewNumberFromYaw(10.0, C, R, cfg), EPS)
    }

    @Test
    fun verticalHeadMotionNeverMovesN() {
        // M0.1 rule: pitch changes roll but n stays put (calibrated at centre)
        val calib = HeadPoseParallax.Calibration()
        val base = HeadPoseParallax.fromHeadPose(0.1, 0.0, calib, C, R, cfg)
        for (pitch in listOf(-1.0, -0.3, 0.0, 0.3, 1.0)) {
            val f = HeadPoseParallax.fromHeadPose(0.1, pitch, calib, C, R, cfg)
            assertEquals("n must not move with pitch=$pitch", base.n, f.n, 0.0)
        }
        // and via the quaternion path: pure pitch rotations keep dyawRight = 0
        for (deg in listOf(-40.0, -10.0, 0.0, 10.0, 40.0)) {
            val q = qPitchUp(deg)
            assertEquals(0.0, dyaw(q), 1e-12)
        }
    }

    @Test
    fun rollLinearAndClamped() {
        // linear in pitch, ±maxRoll at ±pitchHalfRange
        assertEquals(0.0, HeadPoseParallax.rollDegFromPitch(0.0, cfg), EPS)
        assertEquals(
            cfg.maxRollDeg / 2,
            HeadPoseParallax.rollDegFromPitch(cfg.pitchHalfRangeRad / 2, cfg),
            EPS,
        )
        assertEquals(cfg.maxRollDeg, HeadPoseParallax.rollDegFromPitch(cfg.pitchHalfRangeRad, cfg), EPS)
        assertEquals(-cfg.maxRollDeg, HeadPoseParallax.rollDegFromPitch(-cfg.pitchHalfRangeRad, cfg), EPS)
        // clamped beyond
        assertEquals(3.0, HeadPoseParallax.rollDegFromPitch(10.0, cfg), EPS)
        assertEquals(-3.0, HeadPoseParallax.rollDegFromPitch(-10.0, cfg), EPS)
    }

    @Test
    fun lookingUpIsPositiveRoll() {
        // M0: pointer top = +maxRoll. Head-up must map to +roll.
        val up = dup(qPitchUp(15.0))
        assertTrue("head up ⇒ dyUp > 0, got $up", up > 0)
        val roll = HeadPoseParallax.rollDegFromPitch(up, cfg)
        assertTrue(roll > 0)
        val down = dup(qPitchUp(-15.0))
        assertTrue(HeadPoseParallax.rollDegFromPitch(down, cfg) < 0)
    }

    @Test
    fun calibrationShiftsCentre() {
        // calibrate with head turned 10° right: looking straight ahead again ⇒ n = centre
        val yawRight10 = dyaw(qYawRight(10.0))
        val calib = HeadPoseParallax.Calibration(yawRightRad = yawRight10)
        val frame = HeadPoseParallax.fromHeadPose(yawRight10, 0.0, calib, C, R, cfg)
        assertEquals(27.5, frame.n, EPS)
        // and from the calibrated pose, turning a further 10° right moves n up
        val frame2 = HeadPoseParallax.fromHeadPose(yawRight10 + cfg.yawHalfRangeRad / 3, 0.0, calib, C, R, cfg)
        assertTrue(frame2.n > frame.n)
    }

    @Test
    fun strengthScalesYawRange() {
        val strong = cfg.copy(strength = 2.0)
        // half the yaw range now covers the full sequence
        val n = HeadPoseParallax.viewNumberFromYaw(cfg.yawHalfRangeRad / 2, C, R, strong)
        assertEquals(55.0, n, EPS)
    }

    @Test
    fun forwardVectorIsUnitAndIdentityIsMinusZ() {
        val f = HeadPoseParallax.forwardFromQuat(0.0, 0.0, 0.0, 1.0)
        assertEquals(0.0, f[0], EPS)
        assertEquals(0.0, f[1], EPS)
        assertEquals(-1.0, f[2], EPS)
        // unit length for a sample rotation
        val q = qYawRight(37.0)
        val g = fwd(q)
        val len = abs(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
        assertTrue("forward must be unit, got $len", abs(len - 1.0) < 1e-9)
    }

    @Test
    fun dynamicGridFollowsNMax() {
        // 5×6 ⇒ nMax 29, centre 14.5; full-range endpoints follow the grid
        val nLeft = HeadPoseParallax.viewNumberFromYaw(-cfg.yawHalfRangeRad, 5, 6, cfg)
        val nRight = HeadPoseParallax.viewNumberFromYaw(cfg.yawHalfRangeRad, 5, 6, cfg)
        assertEquals(0.0, nLeft, EPS)
        assertEquals(29.0, nRight, EPS)
    }
}

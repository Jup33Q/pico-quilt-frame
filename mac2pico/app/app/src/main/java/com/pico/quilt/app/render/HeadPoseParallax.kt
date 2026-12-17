package com.pico.quilt.app.render

import com.pico.quilt.app.core.ParallaxCore
import com.pico.quilt.app.core.QuiltCore
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.min

/**
 * HeadPoseParallax — M1.2 head-pose → view-number / roll mapping for the
 * Spatial stage. Pure Kotlin (no SDK types): testable on the JVM.
 *
 * M0.1 semantics carried over from parallax.js (read-only truth source):
 *  - horizontal head motion moves the 1-D view number n ∈ [0, nMax];
 *  - vertical head motion NEVER moves n — it only drives the in-plane roll
 *    (±maxRollDeg, default 3°), the "hung on a wall" stand-in.
 *
 * M0 → M1 input mapping (documented in mac2pico/README.md):
 *  - M0 pointer dxRight [px]   ↔ M1 head yaw-right [rad]. The M0 strength-1
 *    "full canvas travel" is re-expressed as ±yawHalfRangeRad of comfortable
 *    head yaw (default ±18°, raised from ±30° on user request 2026-12-16:
 *    "左右视角差别不明显" — more view delta per degree of head yaw):
 *    strength s ⇒ k = s·nMax / yawHalfRangeRad per
 *    radian (M0: kx = s·nMax / canvasWidth per px).
 *  - M0 pointer dyUp [px]      ↔ M1 head pitch-up [rad]: roll = dyUp/(H/2)·max
 *    becomes dpitch/pitchHalfRangeRad·max (default ±25° ⇒ ±3°).
 *
 * Quaternion convention: right-handed, Y up, viewer forward = −Z at identity
 * (PICO Spatial stage convention). Sign calibration is verified against
 * `pico-cli emulator input` head injection in M1.2 (see PLAN acceptance).
 */
object HeadPoseParallax {

    data class Config(
        /**
         * Head yaw (rad, either side) that maps to the full 0..nMax range at
         * strength 1. Default ±18° (2026-12-16 user request: increase the
         * left/right view delta — was ±30°): at 7×8 the gain rises from
         * ~0.92 to ~1.53 views per degree, so small-to-medium head turns
         * show a clearly different view. This is THE tuning knob for
         * parallax sensitivity (smaller range = stronger effect).
         */
        val yawHalfRangeRad: Double = Math.toRadians(18.0),
        /** Head pitch (rad, up or down) that maps to ±maxRollDeg. */
        val pitchHalfRangeRad: Double = Math.toRadians(25.0),
        /** Roll clamp, degrees (M0 default ±3°). */
        val maxRollDeg: Double = 3.0,
        /** Parallax strength (M0 slider semantics: 1 = full range at half-range travel). */
        val strength: Double = 1.0,
    ) {
        init {
            require(yawHalfRangeRad > 0) { "yawHalfRangeRad must be > 0" }
            require(pitchHalfRangeRad > 0) { "pitchHalfRangeRad must be > 0" }
            require(maxRollDeg >= 0) { "maxRollDeg must be >= 0" }
        }
    }

    /** Calibration offsets (captured when tracking starts, like M0's calib centre). */
    data class Calibration(val yawRightRad: Double = 0.0, val pitchUpRad: Double = 0.0)

    /** View-space forward unit vector from a quaternion (x, y, z, w). */
    fun forwardFromQuat(x: Double, y: Double, z: Double, w: Double): DoubleArray {
        // R(q) · (0, 0, −1)
        val fx = -2.0 * (x * z + y * w)
        val fy = 2.0 * (x * w - y * z)
        val fz = 2.0 * x * x + 2.0 * y * y - 1.0
        return doubleArrayOf(fx, fy, fz)
    }

    /**
     * Head yaw expressed M0-style: radians RIGHT of the calibration centre
     * (head turned right ⇒ positive; identity ⇒ 0).
     */
    fun dyawRightFromQuat(x: Double, y: Double, z: Double, w: Double): Double {
        val f = forwardFromQuat(x, y, z, w)
        return atan2(f[0], -f[2])
    }

    /**
     * Head pitch expressed M0-style: radians UP from the calibration centre
     * (looking up ⇒ positive; identity ⇒ 0).
     */
    fun dyUpFromQuat(x: Double, y: Double, z: Double, w: Double): Double {
        val f = forwardFromQuat(x, y, z, w)
        return asin(min(1.0, maxOf(-1.0, f[1])))
    }

    /**
     * View number from head yaw-right offset (rad). Vertical input is
     * deliberately absent — vertical motion must never move n (M0.1 rule).
     */
    fun viewNumberFromYaw(
        dyawRightRad: Double,
        cols: Int,
        rows: Int,
        cfg: Config,
    ): Double {
        val last = ParallaxCore.nMax(cols, rows)
        val k = (cfg.strength * last) / cfg.yawHalfRangeRad
        return QuiltCore.clamp(
            ParallaxCore.centerViewNumber(cols, rows) + dyawRightRad * k,
            0.0,
            last.toDouble(),
        )
    }

    /** In-plane roll (degrees) from head pitch-up offset (rad); n stays put. */
    fun rollDegFromPitch(
        dyUpRad: Double,
        cfg: Config,
    ): Double = QuiltCore.clamp(
        (dyUpRad / cfg.pitchHalfRangeRad) * cfg.maxRollDeg,
        -cfg.maxRollDeg,
        cfg.maxRollDeg,
    )

    /** Combined per-frame mapping: n from yaw, roll from pitch (vertical never moves n). */
    data class HeadFrame(val n: Double, val rollDeg: Double)

    fun fromHeadPose(
        yawRightRad: Double,
        pitchUpRad: Double,
        calib: Calibration,
        cols: Int,
        rows: Int,
        cfg: Config,
    ): HeadFrame {
        val dyaw = yawRightRad - calib.yawRightRad
        val dpitch = pitchUpRad - calib.pitchUpRad
        return HeadFrame(
            n = viewNumberFromYaw(dyaw, cols, rows, cfg),
            rollDeg = rollDegFromPitch(dpitch, cfg),
        )
    }
}

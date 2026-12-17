package com.pico.quilt.app.render

import kotlin.math.atan

// ════════════════════════════════════════════════════════════════════════════
// ⚠️ PROTECTED — 双目视差 (binocular stereo) per-eye view math  ·  勿动
// ════════════════════════════════════════════════════════════════════════════
// Feeds content/StereoProbe.kt — the 双目视差 core the user verified working
// ("深度自然正确" / "现在好了", 2026-12-17). The per-eye pair (n_L, n_R)
// computed here is what gives the LEFT and RIGHT eyes DIFFERENT views = the
// binocular depth the user sees. DO NOT modify this mapping without explicit
// user approval — STOP and report first. Reuses (read-only) the M0 math
// HeadPoseParallax.viewNumberFromYaw; the per-eye OFFSET logic is protected.
// Marker dependency + full rules: see StereoProbe.kt banner + CODE_REVIEW §6.
// ════════════════════════════════════════════════════════════════════════════

/**
 * PerEyeParallax — per-eye view mapping for true binocular parallax
 * (HMD_EYE_DESIGN.md §3.5, user 2026-12-17 ruling "per-eye 视差").
 *
 * Hard boundary (M0 read-only): this layer ADDS a data source + applies the
 * EXISTING [HeadPoseParallax.viewNumberFromYaw] per eye — it does not write
 * or modify any M0 mapping maths (ParallaxCore / QuiltCore / HeadPoseParallax
 * stay untouched).
 *
 * P1 route (no eye-tracking native spike required, lands first):
 *   θ_eye = head yaw ± α,  α = atan((IPD/2) / viewDistance)
 *   n_eye = HeadPoseParallax.viewNumberFromYaw(θ_eye, cols, rows, cfg)
 *
 * Sign convention (calibration knob [Config.eyeSign]):
 *   The right eye sits IPD/2 to the RIGHT of the head centre. A lenticular
 *   quilt presents the view for a right-side observer at a right-side eye
 *   position, and the verified M0/M1 mapping is "viewed from the right ⇒
 *   higher n" (head-right ⇒ n up, M1.2 acceptance). So the right eye gets
 *   the head yaw shifted by +α and the left eye by −α:
 *     nRight = f(dyaw + α),  nLeft = f(dyaw − α)   (eyeSign = +1)
 *   If on-device stereo reads as inverted disparity (user headset check),
 *   flip [Config.eyeSign] to −1 — a one-parameter calibration change, no
 *   mapping maths touched.
 *
 * P2 route (after the native per-eye spike, HMD_EYE_DESIGN §4 route A):
 *   feed each eye's REAL gaze direction (Pxr_GetEyeTrackingData
 *   left/rightEyeGazeVector) into the same per-eye application point —
 *   the mapping below stays, only the θ_eye source changes.
 *
 * Magnitude note (7×8 grid, ±18° gain, IPD 65 mm, distance 1.75 m):
 *   α ≈ 1.064° ⇒ per-eye offset ≈ α·k ≈ 3.25 views, binocular spread
 *   nRight − nLeft ≈ 6.5 views (k = strength·nMax / yawHalfRangeRad).
 *   Near the n clamp edges both eyes saturate to the same view — stereo
 *   fades out there by design (clamping lives in viewNumberFromYaw).
 */
object PerEyeParallax {

    /**
     * Per-eye geometry calibration table (HMD_EYE_DESIGN §3.5 deliverable:
     * IPD / viewing distance / gain). Gain itself is NOT duplicated here —
     * the head mapping config ([HeadPoseParallax.Config], strength +
     * yawHalfRangeRad) is passed in per call, so there is a single source
     * of truth for the gain shared with the mono path.
     */
    data class Config(
        /**
         * Interpupillary distance in metres. Default 0.065 (65 mm, adult
         * average); the native spike probe (Pxr_GetEyeTrackingAutoIPD /
         * Pxr_GetPupilDistance, libopenxr_api.so) may supply the system
         * per-user IPD once verified on device.
         */
        val ipdMeters: Double = 0.065,
        /**
         * Viewing distance (metres) from the eyes to the frame plane. The
         * OS places the WindowContainer ~1.75 m ahead at gaze height
         * (QuiltFrameRenderer CONTENT ANCHOR note), so 1.75 m is the
         * shipped default; closer/farther viewing scales α inversely.
         */
        val viewDistanceMeters: Double = 1.75,
        /**
         * Right-eye offset sign (see class KDoc). +1 = right eye takes
         * dyaw + α (shipped); −1 inverts the pair (calibration remedy if
         * on-device stereo disparity reads inverted).
         */
        val eyeSign: Int = 1,
    ) {
        init {
            require(ipdMeters > 0) { "ipdMeters must be > 0" }
            require(viewDistanceMeters > 0) { "viewDistanceMeters must be > 0" }
            require(eyeSign == 1 || eyeSign == -1) { "eyeSign must be +1 or -1" }
        }
    }

    /** The per-eye view-number pair (S1 StereoImage SideBySide input order). */
    data class EyeViews(val nLeft: Double, val nRight: Double)

    /**
     * Geometric half-offset α (radians): the angle subtended by half the IPD
     * at the viewing distance. α = atan((IPD/2) / D).
     */
    fun eyeOffsetRad(cfg: Config): Double =
        atan((cfg.ipdMeters / 2.0) / cfg.viewDistanceMeters)

    /**
     * Per-eye view numbers from the calibration-corrected head yaw-right
     * offset (rad — the SAME dyaw the mono path feeds
     * [HeadPoseParallax.fromHeadPose], i.e. already minus the calibration
     * centre). Vertical head motion never enters (M0.1 rule: only roll).
     */
    fun perEyeViews(
        dyawRightRad: Double,
        cols: Int,
        rows: Int,
        headCfg: HeadPoseParallax.Config,
        eyeCfg: Config = Config(),
    ): EyeViews {
        val a = eyeOffsetRad(eyeCfg)
        // eyeSign flips WHICH eye takes +α (the pair swaps); both eyes ride
        // the same mono mapping, offset symmetrically about dyaw.
        val nRight = HeadPoseParallax.viewNumberFromYaw(
            dyawRightRad + eyeCfg.eyeSign * a, cols, rows, headCfg,
        )
        val nLeft = HeadPoseParallax.viewNumberFromYaw(
            dyawRightRad - eyeCfg.eyeSign * a, cols, rows, headCfg,
        )
        return EyeViews(nLeft = nLeft, nRight = nRight)
    }

    /**
     * Convenience for the S1 probe / diagnostics: the binocular spread
     * nRight − nLeft in views (≥ 0 for eyeSign +1 away from the clamp
     * edges). 0 ⇒ both eyes show the same view (no stereo, e.g. clamped).
     */
    fun spreadViews(views: EyeViews): Double = views.nRight - views.nLeft
}
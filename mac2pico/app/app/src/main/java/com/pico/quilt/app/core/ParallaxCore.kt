package com.pico.quilt.app.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * ParallaxCore — 1:1 Kotlin port of m0-web-demo `parallax.js` (M0.1 semantics).
 *
 * Truth source (READ-ONLY, do not edit to "fix" anything here):
 *   m0-web-demo/quilt_frame/priv/static/assets/js/parallax.js
 *
 * Semantic model (horizontal-only lenticular parallax):
 *   - A quilt is a horizontal-only lenticular raster, NOT a microlens array.
 *   - The C×R tile grid is the storage layout of a 1-D view-number sequence:
 *       n ∈ [0, nMax],  nMax = cols*rows − 1   (dynamic).
 *   - canonical placement: view n at view-space (i = n % C, j = n / C from
 *     bottom); raster (rc, rr) = (i, R−1−j); view 0 is the bottom-left tile.
 *   - flipX mirrors columns within each row; flipY mirrors the row counting
 *     direction; both = 180° variant = reversed playback.
 *   - Horizontal pose → n (strength 1 = full canvas travel ↔ 0..nMax).
 *   - Vertical pose NEVER moves n; it only drives an in-plane roll (±maxRollDeg,
 *     default 3°) — the "hung on a wall" stand-in.
 *
 * Golden vectors: mac2pico/vectors/vectors.json (replayed by GoldenVectorsTest).
 *
 * Audit note (CODE_REVIEW.md B5, 2026-12-16): a few functions below
 * (poseToViewNumber, rollFromPose, nearestAt, sampleAt, crosshairAt,
 * rasterCellViewNumber) have no production caller — the app's runtime path
 * is HeadPoseParallax (rad-based yaw→n / pitch→roll) + blendAt +
 * viewNumberToRaster. They are deliberately KEPT: this object is a 1:1 port
 * of parallax.js and the golden-vector replay covers every public function;
 * pruning any of them would break the port-completeness contract.
 */
object ParallaxCore {

    /** flips object semantics from parallax.js ({x, y}, nullable = no flips). */
    data class Flips(val x: Boolean = false, val y: Boolean = false) {
        companion object {
            val NONE = Flips(false, false)
            val MIRROR_X = Flips(true, false)
            val MIRROR_Y = Flips(false, true)
            val BOTH = Flips(true, true)
        }
    }

    /** Last view number of a grid. Dynamic: any cols×rows layout. */
    fun nMax(cols: Int, rows: Int): Int = cols * rows - 1

    /** viewNumberToRaster result: view-space (i, j) and raster-space (rc, rr). */
    data class ViewRaster(val i: Int, val j: Int, val rc: Int, val rr: Int)

    /**
     * Integer view number → its cell in VIEW space (i, j) and RASTER space (rc, rr).
     * j counts rows FROM THE BOTTOM (canonical); rr counts rows FROM THE TOP.
     * Out-of-range n is clamped (round-then-clamp, like JS).
     */
    fun viewNumberToRaster(n: Double, cols: Int, rows: Int, flips: Flips?): ViewRaster {
        val last = nMax(cols, rows).toDouble()
        val nn = QuiltCore.clamp(jsRound(n), 0.0, last)
        val i = (nn % cols.toDouble()).toInt() // view column from the left
        val j = floor(nn / cols.toDouble()).toInt() // view row from the bottom
        return ViewRaster(
            i = i,
            j = j,
            rc = if (flips?.x == true) cols - 1 - i else i,
            rr = if (flips?.y == true) j else rows - 1 - j,
        )
    }

    /**
     * View-number LABEL for a RASTER cell (inspector labels / click-to-jump).
     * Inverts viewNumberToRaster on integers.
     */
    fun rasterCellViewNumber(rc: Int, rr: Int, cols: Int, rows: Int, flips: Flips?): Int {
        val i = if (flips?.x == true) cols - 1 - rc else rc // view column
        val j = if (flips?.y == true) rr else rows - 1 - rr // view row-from-bottom
        return j * cols + i
    }

    /** Neutral (centre) view number: the middle of [0, nMax]. */
    fun centerViewNumber(cols: Int, rows: Int): Double = nMax(cols, rows) / 2.0

    /** poseToViewNumber input object (JS destructures; extra fields ignored). */
    data class PoseInput(
        val dxRight: Double,
        val canvasWidth: Double,
        val strength: Double,
        val cols: Int,
        val rows: Int,
        /** Accepted for signature compatibility ONLY — vertical input never moves n. */
        val dyUp: Double? = null,
        /** Accepted for signature compatibility ONLY — unused by the mapping. */
        val canvasHeight: Double? = null,
    )

    /**
     * Horizontal head-pose offset (px rightwards of the calibration centre) →
     * continuous view number, clamped to [0, nMax].
     *
     * There is deliberately NO vertical input: vertical motion must never move n.
     *
     * M0 px-based original (golden-vector replay only); the app drives n via
     * HeadPoseParallax.viewNumberFromYaw (rad-based, same k semantics).
     */
    fun poseToViewNumber(o: PoseInput): Double {
        val last = nMax(o.cols, o.rows)
        val kx = (o.strength * last) / max(1.0, o.canvasWidth)
        return QuiltCore.clamp(centerViewNumber(o.cols, o.rows) + o.dxRight * kx, 0.0, last.toDouble())
    }

    /** rollFromPose input object. */
    data class RollInput(
        val dyUp: Double,
        val canvasHeight: Double,
        val maxRollDeg: Double,
    )

    /**
     * Vertical head-pose offset (px upwards of the calibration centre) → in-plane
     * roll in DEGREES, clamped to ±maxRollDeg. Top edge = +maxRollDeg, bottom
     * edge = −maxRollDeg, centre = 0. The view number stays put.
     */
    fun rollFromPose(o: RollInput): Double {
        val half = max(1.0, o.canvasHeight / 2.0)
        return QuiltCore.clamp((o.dyUp / half) * o.maxRollDeg, -o.maxRollDeg, o.maxRollDeg)
    }

    /** One sampled raster cell with its blend weight. */
    data class BlendCell(val n: Int, val rc: Int, val rr: Int, val w: Double)

    /** blendAt / sampleAt result. */
    data class BlendResult(val n: Double, val cells: List<BlendCell>, val dominant: BlendCell)

    /**
     * 1-D blend: the two neighbouring view numbers around n with their weights,
     * each resolved to a RASTER cell. Weights sum to 1; at nMax the second cell
     * duplicates the first with weight 0 (harmless — the renderer skips w<=0).
     */
    fun blendAt(n: Double, cols: Int, rows: Int, flips: Flips?): BlendResult {
        val last = nMax(cols, rows).toDouble()
        val nn = QuiltCore.clamp(n, 0.0, last)
        val i0 = floor(nn)
        val fu = nn - i0
        val i1 = min(i0 + 1.0, last)

        val cells = listOf(
            BlendCell(i0.toInt(), 0, 0, 1.0 - fu),
            BlendCell(i1.toInt(), 0, 0, fu),
        ).map { c ->
            val vr = viewNumberToRaster(c.n.toDouble(), cols, rows, flips)
            BlendCell(c.n, vr.rc, vr.rr, c.w)
        }

        var dominant = cells[0]
        for (c in cells) if (c.w > dominant.w) dominant = c

        return BlendResult(nn, cells, dominant)
    }

    /**
     * Nearest-neighbour sample: the single closest view number.
     * Shape is identical to a BlendCell ({n, rc, rr, w=1}).
     */
    fun nearestAt(n: Double, cols: Int, rows: Int, flips: Flips?): BlendCell {
        val last = nMax(cols, rows).toDouble()
        val nn = QuiltCore.clamp(jsRound(n), 0.0, last)
        val vr = viewNumberToRaster(nn, cols, rows, flips)
        return BlendCell(nn.toInt(), vr.rc, vr.rr, 1.0)
    }

    /**
     * Unified sampling entry point. mode: "bilinear" | "nearest"
     * (any other string falls through to blend, exactly like the JS original).
     */
    fun sampleAt(n: Double, cols: Int, rows: Int, flips: Flips?, mode: String): BlendResult {
        if (mode == "nearest") {
            val d = nearestAt(n, cols, rows, flips)
            return BlendResult(d.n.toDouble(), listOf(d), d)
        }
        return blendAt(n, cols, rows, flips)
    }

    /** crosshairAt result: continuous raster-cell position along the 1-D path. */
    data class Crosshair(val rc: Double, val rr: Double)

    /**
     * Continuous inspector cross-hair position in raster cell units (no +0.5
     * cell-centring here; the renderer adds that): linear interpolation between
     * the two blend cells' raster positions, i.e. along the 1-D playback path.
     */
    fun crosshairAt(n: Double, cols: Int, rows: Int, flips: Flips?): Crosshair {
        val s = blendAt(n, cols, rows, flips)
        val a = s.cells[0]
        val b = s.cells.getOrNull(1) ?: a
        val fu = s.n - floor(s.n)
        return Crosshair(
            rc = a.rc + (b.rc - a.rc) * fu,
            rr = a.rr + (b.rr - a.rr) * fu,
        )
    }

    // ── JS number semantics helpers ──────────────────────────────────────────

    /**
     * Exact re-implementation of JS Math.round: closest integer, ties toward
     * +∞, NaN/±0/±Inf pass through, and NO floor(x+0.5) artifact
     * (e.g. 0.49999999999999994 → 0, matching V8).
     */
    internal fun jsRound(x: Double): Double {
        if (x.isNaN() || x == 0.0 || x.isInfinite()) return x
        return if (x >= 0.0) {
            val i = floor(x)
            if (x - i >= 0.5) i + 1.0 else i
        } else {
            val i = ceil(x)
            if (i - x > 0.5) i - 1.0 else i
        }
    }
}

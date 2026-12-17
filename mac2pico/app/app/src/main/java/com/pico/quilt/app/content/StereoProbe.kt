package com.pico.quilt.app.content

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap
import com.pico.quilt.app.core.ParallaxCore
import com.pico.quilt.app.net.QuiltManifest
import com.pico.quilt.app.render.HeadPoseParallax
import com.pico.quilt.app.render.PerEyeParallax
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

// ════════════════════════════════════════════════════════════════════════════
// ⚠️ PROTECTED — 双目视差 (binocular / per-eye stereo parallax) core  ·  勿动
// ════════════════════════════════════════════════════════════════════════════
// User-accepted WORKING feature: verified "深度自然正确" (2026-12-17) and
// re-confirmed "现在好了" (2026-12-17 14:3x) on device PB3210MGLC040371B.
// Rules for any future change (treat it like the M0 read-only core):
//   1. DO NOT modify / refactor / delete the logic below without explicit
//      user approval — if a change seems necessary, STOP and report first.
//   2. HARD DEPENDENCY on the marker file `files/demo-stereo.txt`: the effect
//      renders ONLY while that marker exists. Deleting it DISABLES the stereo
//      — this is exactly how it was accidentally lost once (marker cleanup at
//      a previous session's 收工). NEVER delete demo-stereo.txt while this
//      feature is wanted (unlike the other demo-* markers, this one is a
//      PRODUCT dependency, not a throwaway test hook).
//   3. Sibling protected pieces: render/PerEyeParallax.kt (the per-eye view
//      math feeding n_L/n_R) and the "stereo" AttachmentPanel + poll loop in
//      QuiltFrameStage.kt.
// Registry: CODE_REVIEW.md §6「受保护代码」. Ops pitfall: pico-quilt-ops §4.
// ════════════════════════════════════════════════════════════════════════════

/**
 * StereoProbe — shared S1 stereo-probe machinery (HMD_EYE_DESIGN §3.5 /
 * ACTIVATION §1-4): the per-eye (n_left, n_right) view pair → SideBySide
 * composite consumed by the Shared Space probe panel (QuiltFrameStage).
 * (The Full Space immersive probe that once shared this machinery was
 * REMOVED 2026-12-17 — user ruling: the stereo product container is Shared
 * Space only; see CODE_REVIEW §6.)
 *
 * v3 (2026-12-17, per-eye upgrade): the v2 static ±1 pair is replaced by the
 * DYNAMIC per-eye pair from [PerEyeParallax] (P1: head yaw ± IPD geometric
 * offset). Each half stays a SINGLE raster view cell (probe semantics: no
 * grid mosaic, no whole-image displacement) — cell extraction reuses
 * [ParallaxCore.viewNumberToRaster] (M0 maths, read-only).
 *
 * Pipeline (unchanged from v2): region-decode the two cells → SideBySide
 * canvas (left-eye cell | right-eye cell, native cell aspect) → PNG bytes →
 * [decodeToImageBitmap] (the PICO compose fork ui-graphics 2.2.3 has no
 * ImageBitmap(Bitmap) factory). StereoImage(TextureLayout.SideBySide) then
 * presents the halves PER-EYE — user-verified on device 2026-12-17
 * ("深度自然正确"): each eye receives its half across the WHOLE panel, so the
 * panel must carry the single-tile aspect (a 2×-wide panel stretched every
 * per-eye view 2× horizontally — the "变形" report). The Shared Space probe
 * sits at the frame opening ("相框照片纸" position, replacing the pasted
 * texture for the probe phase); the immersive probe repeats it in Full Space.
 * JPEG q85 + per-view half-decode cache keep rebuilds ~30 ms on oscillation
 * hits (user feedback "慢" ×2 drove both).
 *
 * Stale-cache invalidation (2026-12-17, user-reported bug "切换 quilt 后立体
 * 视图不跟着换"): both caches are keyed by VIEW NUMBER only and survive a
 * quilt switch — with a still head the per-eye pair is unchanged, so the old
 * quilt's composite/tiles kept serving after a switch. [invalidateCache] is
 * therefore called by the stage's poll effect on every quilt change; an
 * [cacheEpoch] counter makes in-flight builds from the PREVIOUS quilt unable
 * to repopulate the caches (or hand a stale bitmap back to the caller).
 */
object StereoProbe {

    /** Marker file gating the probe panels (run-as write/delete; 收工删). */
    const val MARKER_FILE = "demo-stereo.txt"

    /**
     * Minimum rebuild interval (ms) — diagnostic rate limit, not product.
     * 120 ms (2026-12-17 user feedback "慢" ×2): the per-view half-decode
     * cache below makes oscillation hits ~30 ms (composite+JPEG only), so the
     * gate is the only deliberate limiter left.
     */
    const val MIN_REBUILD_INTERVAL_MS = 120L

    /** Polling period (ms) for the dynamic pair loops in both stages. */
    const val POLL_INTERVAL_MS = 100L

    /** Composite cache bound (per stage): pair key → SideBySide bitmap. */
    private const val COMPOSITE_CACHE = 3

    /** pair (nLeft, nRight) → cached composite (LRU, head oscillation hits). */
    private val compositeCache = object : LinkedHashMap<Pair<Int, Int>, ImageBitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, ImageBitmap>): Boolean =
            size > COMPOSITE_CACHE
    }

    /**
     * Per-view decoded half cache (LRU): view n → half-res tile bitmap.
     * Head oscillation revisits views ⇒ only the (cheap) composite+JPEG runs
     * on hits; a one-way sweep still pays the region decode per new view.
     */
    private const val HALF_CACHE = 8
    private val halfCache = object : LinkedHashMap<Int, android.graphics.Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, android.graphics.Bitmap>): Boolean =
            size > HALF_CACHE
    }

    // ── stale-cache invalidation (2026-12-17 §1 fix; user-approved change to
    // protected code — visual semantics untouched, only cache lifetime) ──────
    // WHY one lock for both caches + the epoch: the epoch must be read and
    // the caches mutated atomically with respect to [invalidateCache], and a
    // single lock keeps the two maps consistent without nested-lock ordering
    // hazards (the previous per-map locks never nested, but the epoch check
    // spans both maps).
    private val cacheLock = Any()

    /**
     * Cache generation counter. Bumped by [invalidateCache]; a [buildBitmap]
     * captures it at entry and discards its result (and skips every cache
     * insert) when it no longer matches — an in-flight build started for the
     * PREVIOUS quilt can neither repopulate the caches nor hand its stale
     * bitmap back to the (already-cancelled) poll loop.
     */
    private var cacheEpoch = 0

    /**
     * Drop ALL cached composites/halves — call whenever the active quilt
     * changes. WHY not recycle(): the composites are compose ImageBitmaps
     * with no public recycle, and a composite may still be bound to the
     * StereoImage texture while a half bitmap may be mid-composite in an
     * in-flight build (recycling either would crash the renderer). Dropping
     * the references is enough for the memory goal: the previous quilt's
     * bitmaps are no longer PINNED by the module-level caches and get freed
     * by GC once their last user lets go ("同时只驻当前 quilt" principle).
     */
    fun invalidateCache() {
        synchronized(cacheLock) {
            cacheEpoch++
            compositeCache.clear()
            halfCache.clear()
        }
        android.util.Log.i("QuiltFrame", "stereo cache invalidated (quilt switch, epoch=${currentEpoch()})")
    }

    /** Diagnostic/test view of the two cache sizes (composite, half). */
    internal fun cacheSizes(): Pair<Int, Int> = synchronized(cacheLock) {
        compositeCache.size to halfCache.size
    }

    private fun currentEpoch(): Int = synchronized(cacheLock) { cacheEpoch }

    /**
     * Per-eye integer view pair for the probe, from the calibration-corrected
     * head yaw (rad). NaN dyaw (no pose yet) ⇒ null (caller keeps the last
     * pair / shows nothing). Rounding + clamping to [0, nMax] happen inside
     * viewNumberToRaster at decode time; the ints here are the change-gate.
     */
    fun perEyeIntPair(
        dyawRightRad: Double,
        cols: Int,
        rows: Int,
        headCfg: HeadPoseParallax.Config,
        eyeCfg: PerEyeParallax.Config = PerEyeParallax.Config(),
    ): Pair<Int, Int>? {
        if (dyawRightRad.isNaN()) return null
        val v = PerEyeParallax.perEyeViews(dyawRightRad, cols, rows, headCfg, eyeCfg)
        return Pair(v.nLeft.roundToInt(), v.nRight.roundToInt())
    }

    /**
     * BACKGROUND thread: build the SideBySide probe bitmap for one (nLeft,
     * nRight) view pair. Returns null on any decode/compose failure (logged).
     */
    suspend fun buildBitmap(
        file: java.io.File,
        manifest: QuiltManifest,
        flips: ParallaxCore.Flips?,
        nLeft: Int,
        nRight: Int,
    ): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching {
            // Capture the cache generation BEFORE any cache access: if a quilt
            // switch invalidates the caches while this build runs (decode takes
            // ~0.5-1 s for a cold pair), every insert below is skipped and the
            // final result is discarded as stale (see [cacheEpoch]).
            val epoch = currentEpoch()
            synchronized(cacheLock) {
                compositeCache[nLeft to nRight]?.let { return@runCatching it }
            }
            val cols = manifest.cols
            val rows = manifest.rows
            val tw = manifest.tileWidth
            val th = manifest.tileHeight
            val leftCell = ParallaxCore.viewNumberToRaster(nLeft.toDouble(), cols, rows, flips)
            val rightCell = ParallaxCore.viewNumberToRaster(nRight.toDouble(), cols, rows, flips)
            android.util.Log.i(
                "QuiltFrame",
                "stereo v3 L=$nLeft@(${leftCell.rc},${leftCell.rr}) " +
                    "R=$nRight@(${rightCell.rc},${rightCell.rr}) spread=${nRight - nLeft}",
            )
            val decoder = android.graphics.BitmapRegionDecoder.newInstance(file.absolutePath, false)
                ?: return@runCatching null
            // Half-res decode (inSampleSize=2): the probe is diagnostic —
            // halving cuts decode cost ~4× (user feedback "慢"). Per-view
            // LRU cache: oscillation hits skip the decode entirely.
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
            fun halfFor(n: Int, cell: ParallaxCore.ViewRaster): android.graphics.Bitmap? {
                synchronized(cacheLock) { halfCache[n]?.let { return it } }
                val bmp = decoder.decodeRegion(
                    android.graphics.Rect(
                        cell.rc * tw, cell.rr * th,
                        (cell.rc + 1) * tw, (cell.rr + 1) * th,
                    ),
                    opts,
                ) ?: return null
                // Epoch-guarded insert: a build orphaned by invalidateCache()
                // must not repopulate the caches for the NEW quilt.
                synchronized(cacheLock) {
                    if (epoch == cacheEpoch) halfCache[n] = bmp
                }
                return bmp
            }
            val leftBmp = halfFor(nLeft, leftCell) ?: return@runCatching null
            val rightBmp = halfFor(nRight, rightCell) ?: return@runCatching null
            // Neighbourhood prefetch (±2 views each eye): a moderate head
            // sweep revisits prefetched views ⇒ cache hits instead of decodes.
            // Fast sweeps still outrun half-res JPEG decode (~0.5-1 s/pair) —
            // the smooth product path is per-eye material on the opening
            // (next phase: ShaderGraphMaterial + Camera Index Switch over the
            // renderer's tile-texture pipeline), not bitmap round-trips.
            val last = ParallaxCore.nMax(cols, rows)
            for (n in intArrayOf(nLeft - 2, nLeft + 2, nRight - 2, nRight + 2)) {
                if (n in 0..last) {
                    val vr = ParallaxCore.viewNumberToRaster(n.toDouble(), cols, rows, flips)
                    halfFor(n, vr)
                }
            }
            // SideBySide: left-eye cell | right-eye cell (native cell aspect).
            val out = android.graphics.Bitmap.createBitmap(
                leftBmp.width * 2, leftBmp.height, android.graphics.Bitmap.Config.ARGB_8888,
            )
            val canvas = android.graphics.Canvas(out)
            canvas.drawBitmap(leftBmp, 0f, 0f, null)
            canvas.drawBitmap(rightBmp, leftBmp.width.toFloat(), 0f, null)
            val baos = java.io.ByteArrayOutputStream()
            // JPEG q85 (not PNG): the probe is diagnostic — JPEG compress +
            // decode is ~3-5× faster on-device, cutting the rebuild chain
            // (user feedback "慢" 2026-12-17). Half-res + cache on top.
            out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
            val bmp = baos.toByteArray().decodeToImageBitmap()
            synchronized(cacheLock) {
                if (epoch != cacheEpoch) {
                    // Stale build (quilt switched mid-decode): hand nothing
                    // back so the cancelled poll loop cannot assign an old
                    // quilt's bitmap to stereoBitmap.
                    android.util.Log.i("QuiltFrame", "stereo build discarded as stale (epoch $epoch → $cacheEpoch)")
                    return@runCatching null
                }
                compositeCache[nLeft to nRight] = bmp
            }
            bmp
        }.onFailure {
            android.util.Log.w("QuiltFrame", "stereo probe v3 bitmap failed: ${it.message}")
        }.getOrNull()
    }

    /**
     * Change-gate helper: true when the pair changed enough to warrant a
     * rebuild (any integer cell differs). Kept pure for testability.
     */
    fun pairChanged(prev: Pair<Int, Int>?, next: Pair<Int, Int>?): Boolean =
        prev == null || next == null || prev.first != next.first || prev.second != next.second
}

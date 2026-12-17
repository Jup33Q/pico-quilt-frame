package com.pico.quilt.app.core

import com.pico.quilt.app.net.MiniJson

/**
 * VariantRegistry — quilt stitch-direction registry (M1.3, user constraint ②).
 *
 * Truth source: mac2pico/quilt-variants.json (produced by
 * mac2pico/tools/detect-variant.py: source-frame ↔ quilt-tile cosine matching
 * with 4 candidate permutations; 8/8 exact=56/56, margin 0.48). The app reads
 * a copy bundled in assets/quilt-variants.json; VariantRegistryTest asserts the
 * asset copy is byte-identical to the truth file.
 *
 * View-order truth (user decision 2026-12-16): playback order follows the
 * drift-viewer forward order (= source frame numbers ascending); some images in
 * ~/Desktop/images were stitched with the order reversed. The registry records
 * which variant each quilt was stitched as.
 *
 * ⚠️ APP-FLIPS RULING (user, 2026-12-17 15:1x): reversed180 is a PRODUCTION-
 * SIDE remedy — the drawthings video generation had the reference images'
 * left/right viewpoints swapped, and the reverse stitch compensated for it,
 * so the FINAL quilt image is already in correct canonical order. Applying
 * app-level flips to it would DOUBLE-correct (mirror + reverse the playback
 * = the user-reported "有些图像的左右视差收到了rev标注的影响" inverted
 * stereo). Therefore REVERSED180 ⇒ Flips.NONE: every quilt renders
 * canonically, rev and non-rev alike. The registry itself stays as the
 * detection record (audit); detect-variant.py's permutation results remain
 * valid facts about the STITCHING, not instructions for the app.
 *
 * App flips mapping (post-ruling):
 *
 *   canonical    → Flips.NONE
 *   reversed180  → Flips.NONE   (production-side remedy already baked in;
 *                               user ruling 2026-12-17 — do NOT re-correct)
 *   colflip      → Flips.MIRROR_X
 *   topfirst     → Flips.MIRROR_Y
 *
 * Unknown quilt names fall back to canonical (NONE) and are logged — M0
 * README: "direction is not hardcoded; calibrate with X/Y flip if wrong".
 */
object VariantRegistry {

    enum class Variant { CANONICAL, REVERSED180, COLFLIP, TOPFIRST }

    /**
     * Parse the registry JSON object {name: variant}. Unknown variant strings
     * are skipped (logged by the caller's data, not here — pure function).
     */
    fun parse(json: String): Map<String, Variant> {
        val o = MiniJson.parseObject(json)
        val out = LinkedHashMap<String, Variant>()
        for ((k, v) in o) {
            val variant = when ((v as? String)?.lowercase()) {
                "canonical" -> Variant.CANONICAL
                "reversed180" -> Variant.REVERSED180
                "colflip" -> Variant.COLFLIP
                "topfirst" -> Variant.TOPFIRST
                else -> null
            } ?: continue
            out[k] = variant
        }
        return out
    }

    /**
     * Variant → M0.1 flips (HANDOFF §3 mapping table, amended by the
     * 2026-12-17 app-flips ruling — see module KDoc). Null variant =
     * canonical. REVERSED180 ⇒ NONE: the reverse stitch was a production
     * remedy; the final quilt is already canonical and must NOT be
     * double-corrected.
     */
    fun flipsFor(variant: Variant?): ParallaxCore.Flips = when (variant) {
        Variant.REVERSED180 -> ParallaxCore.Flips.NONE
        Variant.COLFLIP -> ParallaxCore.Flips.MIRROR_X
        Variant.TOPFIRST -> ParallaxCore.Flips.MIRROR_Y
        else -> ParallaxCore.Flips.NONE
    }

    /** Registry lookup + flips for a quilt file name (canonical fallback). */
    fun flipsForName(name: String, registry: Map<String, Variant>): ParallaxCore.Flips =
        flipsFor(registry[name])
}

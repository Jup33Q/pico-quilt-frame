package com.pico.quilt.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * VariantRegistryTest — M1.3 variant-registry wiring (user constraint ②).
 *
 * Truth source: mac2pico/quilt-variants.json (detect-variant.py output,
 * 8/8 exact=56/56). The app bundles a copy in assets/quilt-variants.json;
 * this test asserts the copy is byte-identical to the truth file and that
 * the parse/mapping table matches the HANDOFF §3 decision AMENDED by the
 * 2026-12-17 app-flips ruling (reversed180 = production-side remedy, the
 * final quilt is already canonical — do NOT double-correct):
 *   canonical→NONE, reversed180→NONE (ruling), colflip→MIRROR_X,
 *   topfirst→MIRROR_Y.
 */
class VariantRegistryTest {

    private fun truthFile(): File =
        File(System.getProperty("variants.path") ?: "../quilt-variants.json")

    private fun assetCopy(): File =
        File("src/main/assets/quilt-variants.json")

    @Test
    fun assetCopyIsIdenticalToTruthSource() {
        val truth = truthFile()
        val asset = assetCopy()
        assertTrue("truth registry missing: ${truth.absolutePath}", truth.isFile)
        assertTrue("asset registry missing: ${asset.absolutePath}", asset.isFile)
        assertEquals(
            "assets/quilt-variants.json must be byte-identical to mac2pico/quilt-variants.json",
            truth.readBytes().contentEquals(asset.readBytes()), true,
        )
    }

    @Test
    fun parsesTruthRegistryWithExpectedVariants() {
        val reg = VariantRegistry.parse(truthFile().readText())
        assertEquals(15, reg.size)
        // HANDOFF §3: reversed180 = these four (style-contract among them)
        val reversed = reg.filter { it.value == VariantRegistry.Variant.REVERSED180 }.keys
        assertEquals(
            setOf(
                "到末帧之间-s221918974_qs7x8a0.56.jpg",
                "style-contract_qs7x8a0.56.jpg",
                "十八条礁鱼保持原位-s4183097022_qs7x8a0.56.jpg",
                "这是一个多层立体剪纸场景-s2275588334_qs7x8a0.56.jpg",
            ),
            reversed,
        )
        val canonical = reg.filter { it.value == VariantRegistry.Variant.CANONICAL }.keys
        assertEquals(
            setOf(
                "到末帧之间-s804198892_qs7x8a0.56.jpg",
                "到末帧之间-s3635941963_qs7x8a0.56.jpg",
                "single-continuous-shot-same-s1057302219_qs7x8a0.56.jpg",
                "第一人称竞速座舱视角-s3413350426_qs7x8a0.56.jpg",
                // 2026-12-16 desktop .hop batch: sidecar viewOrderReversed=false
                "christmas_depth_qs7x8a0.56.png",
                "colored-pencil-illustration-style_qs7x8a0.56.jpg",
                "dreamy-shadertoy-inspired-fantasy_qs7x8a0.56.jpg",
                "steampunk-anime-style_qs7x8a0.56.jpg",
                // 2026-12-16 desktop .hop batch (unique image renamed with the
                // standard suffix per user instruction): sidecar viewOrderReversed=false
                "DepthGenDemo1_qs7x8a0.56.jpg",
                // 2026-12-16 hop-extraction folder cleanup: rescued subject_gs
                // quilts (2016×4096 = 288×512 tile, third tier); sidecars
                // viewOrderReversed=false. "(1)" copy renamed to -2 (space+(1)
                // would break the sender's suffix regex).
                "subject_gs_qs7x8a0.56.jpg",
                "subject_gs-2_qs7x8a0.56.jpg",
            ),
            canonical,
        )
    }

    @Test
    fun variantToFlipsMappingMatchesHandoff() {
        assertEquals(ParallaxCore.Flips.NONE, VariantRegistry.flipsFor(VariantRegistry.Variant.CANONICAL))
        // User ruling 2026-12-17 15:1x: reversed180 is a production-side
        // remedy (drawthings reference viewpoints were swapped; the reverse
        // stitch compensated) — the FINAL quilt is already canonical, so the
        // app must NOT apply flips (doing so double-corrects ⇒ inverted
        // playback / left-right-reversed stereo).
        assertEquals(ParallaxCore.Flips.NONE, VariantRegistry.flipsFor(VariantRegistry.Variant.REVERSED180))
        assertEquals(ParallaxCore.Flips.MIRROR_X, VariantRegistry.flipsFor(VariantRegistry.Variant.COLFLIP))
        assertEquals(ParallaxCore.Flips.MIRROR_Y, VariantRegistry.flipsFor(VariantRegistry.Variant.TOPFIRST))
        // null variant = canonical fallback
        assertEquals(ParallaxCore.Flips.NONE, VariantRegistry.flipsFor(null))
    }

    @Test
    fun unknownNameFallsBackToCanonical() {
        val reg = VariantRegistry.parse(truthFile().readText())
        assertEquals(ParallaxCore.Flips.NONE, VariantRegistry.flipsForName("no-such-quilt_qs1x1a1.0.jpg", reg))
        // registry entries resolve through the same mapping
        // style-contract is REVERSED180 in the registry ⇒ NONE per the
        // 2026-12-17 ruling (was BOTH before — the double-correction bug).
        assertEquals(
            ParallaxCore.Flips.NONE,
            VariantRegistry.flipsForName("style-contract_qs7x8a0.56.jpg", reg),
        )
    }

    @Test
    fun parseSkipsUnknownVariantStringsAndIsCaseInsensitive() {
        val reg = VariantRegistry.parse(
            """{"a_qs1x1a1.0.jpg":"reversed180","b.jpg":"COLFLIP","c.jpg":"nonsense","d.jpg":42}""",
        )
        assertEquals(2, reg.size)
        assertEquals(VariantRegistry.Variant.REVERSED180, reg["a_qs1x1a1.0.jpg"])
        assertEquals(VariantRegistry.Variant.COLFLIP, reg["b.jpg"])
    }
}

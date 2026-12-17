package com.pico.quilt.app.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WoodTexturesTest — JVM tests for the procedural wood-grain math behind the
 * §2 PBR frame material (anisotropy approximation: horizontally stretched
 * grain ⇒ cross-grain gradients dominate ⇒ grain-aligned highlight).
 */
class WoodTexturesTest {

    @Test
    fun heightIsInRangeAndDeterministic() {
        for (i in 0 until 64) {
            val x = i / 64.0
            val y = ((i * 7) % 64) / 64.0
            val h = WoodTextures.heightAt(x, y)
            assertTrue("height in [0,1], got $h", h >= 0.0 && h <= 1.0)
            assertEquals(h, WoodTextures.heightAt(x, y), 0.0) // deterministic
        }
    }

    @Test
    fun noiseIsSmoothAndBounded() {
        var prev = WoodTextures.valueNoise(0.0, 0.0)
        for (i in 1..200) {
            val v = WoodTextures.valueNoise(i * 0.05, i * 0.03)
            assertTrue(v >= 0.0 && v <= 1.0)
            assertTrue("smooth steps, jumped $prev->$v", kotlin.math.abs(v - prev) < 0.5)
            prev = v
        }
    }

    @Test
    fun normalsAreUnitLengthAndUpFacing() {
        // normalAt returns the tangent-space normal ENCODED to [0,1]
        // (enc = raw·0.5 + 0.5); decode first, then the unit/up checks.
        for (i in 0 until 32) {
            val enc = WoodTextures.normalAt(i / 32.0, ((i * 5) % 32) / 32.0)
            for (c in enc) assertTrue(c >= 0.0 && c <= 1.0)
            val raw = DoubleArray(3) { enc[it] * 2.0 - 1.0 }
            val len = kotlin.math.sqrt(raw[0] * raw[0] + raw[1] * raw[1] + raw[2] * raw[2])
            assertEquals(1.0, len, 1e-9)
            assertTrue("z (up) positive, got ${raw[2]}", raw[2] > 0.5)
        }
    }

    @Test
    fun roughnessInMatteWoodBand() {
        for (i in 0 until 64) {
            val r = WoodTextures.roughnessAt(i / 64.0, ((i * 3) % 64) / 64.0)
            assertTrue("roughness in [0.7,1.0], got $r", r >= 0.70 && r <= 1.0)
        }
    }

    @Test
    fun grainIsAnisotropicCrossGrainDominates() {
        // The anisotropy approximation: cross-grain (y) height gradients
        // dominate along-grain (x) gradients ⇒ the normal-map ridges run
        // along x ⇒ the specular highlight stretches along the grain.
        val aniso = WoodTextures.gradientAnisotropy(48)
        assertTrue("cross-grain gradients dominate, ratio=$aniso", aniso > 1.5)
    }
}
package com.pico.quilt.app.render

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * WoodTextures — procedural wood-grain height/normal/roughness math for the
 * frame border PBR material (ACTIVATION §2: "normalTexture（木纹法线贴图，
 * 方向性高光）+ roughness 方向性" anisotropy approximation — the SDK's
 * PhysicallyBasedMaterial has no explicit anisotropy parameter).
 *
 * Pure Kotlin (android.graphics.Bitmap assembly lives in the renderer): the
 * height field is a horizontally-STRETCHED grain (fine noise frequency in y
 * >> x), so the derived normal map carries ridges running along x — a
 * directional (grain-aligned) highlight, the Lambert+roughness stand-in for
 * true anisotropy until a ShaderGraphMaterial BRDF is ruled in.
 *
 * Deterministic (integer hash noise, fixed seed constants) ⇒ JVM-testable
 * and stable across builds/restarts.
 */
object WoodTextures {

    /** Texture resolution used by the renderer (square, tileable-ish). */
    const val SIZE = 256

    /**
     * Deterministic 2D integer hash → [0,1). Classic bit-mix; no Random
     * (reproducibility across processes is a hard requirement here).
     */
    private fun hash2(ix: Int, iy: Int): Double {
        var h = ix * 374761393L + iy * 668265263L
        h = (h xor (h ushr 13)) * 1274126177L
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF).toDouble() / 0x7FFFFFFF.toDouble()
    }

    /** Smooth bilinear value noise in [0,1]. */
    fun valueNoise(x: Double, y: Double): Double {
        val x0 = kotlin.math.floor(x)
        val y0 = kotlin.math.floor(y)
        val fx = x - x0
        val fy = y - y0
        val sx = fx * fx * (3 - 2 * fx)
        val sy = fy * fy * (3 - 2 * fy)
        val n00 = hash2(x0.toInt(), y0.toInt())
        val n10 = hash2(x0.toInt() + 1, y0.toInt())
        val n01 = hash2(x0.toInt(), y0.toInt() + 1)
        val n11 = hash2(x0.toInt() + 1, y0.toInt() + 1)
        val nx0 = n00 + (n10 - n00) * sx
        val nx1 = n01 + (n11 - n01) * sx
        return nx0 + (nx1 - nx0) * sy
    }

    /**
     * Grain height in [0,1] at normalized coords (x, y ∈ [0,1]).
     * Horizontal grain: ring frequency acts on y (ridges run along x),
     * domain-warped by low-frequency noise; fine streak noise is stretched
     * (x-frequency 6 vs y-frequency 18) for the anisotropic look.
     */
    fun heightAt(x: Double, y: Double): Double {
        val warp = valueNoise(x * 0.8, y * 2.2) * 2.0 - 1.0
        val rings = sin((y * 24.0 + warp * 3.0 + valueNoise(x * 0.3, y * 0.3) * 2.0) * Math.PI)
        val fine = valueNoise(x * 6.0, y * 18.0)
        val h = (0.5 + 0.5 * rings) * 0.72 + fine * 0.28
        return min(1.0, max(0.0, h))
    }

    /**
     * Tangent-space normal (RGB in [0,1], +Z up) from the height field via
     * central differences; `strength` scales the slope. Returns
     * [r, g, b] with r=x-slope, g=y-slope, b=z.
     */
    fun normalAt(x: Double, y: Double, strength: Double = 2.0): DoubleArray {
        val e = 1.0 / SIZE
        val hx = heightAt(x + e, y) - heightAt(x - e, y)
        val hy = heightAt(x, y + e) - heightAt(x, y - e)
        var nx = -hx * strength
        var ny = -hy * strength
        val nz = 1.0
        val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
        nx /= len; ny /= len
        return doubleArrayOf(
            (nx * 0.5 + 0.5),
            (ny * 0.5 + 0.5),
            ((nz / len) * 0.5 + 0.5),
        )
    }

    /**
     * Roughness in [0,1]: matte wood base with grain-direction streaks
     * (darker grain = slightly rougher). Multiplied against the material's
     * roughness factor by the engine (setRoughnessTexture semantics).
     */
    fun roughnessAt(x: Double, y: Double): Double {
        val grain = heightAt(x, y)
        return 0.78 + 0.18 * (1.0 - grain)
    }

    /**
     * Anisotropy approximation metric (test-only): mean absolute horizontal
     * gradient vs vertical gradient of the height field. Anisotropic wood
     * grain ⇒ horizontal variation (along-grain) dominates the FINE detail
     * less than the vertical (cross-grain) — i.e. cross-grain gradients are
     * larger, which is what makes the highlight stretch along the grain.
     */
    fun gradientAnisotropy(samples: Int = 64): Double {
        var gx = 0.0
        var gy = 0.0
        val e = 1.0 / samples
        for (i in 0 until samples) {
            for (j in 0 until samples) {
                val x = i * e
                val y = j * e
                gx += abs(heightAt(x + e, y) - heightAt(x - e, y))
                gy += abs(heightAt(x, y + e) - heightAt(x, y - e))
            }
        }
        return gy / max(1e-9, gx)
    }
}
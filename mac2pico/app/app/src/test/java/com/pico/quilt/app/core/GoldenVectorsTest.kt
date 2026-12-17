package com.pico.quilt.app.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * GoldenVectorsTest — replays mac2pico/vectors/vectors.json (exported from the
 * M0 JS core) against the Kotlin port. Proves QuiltCore/ParallaxCore are 1:1
 * with m0-web-demo quilt.js / parallax.js (M0.1 semantics).
 *
 * vectors.json lives OUTSIDE the gradle module on purpose: the JS core is the
 * single truth source and the vectors must never be hand-edited. Regenerate:
 *   cd mac2pico/vectors && node export-vectors.mjs
 *
 * Comparison is exact: numbers compare as IEEE-754 doubles (JSON has no int/
 * float distinction; 27 ≡ 27.0), strings/bools/objects/arrays structurally.
 * Both sides run the same double operations in the same order, so bit-exactness
 * is expected; any mismatch is a real porting bug, not rounding noise.
 *
 * M1.0 acceptance: total assertions replayed here must be >= the parallax
 * assertion count of the JS core test (meta.jsParallaxAssertions, checked in
 * afterAll).
 */
class GoldenVectorsTest {

    companion object {
        private const val TOL = 1e-9
        private lateinit var doc: JSONObject
        private val assertionCount = AtomicInteger(0)

        @BeforeClass
        @JvmStatic
        fun loadVectors() {
            val candidates = listOfNotNull(
                System.getProperty("vectors.path"),
                "../vectors/vectors.json",
                "vectors/vectors.json",
            )
            val file = candidates.map(::File).firstOrNull { it.isFile }
            if (file == null || !file.isFile) {
                fail(
                    "vectors.json not found (tried: $candidates). " +
                        "Regenerate: cd mac2pico/vectors && node export-vectors.mjs",
                )
            }
            doc = JSONObject(file!!.readText())
        }

        @AfterClass
        @JvmStatic
        fun afterAll() {
            val meta = doc.optJSONObject("meta")
            val target = meta?.optInt("jsParallaxAssertions", 0) ?: 0
            val actual = assertionCount.get()
            assertTrue(
                "replay assertions $actual must be >= JS parallax assertions $target",
                target > 0 && actual >= target,
            )
        }

        // ── comparison helpers ───────────────────────────────────────────────

        /** Convert Kotlin port values to JSON-comparable structures. */
        private fun norm(v: Any?): Any? = when (v) {
            is QuiltCore.GridDescriptor ->
                JSONObject().put("cols", v.cols).put("rows", v.rows).put("aspect", v.aspect)
            is QuiltCore.CellRect ->
                JSONObject().put("x", v.x).put("y", v.y).put("w", v.w).put("h", v.h)
            is QuiltCore.ValidationResult ->
                JSONObject()
                    .put("ok", v.ok)
                    .put("tileWidth", v.tileWidth)
                    .put("tileHeight", v.tileHeight)
                    .put("errors", JSONArray(v.errors))
            is ParallaxCore.ViewRaster ->
                JSONObject().put("i", v.i).put("j", v.j).put("rc", v.rc).put("rr", v.rr)
            is ParallaxCore.BlendCell ->
                JSONObject().put("n", v.n).put("rc", v.rc).put("rr", v.rr).put("w", v.w)
            is ParallaxCore.BlendResult ->
                JSONObject()
                    .put("n", v.n)
                    .put("cells", JSONArray(v.cells.map { norm(it) }))
                    .put("dominant", norm(v.dominant))
            is ParallaxCore.Crosshair ->
                JSONObject().put("rc", v.rc).put("rr", v.rr)
            is List<*> -> JSONArray(v.map { norm(it) })
            else -> v
        }

        private fun isNullish(v: Any?): Boolean = v == null || v === JSONObject.NULL

        /** Exact structural comparison (numbers as doubles, JSON semantics). */
        private fun eqVal(a: Any?, b: Any?): Boolean {
            if (isNullish(a) && isNullish(b)) return true
            if (isNullish(a) || isNullish(b)) return false
            if (a is Number && b is Number) return a.toDouble() == b.toDouble()
            if (a is JSONObject && b is JSONObject) {
                val ak = a.keys().asSequence().toSet()
                val bk = b.keys().asSequence().toSet()
                if (ak != bk) return false
                return ak.all { eqVal(a.get(it), b.get(it)) }
            }
            if (a is JSONArray && b is JSONArray) {
                if (a.length() != b.length()) return false
                return (0 until a.length()).all { eqVal(a.get(it), b.get(it)) }
            }
            if (a is String && b is String) return a == b
            if (a is Boolean && b is Boolean) return a == b
            return false
        }

        private fun eqJson(actual: Any?, expected: Any?, msg: String) {
            assertionCount.incrementAndGet()
            val a = norm(actual)
            val e = expected
            if (!eqVal(a, e)) {
                fail("$msg\n  expected ${render(e)}\n  actual   ${render(a)}")
            }
        }

        private fun okJson(cond: Boolean, msg: String) {
            assertionCount.incrementAndGet()
            if (!cond) fail(msg)
        }

        private fun nearJson(actual: Double, expected: Double, msg: String) {
            assertionCount.incrementAndGet()
            if (!(abs(actual - expected) < TOL)) fail("$msg expected ~$expected got $actual")
        }

        private fun render(v: Any?): String = when (v) {
            is JSONObject -> v.toString()
            is JSONArray -> v.toString()
            else -> v?.toString() ?: "null"
        }

        private fun flips(name: String): ParallaxCore.Flips {
            val f = doc.getJSONObject("flips").getJSONObject(name)
            return ParallaxCore.Flips(f.getBoolean("x"), f.getBoolean("y"))
        }

        private fun quiltArray(name: String): JSONArray =
            doc.getJSONObject("quilt").getJSONArray(name)

        private fun pArray(name: String): JSONArray =
            doc.getJSONObject("parallax").getJSONArray(name)

        private fun pObj(name: String): JSONObject =
            doc.getJSONObject("parallax").getJSONObject(name)

        private fun jsonObjs(arr: JSONArray): List<JSONObject> =
            (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    // ── quilt.js section ─────────────────────────────────────────────────────

    @Test
    fun replayQuiltClamp() {
        for (c in jsonObjs(quiltArray("clamp"))) {
            eqJson(
                QuiltCore.clamp(c.getDouble("v"), c.getDouble("lo"), c.getDouble("hi")),
                c.get("expected"),
                "clamp(v=${c.get("v")}, lo=${c.get("lo")}, hi=${c.get("hi")})",
            )
        }
    }

    @Test
    fun replayParseQuiltFilename() {
        for (c in jsonObjs(quiltArray("parseQuiltFilename"))) {
            val actual = QuiltCore.parseQuiltFilename(c.getString("name"))
            val expected = c.get("expected") // null or {cols, rows, aspect}
            if (isNullish(expected)) {
                okJson(actual == null, "parseQuiltFilename(${c.getString("name")}) should be null")
            } else {
                okJson(actual != null, "parseQuiltFilename(${c.getString("name")}) should parse")
                eqJson(actual, expected, "parseQuiltFilename(${c.getString("name")})")
            }
        }
    }

    @Test
    fun replayValidateQuilt() {
        for (c in jsonObjs(quiltArray("validateQuilt"))) {
            val actual = QuiltCore.validateQuilt(
                c.getDouble("width"),
                c.getDouble("height"),
                c.getInt("cols"),
                c.getInt("rows"),
            )
            eqJson(
                actual,
                c.getJSONObject("expected"),
                "validateQuilt(${c.getInt("width")}, ${c.getInt("height")}, ${c.getInt("cols")}, ${c.getInt("rows")})",
            )
        }
    }

    @Test
    fun replayCellRect() {
        for (c in jsonObjs(quiltArray("cellRect"))) {
            eqJson(
                QuiltCore.cellRect(
                    c.getInt("col"),
                    c.getInt("row"),
                    c.getDouble("tileWidth"),
                    c.getDouble("tileHeight"),
                ),
                c.getJSONObject("expected"),
                "cellRect(${c.getInt("col")}, ${c.getInt("row")})",
            )
        }
    }

    @Test
    fun replayAspectWarning() {
        for (c in jsonObjs(quiltArray("aspectWarning"))) {
            val actual = QuiltCore.aspectWarning(
                c.getDouble("filenameAspect"),
                c.getDouble("tileWidth"),
                c.getDouble("tileHeight"),
            )
            val expected = c.get("expected")
            if (isNullish(expected)) {
                okJson(actual == null, "aspectWarning(${c.get("filenameAspect")}) should be null")
            } else {
                okJson(actual != null, "aspectWarning should warn")
                eqJson(actual, expected as String, "aspectWarning message")
            }
        }
    }

    // ── parallax.js section ──────────────────────────────────────────────────

    @Test
    fun replayNMax() {
        for (c in jsonObjs(pArray("nMax"))) {
            eqJson(
                ParallaxCore.nMax(c.getInt("cols"), c.getInt("rows")),
                c.getInt("expected"),
                "nMax(${c.getInt("cols")}, ${c.getInt("rows")})",
            )
        }
    }

    @Test
    fun replayCenterViewNumber() {
        for (c in jsonObjs(pArray("centerViewNumber"))) {
            eqJson(
                ParallaxCore.centerViewNumber(c.getInt("cols"), c.getInt("rows")),
                c.getDouble("expected"),
                "centerViewNumber(${c.getInt("cols")}, ${c.getInt("rows")})",
            )
        }
    }

    @Test
    fun replayViewNumberToRaster() {
        for (c in jsonObjs(pArray("viewNumberToRaster"))) {
            val actual = ParallaxCore.viewNumberToRaster(
                c.getDouble("n"),
                c.getInt("cols"),
                c.getInt("rows"),
                flips(c.getString("flips")),
            )
            eqJson(
                actual,
                c.getJSONObject("expected"),
                "viewNumberToRaster(${c.get("n")}, ${c.getInt("cols")}x${c.getInt("rows")}, ${c.getString("flips")})",
            )
        }
    }

    @Test
    fun replayRasterCellViewNumber() {
        for (c in jsonObjs(pArray("rasterCellViewNumber"))) {
            val actual = ParallaxCore.rasterCellViewNumber(
                c.getInt("rc"),
                c.getInt("rr"),
                c.getInt("cols"),
                c.getInt("rows"),
                flips(c.getString("flips")),
            )
            eqJson(
                actual,
                c.getInt("expected"),
                "rasterCellViewNumber(${c.getInt("rc")}, ${c.getInt("rr")}, ${c.getInt("cols")}x${c.getInt("rows")}, ${c.getString("flips")})",
            )
        }
    }

    @Test
    fun replayRoundtrip() {
        // 4 flips × every grid × every n: v2r then r2v must recover n.
        for (c in jsonObjs(pArray("roundtrip"))) {
            val f = flips(c.getString("flips"))
            val cols = c.getInt("cols")
            val rows = c.getInt("rows")
            val n = c.getInt("n")
            val rc = c.getInt("rc")
            val rr = c.getInt("rr")
            // replay the exported v2r output (i/j are flip-independent; rc/rr come from JS)
            eqJson(
                ParallaxCore.viewNumberToRaster(n.toDouble(), cols, rows, f),
                JSONObject().put("i", n % cols).put("j", n / cols).put("rc", rc).put("rr", rr),
                "roundtrip v2r n=$n ${cols}x$rows ${c.getString("flips")}",
            )
            val back = ParallaxCore.rasterCellViewNumber(rc, rr, cols, rows, f)
            eqJson(back, n, "roundtrip r2v n=$n ${cols}x$rows ${c.getString("flips")}")
        }
    }

    @Test
    fun replayPoseToViewNumber() {
        for (c in jsonObjs(pArray("poseToViewNumber"))) {
            val o = c.getJSONObject("input")
            val input = ParallaxCore.PoseInput(
                dxRight = o.getDouble("dxRight"),
                canvasWidth = o.getDouble("canvasWidth"),
                strength = o.getDouble("strength"),
                cols = o.getInt("cols"),
                rows = o.getInt("rows"),
                dyUp = if (o.has("dyUp") && !o.isNull("dyUp")) o.getDouble("dyUp") else null,
                canvasHeight = if (o.has("canvasHeight") && !o.isNull("canvasHeight")) o.getDouble("canvasHeight") else null,
            )
            eqJson(
                ParallaxCore.poseToViewNumber(input),
                c.getDouble("expected"),
                "poseToViewNumber(dx=${o.getDouble("dxRight")}, w=${o.getDouble("canvasWidth")}, s=${o.getDouble("strength")}, ${o.getInt("cols")}x${o.getInt("rows")})",
            )
        }
    }

    @Test
    fun replayRollFromPose() {
        for (c in jsonObjs(pArray("rollFromPose"))) {
            val o = c.getJSONObject("input")
            eqJson(
                ParallaxCore.rollFromPose(
                    ParallaxCore.RollInput(
                        o.getDouble("dyUp"),
                        o.getDouble("canvasHeight"),
                        o.getDouble("maxRollDeg"),
                    ),
                ),
                c.getDouble("expected"),
                "rollFromPose(dy=${o.getDouble("dyUp")}, h=${o.getDouble("canvasHeight")}, max=${o.getDouble("maxRollDeg")})",
            )
        }
    }

    @Test
    fun replayBlendAt() {
        for (c in jsonObjs(pArray("blendAt"))) {
            val actual = ParallaxCore.blendAt(
                c.getDouble("n"),
                c.getInt("cols"),
                c.getInt("rows"),
                flips(c.getString("flips")),
            )
            eqJson(
                actual,
                c.getJSONObject("expected"),
                "blendAt(${c.get("n")}, ${c.getInt("cols")}x${c.getInt("rows")}, ${c.getString("flips")})",
            )
            // mirror invariant: weights sum to 1 for every replayed case
            val sum = actual.cells.sumOf { it.w }
            nearJson(sum, 1.0, "blendAt weights sum (n=${c.get("n")})")
        }
    }

    @Test
    fun replayWeightSumScan() {
        val s = pObj("weightSumScan")
        val cols = s.getInt("cols")
        val rows = s.getInt("rows")
        val f = flips(s.getString("flips"))
        val ns = s.getJSONArray("ns")
        for (k in 0 until ns.length()) {
            val n = ns.getDouble(k)
            val blend = ParallaxCore.blendAt(n, cols, rows, f)
            val sum = blend.cells.sumOf { it.w }
            okJson(abs(sum - 1.0) < TOL, "weightSumScan n=$n sum=$sum")
        }
    }

    @Test
    fun replayDominantScan() {
        val s = pObj("dominantScan")
        val cols = s.getInt("cols")
        val rows = s.getInt("rows")
        val f = flips(s.getString("flips"))
        val ns = s.getJSONArray("ns")
        for (k in 0 until ns.length()) {
            val n = ns.getDouble(k)
            val blend = ParallaxCore.blendAt(n, cols, rows, f)
            val d = blend.dominant
            okJson(
                d.w >= 0.5 - TOL && d.w >= blend.cells[0].w && d.w >= blend.cells[1].w,
                "dominantScan n=$n dominant.w=${d.w}",
            )
        }
    }

    @Test
    fun replayNearestAt() {
        for (c in jsonObjs(pArray("nearestAt"))) {
            val actual = ParallaxCore.nearestAt(
                c.getDouble("n"),
                c.getInt("cols"),
                c.getInt("rows"),
                flips(c.getString("flips")),
            )
            eqJson(
                actual,
                c.getJSONObject("expected"),
                "nearestAt(${c.get("n")}, ${c.getInt("cols")}x${c.getInt("rows")}, ${c.getString("flips")})",
            )
        }
    }

    @Test
    fun replaySampleAt() {
        for (c in jsonObjs(pArray("sampleAt"))) {
            val actual = ParallaxCore.sampleAt(
                c.getDouble("n"),
                c.getInt("cols"),
                c.getInt("rows"),
                flips(c.getString("flips")),
                c.getString("mode"),
            )
            eqJson(
                actual,
                c.getJSONObject("expected"),
                "sampleAt(${c.get("n")}, ${c.getInt("cols")}x${c.getInt("rows")}, ${c.getString("flips")}, ${c.getString("mode")})",
            )
        }
    }

    @Test
    fun replayCrosshairAt() {
        for (c in jsonObjs(pArray("crosshairAt"))) {
            val actual = ParallaxCore.crosshairAt(
                c.getDouble("n"),
                c.getInt("cols"),
                c.getInt("rows"),
                flips(c.getString("flips")),
            )
            eqJson(
                actual,
                c.getJSONObject("expected"),
                "crosshairAt(${c.get("n")}, ${c.getInt("cols")}x${c.getInt("rows")}, ${c.getString("flips")})",
            )
        }
    }
}

package com.pico.quilt.app.core

/**
 * QuiltCore — 1:1 Kotlin port of m0-web-demo `quilt.js` (M0.1 semantics).
 *
 * Truth source (READ-ONLY, do not edit to "fix" anything here):
 *   m0-web-demo/quilt_frame/priv/static/assets/js/quilt.js
 *
 * Golden vectors: mac2pico/vectors/vectors.json (exported from the JS core;
 * replayed by GoldenVectorsTest). Any semantic change must first be recorded in
 * the M0 README decision log, then re-exported here.
 *
 * Porting notes (documented divergences, see mac2pico/README.md mapping table):
 *  - JS numbers are f64; Kotlin uses Double everywhere quilt.js used numbers.
 *  - `cols`/`rows` in the app are Ints (manifest-driven); JS Number.isInteger
 *    guards on them are structurally guaranteed.
 *  - Regex `[0-9]` replaces JS `\d` (JS `\d` is ASCII-only without the u flag).
 */
object QuiltCore {

    /** `_qs<C>x<R>a<A>` grid descriptor (parseQuiltFilename result). */
    data class GridDescriptor(val cols: Int, val rows: Int, val aspect: Double)

    /** Raster-space tile rectangle (cellRect result). */
    data class CellRect(val x: Double, val y: Double, val w: Double, val h: Double)

    /** validateQuilt result. */
    data class ValidationResult(
        val ok: Boolean,
        val tileWidth: Double,
        val tileHeight: Double,
        val errors: List<String>,
    )

    /** Clamp v into [lo, hi]. quilt.js: `v < lo ? lo : v > hi ? hi : v` (NaN passes through). */
    fun clamp(v: Double, lo: Double, hi: Double): Double =
        if (v < lo) lo else if (v > hi) hi else v

    /**
     * Parse a quilt filename and extract the grid descriptor.
     * Returns null when the `_qs<C>x<R>a<A>` suffix is absent or malformed
     * (the suffix is searched anywhere in the name, optionally followed by a
     * file extension, case-insensitive).
     */
    private val qsPattern =
        Regex("_qs([0-9]+)x([0-9]+)a([0-9]+(?:\\.[0-9]+)?)(?:\\.[A-Za-z0-9]+)?$", RegexOption.IGNORE_CASE)

    fun parseQuiltFilename(name: String?): GridDescriptor? {
        if (name == null) return null
        val m = qsPattern.find(name.trim()) ?: return null
        val (colsStr, rowsStr, aspectStr) = m.destructured
        val cols = colsStr.toIntOrNull() ?: return null
        val rows = rowsStr.toIntOrNull() ?: return null
        val aspect = aspectStr.toDoubleOrNull() ?: return null
        // JS: Number.isInteger(Number(m[1..3])) — digit strings are always integers.
        if (cols <= 0 || rows <= 0) return null
        if (aspect.isNaN() || aspect.isInfinite() || aspect <= 0.0) return null
        return GridDescriptor(cols, rows, aspect)
    }

    /**
     * Validate that an image of (width x height) tiles evenly into a cols x rows
     * grid. width/height are Double (JS numbers) and go through Number.isInteger
     * checks; cols/rows are structurally integer (Int) in this port.
     */
    fun validateQuilt(width: Double, height: Double, cols: Int, rows: Int): ValidationResult {
        val errors = mutableListOf<String>()
        // cols/rows: JS checks Number.isInteger(cols) && cols > 0 — Int guarantees
        // the integer part; only the positivity branch can fire.
        if (cols <= 0) errors += "columns must be a positive integer (got ${jsNum(cols.toDouble())})"
        if (rows <= 0) errors += "rows must be a positive integer (got ${jsNum(rows.toDouble())})"
        if (!isJsInteger(width) || width <= 0.0) {
            errors += "image width must be a positive integer (got ${jsNum(width)})"
        }
        if (!isJsInteger(height) || height <= 0.0) {
            errors += "image height must be a positive integer (got ${jsNum(height)})"
        }

        val tileWidth = if (cols > 0) width / cols else 0.0
        val tileHeight = if (rows > 0) height / rows else 0.0

        if (cols > 0 && isJsInteger(width) && width % cols != 0.0) {
            errors += "width ${jsNum(width)} is not divisible by columns $cols (need a multiple of $cols)"
        }
        if (rows > 0 && isJsInteger(height) && height % rows != 0.0) {
            errors += "height ${jsNum(height)} is not divisible by rows $rows (need a multiple of $rows)"
        }

        return ValidationResult(
            ok = errors.isEmpty(),
            tileWidth = if (isJsInteger(tileWidth)) tileWidth else Math.floor(tileWidth),
            tileHeight = if (isJsInteger(tileHeight)) tileHeight else Math.floor(tileHeight),
            errors = errors,
        )
    }

    /** Raster-space rectangle of the tile at (col, row), row-major from top-left. */
    fun cellRect(col: Int, row: Int, tileWidth: Double, tileHeight: Double): CellRect =
        CellRect(
            x = col * tileWidth,
            y = row * tileHeight,
            w = tileWidth,
            h = tileHeight,
        )

    /**
     * Compare the aspect encoded in the filename against the real tile aspect.
     * Returns a soft warning string, or null when close enough / not computable.
     */
    fun aspectWarning(
        filenameAspect: Double,
        tileWidth: Double,
        tileHeight: Double,
        tolerance: Double = 0.02,
    ): String? {
        if (!filenameAspect.isFinite() || tileWidth <= 0.0 || tileHeight <= 0.0) return null
        val actual = tileWidth / tileHeight
        val rel = Math.abs(actual - filenameAspect) / filenameAspect
        if (rel <= tolerance) return null
        return "filename aspect A=${jsNum(filenameAspect)} differs from real tile aspect " +
            "${jsFixed(actual, 4)} (${jsFixed(rel * 100.0, 1)}%)"
    }

    // ── JS number semantics helpers ──────────────────────────────────────────

    /** Number.isInteger: finite, integral, within the safe-integer range. */
    internal fun isJsInteger(v: Double): Boolean =
        v.isFinite() && v == Math.rint(v) && Math.abs(v) <= 9007199254740992.0

    /**
     * JS String(number) for integral-or-shortest values: 4030.0 → "4030",
     * 0.56 → "0.56". Used only inside error/warning message construction.
     */
    internal fun jsNum(v: Double): String {
        if (v.isNaN()) return "NaN"
        if (v.isInfinite()) return if (v > 0) "Infinity" else "-Infinity"
        if (isJsInteger(v)) return v.toLong().toString()
        return v.toString()
    }

    /**
     * JS Number.toFixed(f): "pick the integer n for which n/10^f - x is as close
     * to zero as possible; ties pick the larger n". Java's %.Nf uses HALF_UP on
     * the exact binary value, which coincides for all values reachable from
     * this module's inputs (documented in the mapping table).
     */
    internal fun jsFixed(v: Double, fractionDigits: Int): String =
        String.format(java.util.Locale.US, "%.${fractionDigits}f", v)
}

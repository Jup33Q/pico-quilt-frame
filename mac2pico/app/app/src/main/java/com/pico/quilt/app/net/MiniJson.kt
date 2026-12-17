package com.pico.quilt.app.net

/**
 * Minimal JSON parse/build — zero dependencies, JVM+Android safe.
 *
 * Only what the quilt protocol needs: objects, arrays, strings, numbers,
 * booleans, null. Numbers are Double (JSON has no int/float distinction);
 * integral values survive round-trips through [formatNumber].
 */
object MiniJson {

    // ── parse ────────────────────────────────────────────────────────────────

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipWhitespace()
        val value = p.parseValue()
        p.skipWhitespace()
        if (!p.eof()) throw IllegalArgumentException("trailing characters at ${p.pos}")
        return value
    }

    @Suppress("UNCHECKED_CAST")
    fun parseObject(text: String): Map<String, Any?> = parse(text) as? Map<String, Any?>
        ?: throw IllegalArgumentException("not a JSON object")

    private class Parser(val text: String) {
        var pos = 0

        fun eof() = pos >= text.length
        fun peek(): Char = text[pos]
        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            if (eof()) throw IllegalArgumentException("unexpected end of input")
            return when (val c = peek()) {
                '{' -> parseObj()
                '[' -> parseArr()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> if (c == '-' || c.isDigit()) parseNumber()
                else throw IllegalArgumentException("unexpected char '$c' at $pos")
            }
        }

        fun parseLiteral(lit: String, value: Any?): Any? {
            if (!text.startsWith(lit, pos)) throw IllegalArgumentException("expected '$lit' at $pos")
            pos += lit.length
            return value
        }

        fun parseObj(): Map<String, Any?> {
            pos++ // {
            val out = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (!eof() && peek() == '}') { pos++; return out }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                if (eof() || peek() != ':') throw IllegalArgumentException("expected ':' at $pos")
                pos++
                skipWhitespace()
                out[key] = parseValue()
                skipWhitespace()
                if (eof()) throw IllegalArgumentException("unterminated object")
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return out }
                    else -> throw IllegalArgumentException("expected ',' or '}}' at $pos")
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalArgumentException()
        }

        fun parseArr(): List<Any?> {
            pos++ // [
            val out = ArrayList<Any?>()
            skipWhitespace()
            if (!eof() && peek() == ']') { pos++; return out }
            while (true) {
                skipWhitespace()
                out.add(parseValue())
                skipWhitespace()
                if (eof()) throw IllegalArgumentException("unterminated array")
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return out }
                    else -> throw IllegalArgumentException("expected ',' or ']' at $pos")
                }
            }
        }

        fun parseString(): String {
            if (eof() || peek() != '"') throw IllegalArgumentException("expected string at $pos")
            pos++
            val sb = StringBuilder()
            while (true) {
                if (eof()) throw IllegalArgumentException("unterminated string")
                when (val c = text[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (eof()) throw IllegalArgumentException("unterminated escape")
                        when (val e = text[pos++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw IllegalArgumentException("bad \\u escape")
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("bad escape '\\$e'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalArgumentException()
        }

        fun parseNumber(): Double {
            val start = pos
            if (!eof() && (peek() == '-' || peek() == '+')) pos++
            while (!eof() && (peek().isDigit() || peek() == '.' || peek() == 'e' || peek() == 'E' ||
                        peek() == '-' || peek() == '+')) {
                pos++
            }
            return text.substring(start, pos).toDouble()
        }
    }

    // ── build ────────────────────────────────────────────────────────────────

    fun stringify(value: Any?): String {
        val sb = StringBuilder()
        writeValue(sb, value)
        return sb.toString()
    }

    private fun writeValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(value)
            is Int -> sb.append(value)
            is Long -> sb.append(value)
            is Double -> sb.append(formatNumber(value))
            is Float -> sb.append(formatNumber(value.toDouble()))
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, k.toString())
                    sb.append(':')
                    writeValue(sb, v)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) sb.append(',')
                    writeValue(sb, v)
                }
                sb.append(']')
            }
            else -> throw IllegalArgumentException("cannot stringify ${value::class}")
        }
    }

    /** JSON number rendering: integral doubles lose the trailing ".0" (JS-like). */
    fun formatNumber(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return "null"
        if (v == Math.floor(v) && Math.abs(v) <= 9007199254740992.0) return v.toLong().toString()
        return v.toString()
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\u000C' -> sb.append("\\f")
                '\b' -> sb.append("\\b")
                else -> if (c < ' ') sb.append("\\u").append(String.format("%04x", c.code))
                else sb.append(c)
            }
        }
        sb.append('"')
    }
}

package com.pcbstudio.utils

/**
 * Minimal strict JSON reader (RFC 8259). Objects become [Map], arrays [List], numbers [Double],
 * plus [String], [Boolean] and null. Nesting depth is limited so hostile files cannot overflow the stack.
 */
object Json {
    private const val MAX_DEPTH = 64

    /** @throws IllegalArgumentException with a position on malformed input. */
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value(0)
        p.ws()
        require(p.i == text.length) { "Unexpected data at ${p.i}" }
        return v
    }

    private class Parser(val s: String) {
        var i = 0
        fun fail(msg: String): Nothing = throw IllegalArgumentException("JSON: $msg at $i")
        fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }
        fun peek(): Char = if (i < s.length) s[i] else fail("unexpected end")

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) fail("too deeply nested")
            return when (val c = peek()) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else fail("unexpected '$c'")
            }
        }

        fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) fail("bad literal")
            i += word.length
            return v
        }

        fun num(): Double {
            val start = i
            if (peek() == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(start, i).toDoubleOrNull()?.takeIf { it.isFinite() } ?: fail("bad number")
        }

        fun str(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) fail("unterminated string")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) fail("bad escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail("bad unicode escape")
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: fail("bad unicode escape"))
                                i += 4
                            }
                            else -> fail("bad escape '$e'")
                        }
                    }
                    else -> { if (c < ' ') fail("control character in string"); sb.append(c) }
                }
            }
        }

        fun arr(depth: Int): List<Any?> {
            i++
            val out = ArrayList<Any?>()
            ws()
            if (peek() == ']') { i++; return out }
            while (true) {
                ws(); out += value(depth + 1); ws()
                when (peek()) { ',' -> i++; ']' -> { i++; return out }; else -> fail("expected ',' or ']'") }
            }
        }

        fun obj(depth: Int): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (peek() == '}') { i++; return out }
            while (true) {
                ws()
                if (peek() != '"') fail("expected key")
                val k = str(); ws()
                if (peek() != ':') fail("expected ':'")
                i++; ws()
                out[k] = value(depth + 1); ws()
                when (peek()) { ',' -> i++; '}' -> { i++; return out }; else -> fail("expected ',' or '}'") }
            }
        }
    }
}

/** Standard Base64 decoder (also accepts URL-safe characters and missing padding); works on any Android level. */
fun decodeBase64(text: String): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    var buffer = 0
    var bits = 0
    for (ch in text) {
        val v = when (ch) {
            in 'A'..'Z' -> ch - 'A'; in 'a'..'z' -> ch - 'a' + 26; in '0'..'9' -> ch - '0' + 52
            '+', '-' -> 62; '/', '_' -> 63
            '=', ' ', '\n', '\r', '\t' -> continue
            else -> throw IllegalArgumentException("Bad Base64 character")
        }
        buffer = (buffer shl 6) or v
        bits += 6
        if (bits >= 8) { bits -= 8; out.write((buffer shr bits) and 0xFF) }
    }
    return out.toByteArray()
}

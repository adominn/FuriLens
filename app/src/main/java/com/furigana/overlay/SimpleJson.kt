package com.furigana.overlay

/**
 * Lightweight pure-Kotlin JSON serializer and recursive-descent parser.
 * Works identically on Android runtime and pure JVM unit tests (no org.json Android stubs).
 */
object SimpleJson {

    fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun stringify(value: Any?): String = when (value) {
        null -> "null"
        is String -> quote(value)
        is Boolean, is Int, is Long, is Float, is Double -> value.toString()
        is Map<*, *> -> {
            val entries = value.entries.joinToString(",") { (k, v) ->
                "${quote(k.toString())}:${stringify(v)}"
            }
            "{$entries}"
        }
        is Iterable<*> -> {
            val items = value.joinToString(",") { stringify(it) }
            "[$items]"
        }
        else -> quote(value.toString())
    }

    fun parse(json: String): Any? {
        val parser = Parser(json)
        val result = parser.parseValue()
        parser.skipWs()
        return result
    }

    @Suppress("UNCHECKED_CAST")
    fun parseObject(json: String): Map<String, Any?>? = parse(json) as? Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    fun parseArray(json: String): List<Any?>? = parse(json) as? List<Any?>

    fun Any?.asString(default: String = ""): String = when (this) {
        is String -> this
        is Number, is Boolean -> this.toString()
        else -> default
    }

    fun Any?.asLong(default: Long = 0L): Long = when (this) {
        is Long -> this
        is Int -> this.toLong()
        is Double -> this.toLong()
        is String -> this.toLongOrNull() ?: default
        else -> default
    }

    fun Any?.asInt(default: Int = 0): Int = asLong(default.toLong()).toInt()

    fun Any?.asBoolean(default: Boolean = false): Boolean = when (this) {
        is Boolean -> this
        is Number -> this.toInt() != 0
        is String -> this.equals("true", ignoreCase = true) || this == "1"
        else -> default
    }

    private class Parser(private val src: String) {
        private var pos = 0
        private val len = src.length

        fun skipWs() {
            while (pos < len && src[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            skipWs()
            if (pos >= len) return null
            return when (src[pos]) {
                '{' -> parseObjectInternal()
                '[' -> parseArrayInternal()
                '"' -> parseStringInternal()
                't' -> if (src.startsWith("true", pos)) { pos += 4; true } else null
                'f' -> if (src.startsWith("false", pos)) { pos += 5; false } else null
                'n' -> if (src.startsWith("null", pos)) { pos += 4; null } else null
                else -> parseNumberInternal()
            }
        }

        private fun parseObjectInternal(): Map<String, Any?>? {
            if (src[pos] != '{') return null
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < len && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < len) {
                skipWs()
                val key = parseStringInternal() ?: return null
                skipWs()
                if (pos >= len || src[pos] != ':') return null
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos >= len) return null
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> return null
                }
            }
            return null
        }

        private fun parseArrayInternal(): List<Any?>? {
            if (src[pos] != '[') return null
            pos++
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < len && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < len) {
                list.add(parseValue())
                skipWs()
                if (pos >= len) return null
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> return null
                }
            }
            return null
        }

        private fun parseStringInternal(): String? {
            skipWs()
            if (pos >= len || src[pos] != '"') return null
            pos++
            val sb = StringBuilder()
            while (pos < len) {
                val c = src[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\' && pos < len) {
                    when (val esc = src[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (pos + 4 <= len) {
                            val code = src.substring(pos, pos + 4).toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return null
        }

        private fun parseNumberInternal(): Number? {
            val start = pos
            if (pos < len && src[pos] == '-') pos++
            while (pos < len && src[pos].isDigit()) pos++
            var isFloat = false
            if (pos < len && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < len && src[pos].isDigit()) pos++
            }
            if (pos < len && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < len && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < len && src[pos].isDigit()) pos++
            }
            if (pos == start) return null
            val token = src.substring(start, pos)
            return if (isFloat) token.toDoubleOrNull() else (token.toLongOrNull() ?: token.toDoubleOrNull())
        }
    }
}

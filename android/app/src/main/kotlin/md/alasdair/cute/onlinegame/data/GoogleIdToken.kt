package md.alasdair.cute.onlinegame.data

import java.util.Base64

/**
 * Reads the stable Google subject from a Google ID token's JWT payload without verifying it.
 * The service verifies the token; the phone only needs the subject to keep a Player's saved
 * records scoped across Player token rotations.
 */
internal object GoogleIdToken {
    fun subject(idToken: String): String? {
        val parts = idToken.split('.')
        if (parts.size != 3 || parts.any { it.isEmpty() }) return null
        val payload = try {
            String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return topLevelString(payload, "sub")
    }

    private data class JsonString(val value: String, val end: Int)

    private fun topLevelString(json: String, key: String): String? {
        var index = skipWhitespace(json, 0)
        if (json.getOrNull(index) != '{') return null
        index++
        while (true) {
            index = skipWhitespace(json, index)
            if (json.getOrNull(index) == '}') return null
            val field = readString(json, index) ?: return null
            index = skipWhitespace(json, field.end)
            if (json.getOrNull(index) != ':') return null
            index = skipWhitespace(json, index + 1)
            if (field.value == key) {
                val value = readString(json, index) ?: return null
                return value.value.takeIf { it.isNotBlank() }
            }
            index = skipValue(json, index) ?: return null
            index = skipWhitespace(json, index)
            when (json.getOrNull(index)) {
                ',' -> index++
                '}' -> return null
                else -> return null
            }
        }
    }

    private fun readString(json: String, start: Int): JsonString? {
        if (json.getOrNull(start) != '"') return null
        val builder = StringBuilder()
        var index = start + 1
        while (index < json.length) {
            val char = json[index++]
            when (char) {
                '"' -> return JsonString(builder.toString(), index)
                '\\' -> {
                    val escaped = json.getOrNull(index++) ?: return null
                    when (escaped) {
                        '"' -> builder.append('"')
                        '\\' -> builder.append('\\')
                        '/' -> builder.append('/')
                        'b' -> builder.append('\b')
                        'f' -> builder.append('\u000C')
                        'n' -> builder.append('\n')
                        'r' -> builder.append('\r')
                        't' -> builder.append('\t')
                        'u' -> {
                            if (index + 4 > json.length) return null
                            val code =
                                json.substring(index, index + 4).toIntOrNull(16) ?: return null
                            builder.append(code.toChar())
                            index += 4
                        }
                        else -> return null
                    }
                }
                else -> {
                    if (char < ' ') return null
                    builder.append(char)
                }
            }
        }
        return null
    }

    private fun skipValue(json: String, start: Int): Int? {
        val char = json.getOrNull(start) ?: return null
        return when (char) {
            '"' -> readString(json, start)?.end
            '{' -> skipContainer(json, start, '{', '}')
            '[' -> skipContainer(json, start, '[', ']')
            else -> {
                var index = start
                while (index < json.length) {
                    val next = json[index]
                    if (next == ',' || next == '}' || next == ']' || next.isWhitespace()) break
                    index++
                }
                index.takeIf { it > start }
            }
        }
    }

    private fun skipContainer(json: String, start: Int, open: Char, close: Char): Int? {
        var depth = 0
        var index = start
        while (index < json.length) {
            val char = json[index]
            when (char) {
                '"' -> index = readString(json, index)?.end ?: return null
                open -> {
                    depth++
                    index++
                }
                close -> {
                    depth--
                    if (depth == 0) return index + 1
                    index++
                }
                else -> index++
            }
        }
        return null
    }

    private fun skipWhitespace(json: String, start: Int): Int {
        var index = start
        while (index < json.length && json[index].isWhitespace()) index++
        return index
    }
}

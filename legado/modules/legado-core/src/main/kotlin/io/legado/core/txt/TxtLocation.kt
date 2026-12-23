package io.legado.core.txt

import java.security.MessageDigest

object TxtLocation {
    const val NORMALIZE_VERSION = 1

    private val removedWhitespace = Regex("[\\r\\n\\t \\u3000]")

    fun normalizeV1(text: String): String =
        text.removePrefix("\uFEFF").replace(removedWhitespace, "")

    private fun isHighSurrogate(char: Char): Boolean = char in '\uD800'..'\uDBFF'

    private fun isLowSurrogate(char: Char): Boolean = char in '\uDC00'..'\uDFFF'

    private fun isRemovedWhitespace(char: Char): Boolean =
        char == '\r' || char == '\n' || char == '\t' || char == ' ' || char == '\u3000'

    private fun assertBoundary(text: String, offset: Int) {
        require(offset in 0..text.length) { "Invalid UTF-16 boundary" }
        require(
            !(offset > 0 &&
                offset < text.length &&
                isHighSurrogate(text[offset - 1]) &&
                isLowSurrogate(text[offset]))
        ) { "Invalid UTF-16 boundary" }
    }

    fun toRawOffset(rawText: String, canonicalOffset: Int): Int {
        assertBoundary(normalizeV1(rawText), canonicalOffset)
        var kept = 0
        for (i in rawText.indices) {
            if ((i == 0 && rawText[i] == '\uFEFF') || isRemovedWhitespace(rawText[i])) {
                continue
            }
            if (kept == canonicalOffset) {
                return i
            }
            kept++
        }
        return rawText.length
    }

    fun toCanonicalOffset(rawText: String, rawOffset: Int): Int {
        assertBoundary(rawText, rawOffset)
        return normalizeV1(rawText.substring(0, rawOffset)).length
    }

    data class TxtSourceMap(
        val rawStarts: IntArray,
        val canonicalStarts: IntArray,
        val totalLength: Int
    )

    fun buildTxtSourceMap(rawText: String): TxtSourceMap {
        var lines = rawText.split("\n")
        if (lines.size == 1) {
            lines = rawText.split("\r")
        }
        val rawStarts = IntArray(lines.size)
        val canonicalStarts = IntArray(lines.size)
        var rawStart = 0
        var canonicalCount = 0
        for (i in lines.indices) {
            rawStarts[i] = rawStart
            canonicalStarts[i] = canonicalCount
            val line = lines[i]
            for (j in line.indices) {
                val code = line[j]
                if ((rawStart + j == 0 && code == '\uFEFF') ||
                    isRemovedWhitespace(code)
                ) {
                    continue
                }
                canonicalCount++
            }
            rawStart += line.length + 1
        }
        return TxtSourceMap(rawStarts, canonicalStarts, canonicalCount)
    }

    fun getCanonicalOffsetAtRawStart(sourceMap: TxtSourceMap, rawStart: Int): Int? {
        var lo = 0
        var hi = sourceMap.rawStarts.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val start = sourceMap.rawStarts[mid]
            when {
                start == rawStart -> return sourceMap.canonicalStarts[mid]
                start < rawStart -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return null
    }

    fun getRawStartAtCanonicalOffset(
        sourceMap: TxtSourceMap,
        canonicalOffset: Int
    ): Int? {
        if (canonicalOffset < 0 ||
            canonicalOffset >= sourceMap.totalLength ||
            sourceMap.rawStarts.isEmpty()
        ) {
            return null
        }
        var lo = 0
        var hi = sourceMap.canonicalStarts.size - 1
        var index = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (sourceMap.canonicalStarts[mid] <= canonicalOffset) {
                index = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (index == -1) null else sourceMap.rawStarts[index]
    }

    fun locateNormalizedSnippet(
        canonicalText: String,
        snippet: String,
        from: Int = 0,
        to: Int = canonicalText.length,
        hint: Int = -1
    ): Int? {
        val needle = normalizeV1(snippet)
        if (needle.isEmpty()) return null
        val end = minOf(to, canonicalText.length)
        if (end < needle.length) return null
        var searchFrom = from.coerceAtLeast(0)
        var best = -1
        var bestDistance = Int.MAX_VALUE
        while (searchFrom + needle.length <= end) {
            val index = canonicalText.indexOf(needle, searchFrom)
            if (index < 0 || index + needle.length > end) break
            if (hint < 0) return index
            val distance = kotlin.math.abs(index - hint)
            if (distance < bestDistance) {
                best = index
                bestDistance = distance
            }
            searchFrom = index + 1
        }
        return if (best >= 0) best else null
    }

    fun contentHashV1(rawText: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalizeV1(rawText).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }
}

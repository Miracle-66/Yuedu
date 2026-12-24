package io.legado.core.txt

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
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
        var matchCount = 0
        var tied = false
        while (searchFrom + needle.length <= end) {
            val index = canonicalText.indexOf(needle, searchFrom)
            if (index < 0 || index + needle.length > end) break
            if (hint < 0) {
                matchCount++
                if (matchCount > 1) return null
                best = index
            } else {
                val distance = kotlin.math.abs(index - hint)
                if (distance < bestDistance) {
                    best = index
                    bestDistance = distance
                    tied = false
                } else if (distance == bestDistance) {
                    tied = true
                }
            }
            searchFrom = index + 1
        }
        return when {
            hint < 0 -> if (matchCount == 1) best else null
            tied || best < 0 -> null
            else -> best
        }
    }

    fun strictDecode(bytes: ByteArray, charset: Charset): String? {
        return try {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    fun contentHashV1(rawText: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalizeV1(rawText).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    data class TextRule(
        val id: String,
        val priority: Int,
        val target: String,
        val find: String,
        val put: String
    )

    data class TextPatch(
        val from: Int,
        val to: Int,
        val original: String,
        val replacement: String,
        val rule: String
    )

    fun compileBody(raw: String, rules: List<TextRule>): List<TextPatch> {
        val patches = mutableListOf<TextPatch>()
        val ids = mutableSetOf<String>()
        val ordered = rules.sortedWith(
            compareBy({ it.priority }, { it.id })
        )
        for (r in ordered) {
            if (
                r.id.isBlank() ||
                !r.id.matches(Regex("^[a-z0-9-]+$")) ||
                !ids.add(r.id) ||
                r.target != "body" ||
                r.find.isEmpty() ||
                r.put.contains('\r') ||
                r.put.contains('\n') ||
                r.find.contains('\r') ||
                r.find.contains('\n')
            ) {
                throw IllegalArgumentException("unsupported rule")
            }
            var i = 0
            while (i >= 0 && i < raw.length) {
                i = raw.indexOf(r.find, i)
                if (i < 0) break
                val to = i + r.find.length
                assertBoundary(raw, i)
                assertBoundary(raw, to)
                if (patches.none { it.from < to && i < it.to }) {
                    patches.add(
                        TextPatch(
                            from = i,
                            to = to,
                            original = r.find,
                            replacement = r.put,
                            rule = r.id
                        )
                    )
                }
                i = to
            }
        }
        return patches.sortedBy { it.from }
    }

    fun applyApproved(raw: String, approved: List<TextPatch>): String {
        var cursor = 0
        val chunks = StringBuilder()
        for (p in approved.sortedBy { it.from }) {
            assertBoundary(raw, p.from)
            assertBoundary(raw, p.to)
            if (
                p.from < cursor ||
                p.to <= p.from ||
                raw.substring(p.from, p.to) != p.original
            ) {
                throw IllegalArgumentException("Stale or overlapping patch")
            }
            chunks.append(raw, cursor, p.from)
            chunks.append(p.replacement)
            cursor = p.to
        }
        chunks.append(raw, cursor, raw.length)
        return chunks.toString()
    }

    data class PointResult(val raw: Int, val status: String)
    data class AnchorResult(val offset: Int, val status: String)
    sealed class RangeResult {
        data class Exact(val lo: Int, val hi: Int) : RangeResult()
        object Review : RangeResult()
    }

    data class EditionMap(
        val next: String,
        val point: (Int) -> PointResult,
        val anchor: (Int) -> AnchorResult,
        val range: (Int, Int) -> RangeResult
    )

    fun editionMap(raw: String, approved: List<TextPatch>): EditionMap {
        val patches = approved.sortedBy { it.from }
        val next = applyApproved(raw, patches)
        if (normalizeV1(next).isEmpty()) {
            throw IllegalArgumentException("empty result")
        }
        fun point(i: Int): PointResult {
            assertBoundary(raw, i)
            var delta = 0
            for (p in patches) {
                if (i < p.from) break
                if (i < p.to) {
                    return PointResult(p.from + delta, "review")
                }
                delta += p.replacement.length - (p.to - p.from)
            }
            return PointResult(i + delta, "exact")
        }
        fun anchor(offset: Int): AnchorResult {
            val mapped = point(toRawOffset(raw, offset))
            return AnchorResult(toCanonicalOffset(next, mapped.raw), mapped.status)
        }
        fun range(lo: Int, hi: Int): RangeResult {
            if (hi <= lo) {
                throw IllegalArgumentException("nonempty selection required")
            }
            val a = toRawOffset(raw, lo)
            val b = toRawOffset(raw, hi)
            if (patches.any { it.from < b && a < it.to }) {
                return RangeResult.Review
            }
            return RangeResult.Exact(
                lo = toCanonicalOffset(next, point(a).raw),
                hi = toCanonicalOffset(next, point(b).raw)
            )
        }
        return EditionMap(next, ::point, ::anchor, ::range)
    }
}

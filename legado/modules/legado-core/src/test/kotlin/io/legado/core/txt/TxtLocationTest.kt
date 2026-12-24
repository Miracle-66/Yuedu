package io.legado.core.txt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class TxtLocationTest {

    private val raw = "\uFEFF第一章 开始\r\n　　他站在窗前，望着街道。\n第二章 夜色"

    @Test
    fun matchesV1Fixture() {
        val text = TxtLocation.normalizeV1(raw)
        assertEquals(21, text.length)
        assertEquals(11, text.indexOf("望"))
        assertEquals(
            "1b58412942d7614ae21fe0a6272e911db6b0f584c359d3c56cea656b1e75a533",
            TxtLocation.contentHashV1(raw)
        )
    }

    @Test
    fun roundTripsCanonicalOffsetsAndRejectsSplitSurrogatePairs() {
        for (i in 0..21) {
            assertEquals(
                i,
                TxtLocation.toCanonicalOffset(raw, TxtLocation.toRawOffset(raw, i))
            )
        }
        assertFailsWith<IllegalArgumentException> {
            TxtLocation.toRawOffset("甲𠀀乙", 2)
        }
        assertEquals(4, TxtLocation.toRawOffset("甲 𠀀乙", 3))
    }

    @Test
    fun rejectsInvalidOffsets() {
        assertFailsWith<IllegalArgumentException> {
            TxtLocation.toRawOffset(raw, -1)
        }
        assertFailsWith<IllegalArgumentException> {
            TxtLocation.toRawOffset(raw, 22)
        }
        assertFailsWith<IllegalArgumentException> {
            TxtLocation.toCanonicalOffset(raw, raw.length + 1)
        }
        assertFailsWith<IllegalArgumentException> {
            TxtLocation.toCanonicalOffset("甲𠀀乙", 2)
        }
    }

    @Test
    fun mapsRawLineStartsAndCanonicalOffsets() {
        val sourceMap = TxtLocation.buildTxtSourceMap(raw)
        assertEquals(listOf(0, 9, 23), sourceMap.rawStarts.toList())
        assertEquals(listOf(0, 5, 16), sourceMap.canonicalStarts.toList())
        assertEquals(21, sourceMap.totalLength)
        assertEquals(5, TxtLocation.getCanonicalOffsetAtRawStart(sourceMap, 9))
        assertNull(TxtLocation.getCanonicalOffsetAtRawStart(sourceMap, 1))
        assertEquals(9, TxtLocation.getRawStartAtCanonicalOffset(sourceMap, 5))
        assertEquals(23, TxtLocation.getRawStartAtCanonicalOffset(sourceMap, 16))
        assertNull(TxtLocation.getRawStartAtCanonicalOffset(sourceMap, 21))
    }

    @Test
    fun locatesNormalizedSnippetAndHonorsHint() {
        assertEquals(
            5,
            TxtLocation.locateNormalizedSnippet(
                TxtLocation.normalizeV1(raw),
                "　　他站在窗前，望着街道"
            )
        )
        assertNull(TxtLocation.locateNormalizedSnippet("甲乙丙", "不存在"))
        assertEquals(
            2,
            TxtLocation.locateNormalizedSnippet("甲乙甲乙甲", "甲乙", hint = 3)
        )
        assertNull(TxtLocation.locateNormalizedSnippet("甲乙甲乙甲", "甲乙"))
        assertNull(TxtLocation.locateNormalizedSnippet("甲乙甲乙甲", "甲乙", hint = 1))
    }

    @Test
    fun strictDecodeRejectsMalformedBytes() {
        val text = "甲𠀀乙"
        assertEquals(
            text,
            TxtLocation.strictDecode(text.toByteArray(Charsets.UTF_8), Charsets.UTF_8)
        )
        assertNull(
            TxtLocation.strictDecode(byteArrayOf(0xC3.toByte(), 0x28), Charsets.UTF_8)
        )
    }
}

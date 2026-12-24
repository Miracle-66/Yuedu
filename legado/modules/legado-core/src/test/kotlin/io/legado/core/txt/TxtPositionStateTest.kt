package io.legado.core.txt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TxtPositionStateTest {

    private val base = TxtPositionState(
        main = 15,
        peek = null,
        length = 21,
        furthest = 16,
        seq = 9,
        dirty = false
    )

    @Test
    fun previewFromZeroAndCancel() {
        var state = TxtPositionStateReducer.reduce(
            base,
            TxtPositionEvent.Preview(0)
        )
        state = TxtPositionStateReducer.reduce(
            state,
            TxtPositionEvent.Turn(3)
        )
        assertEquals(15, state.main)
        assertEquals(3, state.peek)
        assertEquals(
            base,
            TxtPositionStateReducer.reduce(state, TxtPositionEvent.Return)
        )
    }

    @Test
    fun adoptsEarlierOffsetWithoutLoweringFurthest() {
        val result = TxtPositionStateReducer.reduce(
            base.copy(peek = 2),
            TxtPositionEvent.Adopt
        )
        assertEquals(
            base.copy(main = 2, dirty = true, seq = 10),
            result
        )
        assertSame(
            base,
            TxtPositionStateReducer.reduce(base, TxtPositionEvent.Restore(2))
        )
        assertSame(
            base,
            TxtPositionStateReducer.reduce(base, TxtPositionEvent.Adopt)
        )
    }

    @Test
    fun turnWithoutPreviewWritesMain() {
        val turned = TxtPositionStateReducer.reduce(
            base,
            TxtPositionEvent.Turn(5)
        )
        assertEquals(5, turned.main)
        assertEquals(10, turned.seq)
        assertTrue(turned.dirty)
        val previewed = TxtPositionStateReducer.reduce(
            base,
            TxtPositionEvent.Preview(4)
        )
        val inside = TxtPositionStateReducer.reduce(
            previewed,
            TxtPositionEvent.Turn(6)
        )
        assertEquals(15, inside.main)
        assertEquals(6, inside.peek)
    }

    @Test
    fun rejectsInvalidOffsets() {
        assertFailsWith<IllegalArgumentException> {
            TxtPositionStateReducer.reduce(base, TxtPositionEvent.Preview(-1))
        }
        assertFailsWith<IllegalArgumentException> {
            TxtPositionStateReducer.reduce(base, TxtPositionEvent.Turn(22))
        }
    }

    @Test
    fun mergesRangesAndPrunesTimeline() {
        assertEquals(
            listOf(0 to 8, 9 to 10),
            TxtPositionStateReducer.mergeRanges(
                listOf(4 to 7, 0 to 5, 7 to 8, 9 to 10)
            )
        )
        val events = (0 until 130).map {
            TxtCheckpoint(
                id = "e$it",
                at = it.toLong(),
                offset = it,
                reason = "reading",
                fixed = it == 0,
                pending = it == 1
            )
        }
        val pruned = TxtPositionStateReducer.pruneCheckpoints(events, 100, 10)
        assertEquals(100, pruned.size)
        assertEquals("e0", pruned.first().id)
        assertEquals("e1", pruned[1].id)
        assertEquals("e129", pruned.last().id)
        assertTrue((120..129).all { n ->
            pruned.any { it.id == "e$n" }
        })
    }
}

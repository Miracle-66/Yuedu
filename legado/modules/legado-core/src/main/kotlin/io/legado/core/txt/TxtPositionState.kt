package io.legado.core.txt

data class TxtPositionState(
    val main: Int,
    val peek: Int? = null,
    val length: Int,
    val furthest: Int,
    val seq: Long,
    val dirty: Boolean
)

sealed class TxtPositionEvent {
    data class Preview(val offset: Int) : TxtPositionEvent()
    data class Turn(val offset: Int) : TxtPositionEvent()
    data class Restore(val offset: Int) : TxtPositionEvent()
    object Adopt : TxtPositionEvent()
    object Return : TxtPositionEvent()
}

data class TxtCheckpoint(
    val id: String,
    val at: Long,
    val offset: Int,
    val reason: String,
    val fixed: Boolean = false,
    val pending: Boolean = false
)

object TxtPositionStateReducer {
    private fun requireOffset(offset: Int, length: Int) {
        require(offset in 0..length) { "offset" }
    }

    fun reduce(state: TxtPositionState, event: TxtPositionEvent): TxtPositionState {
        if (event is TxtPositionEvent.Return) {
            return state.copy(peek = null)
        }
        if (event is TxtPositionEvent.Adopt && state.peek == null) {
            return state
        }
        val k: Int = when (event) {
            is TxtPositionEvent.Preview -> event.offset
            is TxtPositionEvent.Turn -> event.offset
            is TxtPositionEvent.Adopt -> state.peek ?: return state
            else -> return state
        }
        requireOffset(k, state.length)
        if (event is TxtPositionEvent.Preview ||
            (event is TxtPositionEvent.Turn && state.peek != null)
        ) {
            return state.copy(peek = k)
        }
        if (k == state.main) {
            return state.copy(peek = null)
        }
        return state.copy(
            main = k,
            peek = null,
            furthest = maxOf(state.furthest, k),
            seq = state.seq + 1,
            dirty = true
        )
    }

    fun mergeRanges(ranges: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        for ((lo, hi) in ranges.sortedBy { it.first }) {
            require(lo >= 0 && hi >= lo) { "range" }
            if (lo == hi) continue
            val last = out.lastOrNull()
            if (last != null && lo <= last.second) {
                out[out.lastIndex] = last.first to maxOf(hi, last.second)
            } else {
                out.add(lo to hi)
            }
        }
        return out
    }

    fun pruneCheckpoints(
        events: List<TxtCheckpoint>,
        limit: Int = 100,
        recoverable: Int = 10
    ): List<TxtCheckpoint> {
        if (events.size <= limit) return events.toList()
        val keep = mutableSetOf<String>()
        for (event in events) {
            if (event.fixed || event.pending || event.reason == "conflict") {
                keep.add(event.id)
            }
        }
        val seenOffsets = mutableSetOf<Int>()
        for (i in events.indices.reversed()) {
            if (seenOffsets.size >= recoverable) break
            val event = events[i]
            if (seenOffsets.add(event.offset)) {
                keep.add(event.id)
            }
        }
        for (i in events.indices.reversed()) {
            if (keep.size >= limit) break
            keep.add(events[i].id)
        }
        return events.filter { it.id in keep }
    }
}

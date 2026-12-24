package io.legado.core.txt

data class UnchangedRange(
    val oldLo: Int,
    val oldHi: Int,
    val newLo: Int
)

sealed class TxtPointMigration {
    data class Exact(val offset: Int) : TxtPointMigration()
    object Review : TxtPointMigration()
}

sealed class TxtRangeMigration {
    data class Exact(val lo: Int, val hi: Int) : TxtRangeMigration()
    object Review : TxtRangeMigration()
}

object TxtEditionMigration {
    fun validateUnchangedRanges(
        ranges: List<List<Int>>,
        oldTotal: Int? = null,
        newTotal: Int? = null
    ): List<UnchangedRange> {
        val result = mutableListOf<UnchangedRange>()
        var prevOldEnd = 0
        var prevNewEnd = 0
        for ((index, raw) in ranges.withIndex()) {
            if (raw.size != 3) throw IllegalArgumentException("invalid unchanged range")
            val (oldLo, oldHi, newLo) = raw
            if (oldLo < 0 || oldHi <= oldLo || newLo < 0 ||
                (oldTotal != null && oldHi > oldTotal) ||
                (newTotal != null && newLo + (oldHi - oldLo) > newTotal)
            ) {
                throw IllegalArgumentException("invalid unchanged range")
            }
            val newHi = newLo + (oldHi - oldLo)
            if (index > 0 && (oldLo < prevOldEnd || newLo < prevNewEnd)) {
                throw IllegalArgumentException("overlapping or unsorted ranges")
            }
            prevOldEnd = oldHi
            prevNewEnd = newHi
            result.add(UnchangedRange(oldLo, oldHi, newLo))
        }
        return result
    }

    fun migrateOffset(
        ranges: List<List<Int>>,
        oldOffset: Int,
        oldTotal: Int? = null,
        newTotal: Int? = null
    ): TxtPointMigration {
        if (oldOffset < 0 || (oldTotal != null && oldOffset > oldTotal)) {
            throw IllegalArgumentException("invalid offset")
        }
        val valid = validateUnchangedRanges(ranges, oldTotal, newTotal)
        for (range in valid) {
            if (oldOffset in range.oldLo until range.oldHi) {
                return TxtPointMigration.Exact(
                    range.newLo + (oldOffset - range.oldLo)
                )
            }
            if (oldOffset == range.oldHi &&
                oldTotal != null &&
                oldOffset == oldTotal
            ) {
                return TxtPointMigration.Exact(
                    range.newLo + (range.oldHi - range.oldLo)
                )
            }
        }
        return TxtPointMigration.Review
    }

    fun migrateRange(
        ranges: List<List<Int>>,
        lo: Int,
        hi: Int,
        oldTotal: Int? = null,
        newTotal: Int? = null
    ): TxtRangeMigration {
        if (lo < 0 || hi <= lo || (oldTotal != null && hi > oldTotal)) {
            throw IllegalArgumentException("invalid selection")
        }
        val valid = validateUnchangedRanges(ranges, oldTotal, newTotal)
        for (range in valid) {
            if (lo >= range.oldLo && hi <= range.oldHi) {
                return TxtRangeMigration.Exact(
                    lo = range.newLo + (lo - range.oldLo),
                    hi = range.newLo + (hi - range.oldLo)
                )
            }
        }
        return TxtRangeMigration.Review
    }
}

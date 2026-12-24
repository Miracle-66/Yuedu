package io.legado.core.txt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TxtEditionMigrationTest {

    private val ranges = listOf(listOf(3, 4, 0), listOf(6, 7, 5))

    @Test
    fun mapsOffsetsInUnchangedRanges() {
        assertEquals(
            TxtPointMigration.Exact(5),
            TxtEditionMigration.migrateOffset(ranges, 6, 7, 6)
        )
        assertEquals(
            TxtPointMigration.Exact(0),
            TxtEditionMigration.migrateOffset(ranges, 3, 7, 6)
        )
        assertEquals(
            TxtPointMigration.Exact(6),
            TxtEditionMigration.migrateOffset(ranges, 7, 7, 6)
        )
    }

    @Test
    fun reviewInsideChangedRegions() {
        for (offset in listOf(1, 4, 5)) {
            assertEquals(
                TxtPointMigration.Review,
                TxtEditionMigration.migrateOffset(ranges, offset, 7, 6)
            )
        }
    }

    @Test
    fun migratesSelectionsInsideOneUnchangedRange() {
        assertEquals(
            TxtRangeMigration.Exact(0, 1),
            TxtEditionMigration.migrateRange(ranges, 3, 4, 7, 6)
        )
        assertEquals(
            TxtRangeMigration.Exact(5, 6),
            TxtEditionMigration.migrateRange(ranges, 6, 7, 7, 6)
        )
        assertEquals(
            TxtRangeMigration.Review,
            TxtEditionMigration.migrateRange(ranges, 0, 3, 7, 6)
        )
        assertEquals(
            TxtRangeMigration.Review,
            TxtEditionMigration.migrateRange(ranges, 3, 5, 7, 6)
        )
    }

    @Test
    fun rejectsInvalidRangesAndSelections() {
        assertFailsWith<IllegalArgumentException> {
            TxtEditionMigration.validateUnchangedRanges(listOf(listOf(4, 3, 0)))
        }
        assertFailsWith<IllegalArgumentException> {
            TxtEditionMigration.validateUnchangedRanges(
                listOf(listOf(3, 5, 0), listOf(4, 6, 2))
            )
        }
        assertFailsWith<IllegalArgumentException> {
            TxtEditionMigration.validateUnchangedRanges(
                listOf(listOf(3, 5, 0), listOf(6, 8, 1))
            )
        }
        assertFailsWith<IllegalArgumentException> {
            TxtEditionMigration.migrateOffset(ranges, -1, 7, 6)
        }
        assertFailsWith<IllegalArgumentException> {
            TxtEditionMigration.migrateOffset(ranges, 8, 7, 6)
        }
        assertFailsWith<IllegalArgumentException> {
            TxtEditionMigration.migrateRange(ranges, 3, 3, 7, 6)
        }
    }
}

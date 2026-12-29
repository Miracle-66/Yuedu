package yuedu.app

import kotlin.test.*

class PageRangesTest {
    private val h={_:Int->10}
    private val g={_:Int->0}

    @Test fun chapterStartsNewColumn() {
        // 3 rows per column at height 35; row 5 is a chapter heading that would otherwise fit mid-column.
        assertEquals(listOf(0,3,6,9),columnStarts(12,35,h,g))
        assertEquals(listOf(0,3,5,8,11),columnStarts(12,35,h,g,{it==5},1))
    }

    @Test fun chapterStartsOnLeftColumnOfNewPage() {
        // Heading midway through the left column: the right column of that page stays blank.
        assertEquals(listOf(0,2,2,5,8,11),columnStarts(12,35,h,g,{it==2},2))
        // Heading encountered while filling the right column moves to the next page's left column.
        assertEquals(listOf(0,3,5,8,11),columnStarts(12,35,h,g,{it==5},2))
    }

    @Test fun backTurnStopsAtChapterAndPageHeight() {
        assertEquals(0,pageStartBefore(3,12,35,1,h,g))
        assertEquals(3,pageStartBefore(6,12,35,1,h,g))
        assertEquals(0,pageStartBefore(6,12,35,2,h,g))
        assertEquals(5,pageStartBefore(8,12,35,1,h,g,{it==5}))
        assertEquals(2,pageStartBefore(5,12,35,2,h,g,{it==2}))
    }

    @Test fun backTurnStopsBeforeChapterAfterShortRightColumn() {
        // Height overflow leaves a single row in the right column before the chapter at row 4.
        assertEquals(listOf(0,3,4,7,10),columnStarts(12,35,h,g,{it==4},2))
        assertEquals(0,pageStartBefore(4,12,35,2,h,g,{it==4}))
        // Chapter heading right after a full overflow column: previous page starts at 0.
        assertEquals(listOf(0,3,6,9),columnStarts(12,35,h,g,{it==6},2))
        assertEquals(0,pageStartBefore(6,12,35,2,h,g,{it==6}))
    }

    @Test fun positionsSnapToCanonicalPageStarts() {
        // Break at 5, one column: page starts [0,3,5,8,11].
        assertEquals(0,pageStartAt(0,12,35,1,h,g,{it==5}))
        assertEquals(0,pageStartAt(2,12,35,1,h,g,{it==5}))
        assertEquals(3,pageStartAt(4,12,35,1,h,g,{it==5}))
        assertEquals(5,pageStartAt(5,12,35,1,h,g,{it==5}))
        assertEquals(5,pageStartAt(7,12,35,1,h,g,{it==5}))
        assertEquals(8,pageStartAt(9,12,35,1,h,g,{it==5}))
        // Break at 2, two columns: grid [0,2,2,5,8,11], page starts 0,2,8.
        assertEquals(0,pageStartAt(1,12,35,2,h,g,{it==2}))
        assertEquals(2,pageStartAt(3,12,35,2,h,g,{it==2}))
        assertEquals(2,pageStartAt(7,12,35,2,h,g,{it==2}))
        assertEquals(8,pageStartAt(8,12,35,2,h,g,{it==2}))
        assertEquals(8,pageStartAt(11,12,35,2,h,g,{it==2}))
        // Break at 4, two columns: grid [0,3,4,7,10], page starts 0,4,10.
        assertEquals(0,pageStartAt(3,12,35,2,h,g,{it==4}))
        assertEquals(4,pageStartAt(6,12,35,2,h,g,{it==4}))
    }
}

package yuedu.app

// End-exclusive ranges, including the last partial column. Always consume at least one row.
// breakBefore(i) starts row i at the top of a fresh column; in multi-column mode the rest of the
// current page is left blank so a chapter always begins on the left column of a new page.
internal fun columnStarts(count:Int, height:Int, rowHeight:(Int)->Int, gap:(Int)->Int,
                         breakBefore:(Int)->Boolean={false}, columns:Int=1):List<Int> = buildList {
    var used=0
    for (i in 0 until count) {
        val h=rowHeight(i)
        if (i==0) { add(i); used=0 }
        else if (breakBefore(i)) {
            while (size % columns != 0) add(i)
            add(i); used=0
        } else if (used+h>height) { add(i); used=0 }
        used+=h+gap(i)
    }
}

private fun chapterAnchor(row:Int, breakBefore:(Int)->Boolean):Int {
    var a=row
    while(a>0 && !breakBefore(a)) a--
    return a
}

// Canonical page boundaries are grid positions multiple of `columns` counted from the chapter
// anchor, since a chapter break leaves the rest of its page blank. Rows after the anchor replay
// the same grid as the forward turns, so walking it gives exact page starts.
private fun pageBoundaries(anchor:Int, count:Int, height:Int, columns:Int, rowHeight:(Int)->Int,
                           gap:(Int)->Int, breakBefore:(Int)->Boolean):List<Int> =
    columnStarts(count, height, {rowHeight(anchor+it)}, {gap(anchor+it)}, {breakBefore(anchor+it)}, columns)
        .filterIndexed { i,_ -> i % columns == 0 }.map { it + anchor }

// Page start of the page containing `row` (the largest boundary not after `row`).
internal fun pageStartAt(row:Int, count:Int, height:Int, columns:Int, rowHeight:(Int)->Int, gap:(Int)->Int,
                         breakBefore:(Int)->Boolean={false}):Int {
    if(row<=0 || count<=0) return 0
    val r=row.coerceAtMost(count-1)
    val anchor=chapterAnchor(r,breakBefore)
    return pageBoundaries(anchor, count-anchor, height, columns, rowHeight, gap, breakBefore)
        .lastOrNull { it<=r } ?: anchor
}

// Page start immediately before `from` (a page start). A chapter may cut the previous page short,
// so the grid is replayed from the chapter anchor before `from` rather than walked back by height.
internal fun pageStartBefore(from:Int, count:Int, height:Int, columns:Int, rowHeight:(Int)->Int, gap:(Int)->Int,
                             breakBefore:(Int)->Boolean={false}):Int {
    if(from<=0 || count<=0) return 0
    val anchor=chapterAnchor((from-1).coerceAtMost(count-1),breakBefore)
    return pageBoundaries(anchor, count-anchor, height, columns, rowHeight, gap, breakBefore)
        .lastOrNull { it<from } ?: anchor
}

internal fun seekPosition(fraction:Float,start:Int,end:Int):Int =
    start+((end-start).coerceAtLeast(0)*fraction.coerceIn(0f,1f).toDouble()).toInt()

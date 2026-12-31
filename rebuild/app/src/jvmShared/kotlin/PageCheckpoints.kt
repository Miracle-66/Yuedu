package yuedu.app

import java.util.TreeSet

// Session-local, scoped to a single layout. Never retain TextLayoutResult or write UI pages to the journal.
internal class PageCheckpoints {
    private val sources=TreeSet<Int>()

    fun boundaries(rows:List<VisualRow>,height:Int,columns:Int,bookStart:Boolean):List<Int> {
        if(rows.isEmpty()) return emptyList()
        val saved=if(bookStart) null else sources.ceiling(rows.first().source)
        val anchor=if(saved==null) 0 else rows.indexOfFirst { it.source==saved }.coerceAtLeast(0)
        fun pages(from:Int,to:Int)=columnStarts(to-from,height,{rows[from+it].height},
            {rows[from+it].gap},{rows[from+it].chapter},columns)
            .filterIndexed { i,_ -> i%columns==0 }.map { it+from }
        // Only the prefix before the first known boundary is provisional.
        return pages(0,anchor)+pages(anchor,rows.size)
    }

    fun record(rows:List<VisualRow>,pages:List<Int>,bookStart:Boolean) {
        var trusted=bookStart
        for(i in pages) {
            val row=rows[i]
            trusted=trusted || row.chapter || row.source in sources
            if(trusted) sources.add(row.source)
        }
        // A random seek may have no preceding checkpoint. Establish a local grid for its next window.
        if(!trusted) pages.drop(1).forEach { sources.add(rows[it].source) }
        while(sources.size>8192) {
            val mid=rows[rows.size/2].source
            if(mid-sources.first()>sources.last()-mid) sources.pollFirst() else sources.pollLast()
        }
    }
}

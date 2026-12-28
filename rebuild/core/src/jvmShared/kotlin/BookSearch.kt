package yuedu

data class SearchHit(val pos:Int,val lineStart:Int,val line:String)

fun searchBook(bf:BookFile,query:String,limit:Int=100,ignoreCase:Boolean=true):List<SearchHit>{
    require(query.isNotEmpty()){"空查询"}
    require(limit>0)
    val needle=if(ignoreCase) query.lowercase() else query
    val hits=ArrayList<SearchHit>()
    bf.scan{ l->
        val hay=if(ignoreCase) l.text.lowercase() else l.text
        var at=hay.indexOf(needle)
        while(at>=0 && hits.size<limit){
            hits.add(SearchHit(l.start+at,l.start,l.text))
            at=hay.indexOf(needle,at+needle.length)
        }
        hits.size>=limit
    }
    return hits
}

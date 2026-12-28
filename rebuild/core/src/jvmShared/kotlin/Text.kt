package yuedu

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.security.MessageDigest
import com.google.gson.JsonParser
import com.google.re2j.Pattern

fun decode(bytes:ByteArray,encoding:String?=null):String {
    fun read(name:String)=Charset.forName(name).newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    val bom=bytes.take(2).map { it.toInt() and 255 }
    val text=when {
        encoding!=null -> read(encoding)
        bom==listOf(255,254) || bom==listOf(254,255) -> read("UTF-16")
        else -> try {read("UTF-8")} catch(_:java.nio.charset.CharacterCodingException){read("GB18030")}
    }
    return text.removePrefix("\uFEFF").replace("\r\n","\n").replace('\r','\n')
}
fun edition(text:String)="v1-"+MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
data class Rule(val id:String,val kind:String,val pattern:Pattern,val replacement:String,val book:String?,val order:Int)
data class Line(val text:String,val source:IntArray,val chapter:String?) {
    fun displayIndex(raw:Int):Int {
        var lo=0; var hi=source.lastIndex
        while(lo<hi){val mid=(lo+hi)/2; if(source[mid]<raw) lo=mid+1 else hi=mid}
        return lo
    }
}
class Rules private constructor(private val rules:List<Rule>) {
    companion object {
        fun load(input:String):Rules {
            require(input.length<=262144)
            val root=JsonParser.parseString(input).asJsonObject
            require(root["version"].asInt==1)
            val ids=mutableSetOf<String>()
            val rows=root["rules"].asJsonArray
            require(rows.size()<=128)
            return Rules(rows.mapNotNull { el ->
                val r=el.asJsonObject
                val id=r["id"].asString
                require(id.isNotBlank() && ids.add(id)){"Duplicate/empty id: $id"}
                if(r["enabled"]?.asBoolean==false) return@mapNotNull null
                val kind=r["kind"].asString
                val p=r["pattern"].asString
                val to=r["replacement"]?.asString?:""
                require(kind in setOf("chapter","title","body") && p.length in 1..512 && to.length<=128 && '\n' !in to && '\r' !in to){id}
                val regex=Pattern.compile(if(r["literal"]?.asBoolean==true) Pattern.quote(p) else p)
                require(!regex.matcher("").find()){id}
                Rule(id,kind,regex,to,r["book"]?.asString,r["order"]?.asInt?:0)
            }.sortedBy {it.order})
        }
    }
    fun render(raw:String,start:Int,book:String):Line=audit(raw,start,book).first
    fun audit(raw:String,start:Int,book:String):Pair<Line,List<String>> {
        require(start>=0 && '\n' !in raw)
        var text=raw
        var map=IntArray(raw.length+1){start+it}
        if(raw.length>32768) return Line(raw,map,null) to emptyList()
        val active=rules.filter {it.book==null || it.book==book}
        val chapter=active.firstOrNull {it.kind=="chapter" && it.pattern.matcher(raw).matches()}?.id
        val target=if(chapter==null) "body" else "title"
        val applied=ArrayList<String>()
        if(chapter!=null) applied.add(chapter)
        for(rule in active){
            if(rule.kind!=target) continue
            val m=rule.pattern.matcher(text)
            if(!m.find()) continue
            val out=StringBuilder(); val origins=ArrayList<Int>(); var cursor=0
            fun append(c:Char,index:Int){
                require(out.length<65536){"Expansion: ${rule.id}"}
                out.append(c); origins.add(map[index])
            }
            do {
                require(m.end()>m.start()){rule.id}
                for(i in cursor until m.start()) append(text[i],i)
                for(c in rule.replacement) append(c,m.start())
                cursor=m.end()
            } while(m.find())
            for(i in cursor until text.length) append(text[i],i)
            origins.add(map.last()); map=origins.toIntArray(); text=out.toString()
            applied.add(rule.id)
        }
        return Line(text,map,chapter) to applied
    }
    fun kindOf(id:String):String?=rules.firstOrNull{it.id==id}?.kind
    fun chapterOf(raw:String,book:String):String? =
        rules.firstOrNull{(it.book==null||it.book==book)&&it.kind=="chapter"&&it.pattern.matcher(raw).matches()}?.id
    fun chapterKey():String=key(rules.filter{it.kind=="chapter"})
    fun displayKey():String=key(rules.filter{it.kind!="chapter"})
    private fun key(list:List<Rule>):String="r1-"+MessageDigest.getInstance("SHA-256")
        .digest(list.joinToString("\n"){"${it.id}|${it.order}|${it.book?:""}|${it.pattern}"}.toByteArray())
        .joinToString(""){"%02x".format(it)}
}

package yuedu

import com.google.gson.Gson
import com.google.gson.JsonObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

const val INDEX_VERSION=1
const val BLOCK_BYTES=65536L

data class Block(val byte:Long,val units:Int)
data class RawLine(val text:String,val start:Int) { val end:Int get()=start+text.length+1 }

private val indexJson=Gson()

class BookIndex(val blocks:List<Block>,val units:Int,val bytes:Long) {
    init { require(blocks.isNotEmpty() && blocks.first().byte==0L && blocks.first().units==0) }
    fun blockOf(pos:Int):Int {
        require(pos in 0..units)
        var lo=0; var hi=blocks.lastIndex
        while(lo<hi){ val mid=(lo+hi+1)/2; if(blocks[mid].units<=pos) lo=mid else hi=mid-1 }
        return lo
    }
    fun save(file:File) {
        val o=JsonObject()
        o.addProperty("version",INDEX_VERSION); o.addProperty("units",units); o.addProperty("bytes",bytes)
        val arr=com.google.gson.JsonArray()
        blocks.forEach{ val a=com.google.gson.JsonArray(); a.add(it.byte); a.add(it.units); arr.add(a) }
        o.add("blocks",arr)
        val tmp=File(file.absolutePath+".tmp")
        tmp.writeText(o.toString())
        java.nio.file.Files.move(tmp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }
    companion object {
        fun load(file:File):BookIndex {
            val o=indexJson.fromJson(file.readText(),JsonObject::class.java)
            require(o["version"].asInt==INDEX_VERSION)
            val blocks=o["blocks"].asJsonArray.map{ val a=it.asJsonArray; Block(a[0].asLong,a[1].asInt) }
            return BookIndex(blocks,o["units"].asInt,o["bytes"].asLong)
        }
    }
}

// Line-aligned blocks: every block starts at a canonical line start, so opening never rescans the book.
class BookFile(val file:File,val index:BookIndex) {
    fun block(i:Int):String {
        val from=index.blocks[i].byte
        val to=if(i+1<index.blocks.size) index.blocks[i+1].byte else index.bytes
        RandomAccessFile(file,"r").use{ raf->
            raf.seek(from)
            val buf=ByteArray((to-from).toInt())
            raf.readFully(buf)
            return String(buf,StandardCharsets.UTF_8)
        }
    }
    fun lines(i:Int):List<RawLine> {
        val text=block(i); val out=ArrayList<RawLine>(); var start=index.blocks[i].units; var pos=0
        while(pos<text.length){
            val nl=text.indexOf('\n',pos)
            val end=if(nl<0) text.length else nl
            out.add(RawLine(text.substring(pos,end),start))
            start+=(end-pos)+1
            pos=if(nl<0) text.length else nl+1
        }
        return out
    }
    fun linesAround(from:Int,want:Int):List<RawLine> {
        val out=ArrayList<RawLine>()
        var i=index.blockOf(from); var end=from
        while(i<index.blocks.size && end-from<want){
            for(l in lines(i)){
                if(l.end<=from) continue
                out.add(l); end=l.end
                if(end-from>=want) break
            }
            i++
        }
        return out
    }
    fun eachLine(f:(RawLine)->Unit){ for(i in index.blocks.indices) lines(i).forEach(f) }
    fun scan(stop:(RawLine)->Boolean){
        for(i in index.blocks.indices) for(l in lines(i)) if(stop(l)) return
    }
    fun linesBefore(from:Int,want:Int):List<RawLine> {
        if(from<=0) return emptyList()
        var i=index.blockOf(from-1)
        val chunks=ArrayList<List<RawLine>>()
        var covered=0
        while(i>=0 && covered<want){
            val ls=lines(i)
            chunks.add(ls)
            covered=from-ls.first().start
            i--
        }
        chunks.reverse()
        val out=ArrayList<RawLine>()
        for(ls in chunks) for(l in ls) if(l.end<=from) out.add(l)
        return out
    }
    fun window(pos:Int,before:Int,after:Int):List<RawLine> = linesBefore(pos,before)+linesAround(pos,after)
}

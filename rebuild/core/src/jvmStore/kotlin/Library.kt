package yuedu

import app.cash.sqldelight.db.SqlDriver
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.UUID
import yuedu.db.LibraryDatabase

data class ShelfRow(val bookId:String,val title:String,val origin:String,val editionId:String,val units:Int,val path:String?,val encoding:String?)
data class ChapterRow(val start:Int,val title:String)
data class ImportResult(val bookId:String,val edition:String,val units:Int,val bytes:Long,val encoding:String,val path:String,val reused:Boolean,val repaired:Boolean=false)
class NeedsConfirmation(val sample:String,val encoding:String):Exception("需要确认编码 $encoding")

class LibraryRepository(driver:SqlDriver,val root:File) {
    internal val lifecycle=Any()
    internal val generations=mutableMapOf<String,Long>()
    private val installLock=Any()
    val db=LibraryDatabase(driver)
    val booksDir=File(root,"books").apply{mkdirs()}
    private val tmpDir=File(root,"tmp").apply{mkdirs()}

    fun reclaimOrphans(){ tmpDir.listFiles()?.forEach{it.delete()} }

    fun shelf():List<ShelfRow> = db.libraryQueries.shelf().executeAsList().map{
        ShelfRow(it.bookId,it.title,it.origin,it.editionId,it.units.toInt(),it.path,it.encoding)
    }
    fun localPath(edition:String):String?=db.libraryQueries.localFile(edition).executeAsOneOrNull()?.path
    fun open(edition:String):BookFile?{
        val path=localPath(edition)?:return null
        val f=File(path); val idx=File(booksDir,edition+".idx.json")
        if(!f.isFile||!idx.isFile) return null
        return runCatching {
            val index=BookIndex.load(idx)
            require(index.bytes==f.length() && index.units>0)
            require(index.blocks.zipWithNext().all { (a,b) -> a.byte<b.byte && a.units<b.units && b.byte<index.bytes && b.units<index.units })
            BookFile(f,index)
        }.getOrNull()
    }
    fun chapters(edition:String,ruleset:String):List<ChapterRow> =
        db.libraryQueries.chapters(edition,ruleset).executeAsList()
            .map{ChapterRow(it.start.toInt(),it.title)}.filter{it.start>=0}

    // True once the chapter index has been built for this edition+ruleset, even if the book has zero chapters
    // (a sentinel row at start=-1 records that scan happened).
    fun chapterIndexed(edition:String,ruleset:String):Boolean =
        db.libraryQueries.chapterIndexCount(edition,ruleset).executeAsOne()>0

    fun rebuildChapters(edition:String,rules:Rules,checkActive:()->Unit={}){
        val generation=synchronized(lifecycle){generations[edition]}
        val bf=open(edition)?:return
        val key=rules.chapterKey()
        val rows=ArrayList<ChapterRow>()
        bf.eachLine{ l->
            checkActive()
            if(rules.chapterOf(l.text,edition)!=null) rows.add(ChapterRow(l.start,l.text.trim()))
        }
        synchronized(lifecycle){
            checkActive()
            if(generation!=generations[edition] || localPath(edition)==null) return
            db.transaction{
                db.libraryQueries.deleteChapters(edition,key)
                rows.forEach{ db.libraryQueries.insertChapter(edition,key,it.start.toLong(),it.title) }
                if(rows.isEmpty()) db.libraryQueries.insertChapter(edition,key,-1L,"")
            }
        }
    }

    fun importTxt(source:File,title:String?=null,encoding:String?=null,rules:Rules?=null,confirm:((String,String)->Boolean)?=null):ImportResult{
        require(source.isFile){"源文件不存在"}
        return importTxt({source.inputStream()},source.name,title,encoding,rules,confirm)
    }
    fun importTxt(open:()->InputStream,name:String,title:String?=null,encoding:String?=null,rules:Rules?=null,confirm:((String,String)->Boolean)?=null):ImportResult{
        val head=open().use{ val b=ByteArray(4); val n=it.read(b); b.copyOf(maxOf(n,0)).map{x->x.toInt() and 255} }
        val detected=when{
            encoding!=null->encoding
            head.take(2)==listOf(255,254)||head.take(2)==listOf(254,255)->"UTF-16"
            head.take(3)==listOf(239,187,191)->"UTF-8"
            else->null
        }
        val tmpFile=File(tmpDir,UUID.randomUUID().toString()+".part")
        var used=detected?:"UTF-8"; var guessed=false
        val streamed=try{
            try{ stream(open,used,tmpFile) }catch(e:CharacterCodingException){
                if(detected!=null) throw e
                tmpFile.delete(); used="GB18030"; guessed=true
                stream(open,used,tmpFile)
            }
        }catch(e:Exception){ tmpFile.delete(); throw e }
        try{
            if(guessed||streamed.suspicious){
                val ok=confirm?.invoke(streamed.sample,used)?:throw NeedsConfirmation(streamed.sample,used)
                if(!ok) throw NeedsConfirmation(streamed.sample,used)
            }
            synchronized(installLock) {
            val target=File(booksDir,streamed.edition+".txt")
            val existing=db.libraryQueries.editionById(streamed.edition).executeAsOneOrNull()
            if(existing!=null){
                val id=streamed.edition
                require(existing.units==streamed.units.toLong()) { "版本长度不匹配" }
                val local=db.libraryQueries.localFile(id).executeAsOneOrNull()
                val intact=target.isFile && target.length()==streamed.bytes && target.sameBytes(tmpFile)
                val index=if(intact) this.open(id)?.index else null
                val repair=local?.path!=target.absolutePath || local.index_version!=INDEX_VERSION.toLong() ||
                    index?.blocks!=streamed.blocks || index.units!=streamed.units || index.bytes!=streamed.bytes
                if(repair){
                    // Same canonical edition: retrying after either atomic replacement is safe.
                    if(!intact) Files.move(tmpFile.toPath(),target.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
                    BookIndex(streamed.blocks,streamed.units,streamed.bytes).save(File(booksDir,"$id.idx.json"))
                    db.transaction {
                        db.libraryQueries.deleteLocalFile(id)
                        db.libraryQueries.insertLocalFile(id,target.absolutePath,used,INDEX_VERSION.toLong())
                        checkNotNull(this@LibraryRepository.open(id)) { "副本校验失败" }
                    }
                }
                tmpFile.delete()
                if(rules!=null && !chapterIndexed(id,rules.chapterKey())) rebuildChapters(id,rules)
                return ImportResult(existing.book,id,streamed.units,streamed.bytes,used,target.absolutePath,true,repair)
            }
            Files.move(tmpFile.toPath(),target.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
            BookIndex(streamed.blocks,streamed.units,streamed.bytes).save(File(booksDir,streamed.edition+".idx.json"))
            val bookId=UUID.randomUUID().toString()
            db.transaction{
                db.libraryQueries.insertBook(bookId,title?:name.substringBeforeLast('.'),"import")
                db.libraryQueries.insertEdition(streamed.edition,bookId,streamed.units.toLong(),1)
                db.libraryQueries.insertLocalFile(streamed.edition,target.absolutePath,used,INDEX_VERSION.toLong())
            }
            if(rules!=null) rebuildChapters(streamed.edition,rules)
            return ImportResult(bookId,streamed.edition,streamed.units,streamed.bytes,used,target.absolutePath,false)
            }
        }catch(e:Exception){ tmpFile.delete(); throw e }
    }

    private fun File.sameBytes(other:File):Boolean = inputStream().use { left ->
        other.inputStream().use { stream ->
            val right=java.io.DataInputStream(stream)
            val a=ByteArray(65536); val b=ByteArray(a.size)
            while(true){
                val n=left.read(a)
                if(n<0) break
                right.readFully(b,0,n)
                if(!a.contentEquals(b)) return false
            }
            right.read()==-1
        }
    }

    fun removeLocalCopy(edition:String):Unit=synchronized(installLock){
        val lf=db.libraryQueries.localFile(edition).executeAsOneOrNull()?:return
        File(lf.path).delete(); File(booksDir,edition+".idx.json").delete()
        db.libraryQueries.deleteLocalFile(edition)
    }
    fun removeFromShelf(bookId:String):Unit=synchronized(installLock){
        synchronized(lifecycle){
        val eds=db.libraryQueries.editionsOfBook(bookId).executeAsList()
        db.transaction{
            db.libraryQueries.deleteSessionsOfBook(bookId)
            eds.forEach{ e->
                db.libraryQueries.deleteChaptersOfEdition(e)
                db.libraryQueries.deleteBookmarksOfEdition(e)
                db.libraryQueries.deleteCheckpointsOfEdition(e)
                db.libraryQueries.deleteLocalFile(e)
                db.libraryQueries.deleteEdition(e)
            }
            db.libraryQueries.deleteBook(bookId)
        }
        eds.forEach { generations[it]=(generations[it] ?: 0L)+1 }
        eds.forEach{ e-> File(booksDir,e+".txt").delete(); File(booksDir,e+".idx.json").delete() }
        }
    }

    fun bookmarks(edition:String)=db.libraryQueries.bookmarks(edition).executeAsList()
    fun addBookmark(edition:String,pos:Int,label:String):String{
        val id=UUID.randomUUID().toString()
        db.libraryQueries.insertBookmark(id,edition,pos.toLong(),label)
        return id
    }
    fun deleteBookmark(id:String){ db.libraryQueries.tombstoneBookmark(id) }

    private class Streamed(val edition:String,val units:Int,val bytes:Long,val blocks:List<Block>,val suspicious:Boolean,val sample:String)

    private fun stream(open:()->InputStream,encoding:String,out:File):Streamed{
        val decoder=Charset.forName(encoding).newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        val digest=MessageDigest.getInstance("SHA-256")
        val blocks=ArrayList<Block>(); blocks.add(Block(0,0))
        var units=0; var bytes=0L; var sinceEntry=0L; var atLineStart=true
        var pendingCr=false; var first=true; var suspicious=false
        val sample=StringBuilder()
        out.outputStream().use{ sink->
            fun writeCanonical(text:String){
                var pos=0
                while(pos<text.length){
                    val nl=text.indexOf('\n',pos)
                    val end=if(nl<0) text.length else nl+1
                    val piece=text.substring(pos,end)
                    if(atLineStart&&sinceEntry>=BLOCK_BYTES){ blocks.add(Block(bytes,units)); sinceEntry=0 }
                    val b=piece.toByteArray(Charsets.UTF_8)
                    sink.write(b); digest.update(b)
                    bytes+=b.size; units+=piece.length; sinceEntry+=b.size
                    atLineStart=nl>=0
                    pos=end
                }
            }
            fun accept(raw:String){
                var s=raw
                if(first){ s=s.removePrefix("\uFEFF"); first=false }
                if('\uFFFD' in s) suspicious=true
                if(sample.length<200) sample.append(s.take(200-sample.length))
                if(pendingCr){ pendingCr=false; if(s.startsWith("\n")) s=s.substring(1) }
                if(s.endsWith("\r")){ pendingCr=true; s=s.dropLast(1)+"\n" }
                s=s.replace("\r\n","\n").replace('\r','\n')
                if(s.isNotEmpty()) writeCanonical(s)
            }
            open().use{ input->
                val chunk=ByteArray(65536); var carry=ByteArray(0); val cb=CharBuffer.allocate(65536)
                while(true){
                    val n=input.read(chunk); val eof=n<0
                    val bytesIn=if(eof) carry else carry+chunk.copyOf(n)
                    val bb=ByteBuffer.wrap(bytesIn)
                    while(true){
                        cb.clear()
                        val r=decoder.decode(bb,cb,eof)
                        cb.flip()
                        if(cb.hasRemaining()) accept(cb.toString())
                        if(r.isUnderflow) break
                        if(r.isOverflow) continue
                        r.throwException()
                    }
                    if(eof){
                        cb.clear(); decoder.flush(cb); cb.flip()
                        if(cb.hasRemaining()) accept(cb.toString())
                        break
                    }
                    carry=bytesIn.copyOfRange(bb.position(),bytesIn.size)
                }
            }
        }
        require(units>0){"空文本"}
        return Streamed("v1-"+digest.digest().joinToString(""){"%02x".format(it)},units,bytes,blocks,suspicious,sample.toString())
    }
}

package yuedu

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryTest {
    private val rulesA=Rules.load("""{"version":1,"rules":[
        {"id":"cn","kind":"chapter","order":10,"enabled":true,"pattern":"^[　 \\t]*(第[零〇一二三四五六七八九十百千万两0-9]+[章节卷回篇]|序章|楔子|尾声|后记|番外).{0,36}$"},
        {"id":"heading-space","kind":"title","order":30,"pattern":"^[　 \\t]+","replacement":""},
        {"id":"example-ad","kind":"body","order":40,"enabled":false,"literal":true,"pattern":"【示例广告】","replacement":""}
    ]}""")
    private val rulesB=Rules.load("""{"version":1,"rules":[
        {"id":"cn","kind":"chapter","order":10,"enabled":true,"pattern":"^[　 \\t]*(第[零〇一二三四五六七八九十百千万两0-9]+[章节卷回篇]|序章|楔子|尾声|后记|番外).{0,36}$"},
        {"id":"heading-space","kind":"title","order":30,"pattern":"^[　 \\t]+","replacement":""},
        {"id":"example-ad","kind":"body","order":40,"enabled":true,"literal":true,"pattern":"【示例广告】","replacement":""}
    ]}""")
    private val rulesC=Rules.load("""{"version":1,"rules":[
        {"id":"cn","kind":"chapter","order":10,"enabled":true,"pattern":"^第[0-9]+章.{0,36}$"},
        {"id":"example-ad","kind":"body","order":40,"enabled":true,"literal":true,"pattern":"【示例广告】","replacement":""}
    ]}""")

    private fun fresh():Pair<LibraryRepository,File>{
        val dir=Files.createTempDirectory("yuedu-p1").toFile()
        return LibraryRepository(libraryDriver(File(dir,"library.db")),dir) to dir
    }
    private fun bigBook(chapters:Int=400):String{
        val sb=StringBuilder()
        val para="清晨的光从窗帘缝隙里漏进来，落在书桌的一角。他把昨夜没读完的那一页折了个角，起身去烧水。"
        for(c in 1..chapters){
            sb.append("第").append(c).append("章 山径").append(c).append("\r\n")
            for(p in 1..60) sb.append(para).append("段落").append(p).append("😀\r\n")
            sb.append("【示例广告】春天来了\r\n")
        }
        return sb.toString()
    }
    private fun write(dir:File,name:String,text:String,charset:String="UTF-8"):File{
        val f=File(dir,name); f.writeText(text,charset(charset)); return f
    }

    @Test fun importIdentityIndexAndChapters(){
        val (repo,dir)=fresh()
        try{
            val raw=bigBook()
            val src=write(dir,"big.txt",raw)
            val canonical=decode(src.readBytes())
            val t0=System.nanoTime()
            val res=repo.importTxt(src,rules=rulesA)
            val importMs=(System.nanoTime()-t0)/1_000_000
            assertEquals(edition(canonical),res.edition)
            assertEquals(canonical.length,res.units)
            assertEquals(canonical.toByteArray(Charsets.UTF_8).size.toLong(),res.bytes)
            assertTrue(res.bytes>2_000_000,"expected a multi-MB book, got ${res.bytes}")
            val bf=repo.open(res.edition); assertNotNull(bf)
            assertTrue(bf.index.blocks.size>20,"expected many sparse blocks")
            bf.index.blocks.drop(1).forEach{ assertTrue(canonical[it.units-1]=='\n',"block not line aligned at ${it.units}") }
            val toc=repo.chapters(res.edition,rulesA.chapterKey())
            assertEquals(400,toc.size)
            assertEquals(0,toc.first().start)
            println("P1 import: ${res.bytes} bytes / ${res.units} units / ${bf.index.blocks.size} blocks / ${toc.size} chapters in $importMs ms")
        } finally { dir.deleteRecursively() }
    }

    @Test fun reopenReadsTargetBlockOnly(){
        val (repo,dir)=fresh()
        try{
            val raw=bigBook()
            val src=write(dir,"big.txt",raw)
            val canonical=decode(src.readBytes())
            val t0=System.nanoTime()
            val res=repo.importTxt(src,rules=rulesA)
            val importMs=(System.nanoTime()-t0)/1_000_000
            val pos=canonical.length/2
            val t1=System.nanoTime()
            val bf=repo.open(res.edition); assertNotNull(bf)
            val lines=bf.linesAround(pos,480)
            val openMs=(System.nanoTime()-t1)/1_000_000
            assertTrue(lines.isNotEmpty())
            assertTrue(lines.first().start<=pos && lines.last().end>pos)
            val joined=lines.joinToString("\n"){it.text}
            val from=lines.first().start
            assertEquals(canonical.substring(from,from+joined.length),joined)
            assertTrue(lines.size<60,"reopen pulled too many lines: ${lines.size}")
            assertTrue(openMs<importMs/5 && openMs<500,"reopen too slow: $openMs ms vs import $importMs ms")
            println("P1 reopen: pos=$pos lines=${lines.size} in $openMs ms (import $importMs ms)")
        } finally { dir.deleteRecursively() }
    }

    @Test fun ruleChangeKeepsIdentityAndRelocatesSameSentence(){
        val (repo,dir)=fresh()
        try{
            val src=write(dir,"ad.txt","第一章 起\r\n【示例广告】春天来了\r\n第2章 数字\r\n正文第二段\r\n")
            val canonical=decode(src.readBytes())
            val res=repo.importTxt(src,rules=rulesA)
            val adStart=canonical.indexOf("【示例广告】春天来了")
            val spring=adStart+6
            val bf=repo.open(res.edition); assertNotNull(bf)
            val rawLine=bf.linesAround(adStart,40).first{it.start==adStart}
            val a=rulesA.render(rawLine.text,rawLine.start,res.edition)
            val saved=a.source[6]
            assertEquals(spring,saved)
            assertEquals('春',a.text[a.displayIndex(saved)])
            val b=rulesB.render(rawLine.text,rawLine.start,res.edition)
            assertEquals("春天来了",b.text)
            assertEquals(0,b.displayIndex(saved))
            assertEquals('春',b.text[b.displayIndex(saved)])
            assertEquals(res.edition,edition(canonical))
            assertEquals(rulesA.chapterKey(),rulesB.chapterKey())
            assertTrue(rulesA.displayKey()!=rulesB.displayKey())
            assertEquals(2,repo.chapters(res.edition,rulesA.chapterKey()).size)
            assertEquals(2,repo.chapters(res.edition,rulesB.chapterKey()).size)
            assertTrue(rulesA.chapterKey()!=rulesC.chapterKey())
            repo.rebuildChapters(res.edition,rulesC)
            assertEquals(1,repo.chapters(res.edition,rulesC.chapterKey()).size)
            assertEquals(2,repo.chapters(res.edition,rulesA.chapterKey()).size)
            assertEquals(res.edition,repo.shelf().single().editionId)
        } finally { dir.deleteRecursively() }
    }

    @Test fun encodingFallbackRequiresConfirmation(){
        val (repo,dir)=fresh()
        try{
            val text="第一章 起\r\n你好，世界\r\n"
            val gb=write(dir,"gb.txt",text,"GB18030")
            assertFailsWith<NeedsConfirmation>{ repo.importTxt(gb) }
            assertEquals(0,File(dir,"tmp").listFiles()!!.size)
            val res=repo.importTxt(gb,confirm={_,_->true})
            assertEquals(edition(decode(gb.readBytes())),res.edition)
            assertEquals("GB18030",res.encoding)
            val u16=File(dir,"u16.txt"); u16.writeBytes(byteArrayOf(0xFF.toByte(),0xFE.toByte())+text.toByteArray(Charsets.UTF_16LE))
            val r2=repo.importTxt(u16)
            assertEquals(edition(decode(u16.readBytes())),r2.edition)
            val r3=repo.importTxt(gb,encoding="GB18030")
            assertTrue(r3.reused)
        } finally { dir.deleteRecursively() }
    }

    @Test fun crlfStraddlingDecodeChunk(){
        val (repo,dir)=fresh()
        try{
            val raw="a".repeat(65535)+"\r\n第二段\r\n"
            val src=write(dir,"straddle.txt",raw)
            val res=repo.importTxt(src)
            val canonical=decode(src.readBytes())
            assertEquals(edition(canonical),res.edition)
            assertEquals(canonical.length,res.units)
            val bf=repo.open(res.edition); assertNotNull(bf)
            assertTrue(bf.linesAround(0,200).none{'\r' in it.text})
        } finally { dir.deleteRecursively() }
    }

    @Test fun orphansAndFailedImportCleanup(){
        val (repo,dir)=fresh()
        try{
            val stray=File(dir,"tmp/stray.part"); stray.parentFile.mkdirs(); stray.writeText("x")
            repo.reclaimOrphans()
            assertTrue(!stray.exists())
            val empty=write(dir,"empty.txt","")
            assertFailsWith<IllegalArgumentException>{ repo.importTxt(empty) }
            assertEquals(0,File(dir,"tmp").listFiles()!!.size)
            assertEquals(0,repo.shelf().size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun dedupeAndSameTitleDifferentEdition(){
        val (repo,dir)=fresh()
        try{
            val one=write(dir,"same.txt","第一章 起\r\n甲\r\n")
            val first=repo.importTxt(one,title="同名书")
            val again=repo.importTxt(one,title="同名书")
            assertTrue(again.reused)
            assertEquals(first.edition,again.edition)
            assertEquals(1,repo.shelf().size)
            val two=write(dir,"other.txt","第一章 起\r\n乙\r\n")
            val second=repo.importTxt(two,title="同名书")
            assertTrue(!second.reused)
            assertTrue(first.edition!=second.edition)
            assertEquals(2,repo.shelf().size)
            assertEquals(2,repo.shelf().map{it.bookId}.distinct().size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun removeLocalCopyVersusRemoveFromShelf(){
        val (repo,dir)=fresh()
        try{
            val src=write(dir,"book.txt","第一章 起\r\n正文\r\n")
            val res=repo.importTxt(src)
            repo.removeLocalCopy(res.edition)
            val row=repo.shelf().single()
            assertNull(row.path)
            assertNull(repo.open(res.edition))
            assertTrue(!File(res.path).exists())
            repo.removeFromShelf(row.bookId)
            assertEquals(0,repo.shelf().size)
            assertTrue(!File(dir,"books/${res.edition}.idx.json").exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun bookmarkTombstone(){
        val (repo,dir)=fresh()
        try{
            val src=write(dir,"bm.txt","第一章 起\r\n正文\r\n")
            val res=repo.importTxt(src)
            val id=repo.addBookmark(res.edition,10,"标记")
            assertEquals(1,repo.bookmarks(res.edition).size)
            repo.deleteBookmark(id)
            assertEquals(0,repo.bookmarks(res.edition).size)
        } finally { dir.deleteRecursively() }
    }
}

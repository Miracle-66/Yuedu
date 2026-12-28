package yuedu

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RuleSearchStatsTest {
    private val adOff="""{"version":1,"rules":[
        {"id":"cn","kind":"chapter","order":10,"enabled":true,"pattern":"^第[0-9]+章.{0,36}$"},
        {"id":"example-ad","kind":"body","order":40,"enabled":false,"literal":true,"pattern":"【示例广告】","replacement":""}
    ]}"""
    private val adOn="""{"version":1,"rules":[
        {"id":"cn","kind":"chapter","order":10,"enabled":true,"pattern":"^第[0-9]+章.{0,36}$"},
        {"id":"example-ad","kind":"body","order":40,"enabled":true,"literal":true,"pattern":"【示例广告】","replacement":""}
    ]}"""

    private fun fresh():Pair<LibraryRepository,File>{
        val dir=Files.createTempDirectory("yuedu-p1b").toFile()
        return LibraryRepository(libraryDriver(File(dir,"library.db")),dir) to dir
    }
    private fun sampleBook(dir:File):Triple<LibraryRepository,ImportResult,File>{
        val sb=StringBuilder("第1章 起\n")
        for(i in 1..3000) sb.append("段落").append(i).append(" 内容内容内容内容内容内容内容内容\n")
        sb.append("【示例广告】春天来了\n末行标记\n")
        val src=File(dir,"sample.txt"); src.writeText(sb.toString())
        val repo=LibraryRepository(libraryDriver(File(dir,"library.db")),dir)
        return Triple(repo,repo.importTxt(src,rules=Rules.load(adOff)),src)
    }

    @Test fun ruleSnapshotPreviewAndAtomicSwitch(){
        val dir=Files.createTempDirectory("yuedu-rules").toFile()
        try{
            val store=RuleStore(dir)
            assertEquals("【示例广告】春天",store.load().render("【示例广告】春天",0,"b").text)
            assertFailsWith<Exception>{ store.parse("""{"version":2,"rules":[]}""") }
            assertTrue(!store.exists())
            val (repo,res,_)=sampleBook(dir)
            val bf=repo.open(res.edition)
            assertNotNull(bf)
            val sample=bf.linesAround(bf.index.units-200,400)
            val preview=store.preview(adOn,sample,res.edition)
            val ad=preview.hits.first{it.id=="example-ad"}
            assertEquals(1,ad.hits)
            assertEquals("body",ad.kind)
            assertTrue(ad.before.contains("【示例广告】"))
            assertTrue(!ad.after.contains("【示例广告】"))
            assertTrue(!store.exists())
            store.commit(adOn)
            assertTrue(store.exists())
            assertEquals(adOn,store.export())
            assertEquals("春天来了",store.load().render("【示例广告】春天来了",0,res.edition).text)
            assertFailsWith<Exception>{ store.commit("""{"version":1,"rules":[{"id":"x","kind":"body","pattern":"("}]}""") }
            assertEquals(adOn,store.export())
            store.commit(adOff,res.edition)
            assertEquals("【示例广告】春天来了",store.load(res.edition).render("【示例广告】春天来了",0,res.edition).text)
            assertEquals("春天来了",store.load().render("【示例广告】春天来了",0,res.edition).text)
        } finally { dir.deleteRecursively() }
    }

    @Test fun searchIsBoundedAndUsesCanonicalPositions(){
        val dir=Files.createTempDirectory("yuedu-search").toFile()
        try{
            val (repo,res,_)=sampleBook(dir)
            val bf=repo.open(res.edition); assertNotNull(bf)
            assertTrue(bf.index.blocks.size>1)
            val hits=searchBook(bf,"段落",limit=5)
            assertEquals(5,hits.size)
            assertTrue(hits.zipWithNext().all{(a,b)->a.pos<b.pos})
            hits.forEach{ assertTrue(it.line.contains("段落")); assertTrue(it.pos>=it.lineStart && it.pos<it.lineStart+it.line.length) }
            val tail=searchBook(bf,"末行标记",limit=10)
            assertEquals(1,tail.size)
            assertEquals(bf.index.units-"末行标记".length-1,tail.single().pos)
            assertFailsWith<IllegalArgumentException>{ searchBook(bf,"") }
        } finally { dir.deleteRecursively() }
    }

    @Test fun windowLoadsBothDirectionsContiguously(){
        val dir=Files.createTempDirectory("yuedu-window").toFile()
        try{
            val (repo,res,src)=sampleBook(dir)
            val canonical=decode(src.readBytes())
            val bf=repo.open(res.edition); assertNotNull(bf)
            val pos=canonical.length/2
            val w=bf.window(pos,2000,2000)
            assertTrue(w.isNotEmpty())
            assertTrue(w.first().start<=pos && w.last().end>pos)
            assertTrue(w.zipWithNext().all{(a,b)->a.end==b.start})
            val joined=w.joinToString("\n"){it.text}
            assertEquals(canonical.substring(w.first().start,w.first().start+joined.length),joined)
            assertTrue(bf.linesBefore(0,1000).isEmpty())
            val back=bf.linesBefore(pos,1000)
            assertTrue(back.isNotEmpty() && back.last().end<=pos)
        } finally { dir.deleteRecursively() }
    }

    @Test fun statsPauseMidnightIdleAndIdempotentMerge(){
        val dir=Files.createTempDirectory("yuedu-stats").toFile()
        try{
            val repo=LibraryRepository(libraryDriver(File(dir,"library.db")),dir)
            val stats=StatsRepository(repo.db,"desktop")
            val day0=86_400_000L*100
            val t=day0+3_600_000
            stats.tick(t,true,true,"b1")
            stats.tick(t+1000,true,false,"b1")
            stats.tick(t+2000,true,true,"b1")
            assertEquals(2000,stats.sessions().single().activeMs)
            stats.tick(t+3000,false,false,"b1")
            assertEquals(1,stats.sessions().size)
            stats.tick(t+4000,true,false,"b1")
            stats.tick(t+5000,true,true,"b1")
            assertEquals(3000,stats.sessions().single().activeMs)
            val t2=86_400_000L*101+1000
            stats.tick(t2,true,true,"b1")
            stats.tick(t2+1000,true,false,"b1")
            assertEquals(2,stats.sessions().size)
            assertEquals(1000,stats.sessions().last().activeMs)
            stats.tick(t2+400_000,true,false,"b1")
            assertEquals(2,stats.sessions().size)
            stats.tick(t2+401_000,true,true,"b1")
            stats.tick(t2+402_000,true,false,"b1")
            assertEquals(3,stats.sessions().size)
            assertEquals(5000,stats.totalMs())
            assertEquals(2000,stats.sinceMs(t2))
            val remote=stats.sessions().map{it.copy(device="phone")}
            stats.merge(remote); stats.merge(remote)
            assertEquals(3,stats.sessions().size)
            stats.merge(listOf(SessionRow("remote-1","b1","phone",t,7000)))
            stats.merge(listOf(SessionRow("remote-1","b1","phone",t,7000)))
            assertEquals(4,stats.sessions().size)
            assertEquals(12000,stats.totalMs())
        } finally { dir.deleteRecursively() }
    }
}

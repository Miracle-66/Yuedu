package yuedu

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class Review12 {
    private fun library(test:(LibraryRepository,File,ImportResult)->Unit) {
        val dir=Files.createTempDirectory("review12").toFile()
        val driver=libraryDriver(File(dir,"test.db"))
        try {
            val r=LibraryRepository(driver,dir)
            val file=File(dir,"original.txt").apply { writeText("无标题的正文。\n".repeat(800)) }
            test(r,file,r.importTxt(file))
        } finally {driver.close();dir.deleteRecursively()}
    }
    @Test fun restoreLocalCopy()=library { r,file,a ->
        r.removeLocalCopy(a.edition)
        val b=r.importTxt(file)
        println("reused=${b.reused}, shelfPath=${r.shelf().single().path!=null}, txt=${File(b.path).exists()}, index=${File(r.booksDir,b.edition+".idx.json").exists()}, open=${r.open(b.edition)!=null}")
        assertNotNull(r.open(b.edition))
    }
    @Test fun missingIndex()=library { r,file,a ->
        File(r.booksDir,a.edition+".idx.json").delete()
        val b=r.importTxt(file)
        assertNotNull(r.open(b.edition))
    }
    @Test fun deleteThenReimport()=library {r,file,a ->
        val h=ProgressHolder(r,"desktop")
        h.open("offline",a.edition,a.units).change { it.moved(1234) }
        r.removeFromShelf(a.bookId)
        val b=r.importTxt(file)
        val hot=h.open("offline",b.edition,b.units).state.pos
        val cold=ProgressHolder(r,"desktop").open("offline",b.edition,b.units).state.pos
        println("sameEdition=${a.edition==b.edition}, hot=$hot, cold=$cold")
        assertEquals(cold,hot)
    }
    @Test fun indexedEmpty()=library {r,_,a ->
        val rules=Rules.load("""{"version":1,"rules":[]}""")
        r.rebuildChapters(a.edition,rules)
        assertTrue(r.chapterIndexed(a.edition,rules.chapterKey()))
        assertTrue(r.chapters(a.edition,rules.chapterKey()).isEmpty())
    }
    @Test fun staleReferencesCannotWriteAfterDelete()=library {r,file,a ->
        val h=ProgressHolder(r,"desktop")
        val old=listOf("offline","cloud").map {h.open(it,a.edition,a.units)}
        old.forEach {j->j.change { it.moved(300) }}
        r.removeFromShelf(a.bookId)
        r.importTxt(file)
        old.forEach { j ->
            assertFalse(h.active(j));assertFails {j.change{it.moved(450)}}
            assertEquals(0,h.open(j.state.profile,a.edition,a.units).state.pos)
        }
    }
    @Test fun corruptCopyKeepsIdentityAndMarks()=library {r,file,a ->
        val id=r.addBookmark(a.edition,8,"读到这里")
        val h=ProgressHolder(r,"desktop")
        h.open("offline",a.edition,a.units).change { it.moved(9) }
        File(a.path).writeBytes(ByteArray(a.bytes.toInt()))
        File(r.booksDir,a.edition+".idx.json").writeText("broken")
        val b=r.importTxt(file)
        assertTrue(b.repaired);assertEquals(a.bookId,b.bookId);assertEquals(file.readText(),File(b.path).readText())
        assertEquals(id,r.bookmarks(b.edition).single().id)
        assertEquals(9,ProgressHolder(r,"desktop").open("offline",a.edition,a.units).state.pos)
        assertFalse(r.importTxt(file).repaired)
    }
    @Test fun readOnlyRefresh()=library {r,_,a ->
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val get=AtomicInteger(); val post=AtomicInteger()
        server.createContext("/"){ e ->
            if(e.requestMethod=="GET") get.incrementAndGet() else post.incrementAndGet()
            val bytes="""{"edition":"${a.edition}","rev":0,"pos":0,"size":0}""".toByteArray()
            e.sendResponseHeaders(200,bytes.size.toLong());e.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val ep=Endpoint("http://127.0.0.1:${server.address.port}","test-only","personal")
            val j=ProgressHolder(r,"desktop").open(ep.profile,a.edition,a.units)
            j.change { it.moved(222) }
            val dirty=Sync(j,ep,"desktop").pull()
            println("dirty pull: GET=$get POST=$post pos=${dirty.pos} dirty=${dirty.dirty}")
            assertEquals(1,get.get()); assertEquals(0,post.get()); assertTrue(dirty.dirty)
            j.change { it.begin("desktop","op-1") }; get.set(0)
            val pending=Sync(j,ep,"desktop").pull()
            println("pending pull: GET=$get POST=$post pending=${pending.pending!=null}")
            assertEquals(0,get.get());assertEquals(0,post.get());assertNotNull(pending.pending)
        } finally { server.stop(0) }
    }
}

package yuedu

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFails

class MigrationTest {
    private data class Bm(val time:Long,val bookName:String,val chapterName:String,val bookText:String,val content:String)
    private data class Rec(val deviceId:String,val bookName:String,val readTime:Long,val lastRead:Long)

    private fun rules()=Rules.load("""{"version":1,"rules":[{"id":"cn","kind":"chapter","order":10,"enabled":true,"pattern":"^第[0-9]+章.*$"}]}""")

    private fun writeLegacy(f:File, books:List<Triple<String,String,String>>, bms:List<Bm>, recs:List<Rec>){
        DriverManager.getConnection("jdbc:sqlite:${f.absolutePath}").use{ conn ->
            conn.createStatement().use{ st ->
                st.executeUpdate("CREATE TABLE books(bookUrl TEXT PRIMARY KEY, name TEXT, author TEXT, durChapterIndex INTEGER, durChapterPos INTEGER)")
                st.executeUpdate("CREATE TABLE bookmarks(time INTEGER PRIMARY KEY, bookName TEXT, bookAuthor TEXT, chapterIndex INTEGER, chapterPos INTEGER, chapterName TEXT, bookText TEXT, content TEXT)")
                st.executeUpdate("CREATE TABLE readRecord(deviceId TEXT, bookName TEXT, readTime INTEGER, lastRead INTEGER, PRIMARY KEY(deviceId,bookName))")
            }
            conn.prepareStatement("INSERT INTO books(bookUrl,name,author) VALUES(?,?,?)").use{ ps ->
                for((u,n,a) in books){ ps.setString(1,u); ps.setString(2,n); ps.setString(3,a); ps.executeUpdate() }
            }
            conn.prepareStatement("INSERT INTO bookmarks(time,bookName,chapterName,bookText,content) VALUES(?,?,?,?,?)").use{ ps ->
                for(b in bms){ ps.setLong(1,b.time); ps.setString(2,b.bookName); ps.setString(3,b.chapterName); ps.setString(4,b.bookText); ps.setString(5,b.content); ps.executeUpdate() }
            }
            conn.prepareStatement("INSERT INTO readRecord(deviceId,bookName,readTime,lastRead) VALUES(?,?,?,?)").use{ ps ->
                for(r in recs){ ps.setString(1,r.deviceId); ps.setString(2,r.bookName); ps.setLong(3,r.readTime); ps.setLong(4,r.lastRead); ps.executeUpdate() }
            }
        }
    }

    private fun sha(f:File)=MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString(""){"%02x".format(it)}
    private fun fresh(dir:File)=LibraryRepository(libraryDriver(File(dir,"library.db")),dir)

    @Test fun importsBooksBookmarksStatsAndDedupes(){
        val dir=Files.createTempDirectory("yuedu-mig").toFile()
        try{
            val repo=fresh(dir)
            val b1=File(dir,"book1.txt"); b1.writeText("第1章 起\n春天来了，万物复苏。\n第2章 承\n正文继续。\n")
            val b2=File(dir,"book2.txt"); b2.writeText("第1章 乙\n独特句子乙。\n",Charsets.UTF_8)
            val legacy=File(dir,"legado.db")
            writeLegacy(legacy,
                listOf(Triple(b1.absolutePath,"书一","作者A"),Triple(b2.absolutePath,"书二","作者B")),
                listOf(Bm(1,"书一","第1章","万物复苏","我的书签")),
                listOf(Rec("dev1","书一",60000,1_700_000_060_000),Rec("dev1","书二",30000,1_700_000_030_000)))
            val mig=LegacyMigration(repo,rules())
            val pv=mig.previewLegado(legacy)
            assertEquals("ready",pv.books.first{it.title=="书一"}.status)
            assertEquals("ready",pv.books.first{it.title=="书二"}.status)
            val rep=mig.executeLegado(pv,confirmEncoding={_,_->true})
            assertEquals(2,rep.booksImported); assertEquals(1,rep.bookmarksImported); assertEquals(2,rep.sessionsMerged)
            val row1=repo.shelf().first{it.title=="书一"}
            assertEquals(edition(decode(b1.readBytes())),row1.editionId)
            assertEquals(row1.bookId,repo.db.libraryQueries.importedTarget("legado-book",b1.absolutePath).executeAsOne())
            val bf=repo.open(row1.editionId)!!
            val bm=repo.bookmarks(row1.editionId).single()
            assertEquals(searchBook(bf,"万物复苏").single().pos,bm.pos.toInt())
            assertEquals("我的书签",bm.label)
            val sess=repo.db.libraryQueries.sessionById("mig-legado-dev1-书一").executeAsOne()
            assertEquals(60000L,sess.active_ms)

            // P2 gate: re-running must not duplicate counts.
            val books=repo.shelf().size; val bmTotal=repo.shelf().sumOf{repo.bookmarks(it.editionId).size}
            val total=repo.db.libraryQueries.totalActive().executeAsOne()
            val impCount=repo.db.libraryQueries.importedCount("legado-book").executeAsOne()
            repeat(2){
                val again=mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
                assertEquals(0,again.bookmarksImported); assertEquals(0,again.sessionsMerged)
            }
            assertEquals(books,repo.shelf().size)
            assertEquals(bmTotal,repo.shelf().sumOf{repo.bookmarks(it.editionId).size})
            assertEquals(total,repo.db.libraryQueries.totalActive().executeAsOne())
            assertEquals(impCount,repo.db.libraryQueries.importedCount("legado-book").executeAsOne())
        } finally { dir.deleteRecursively() }
    }

    @Test fun statsMaxMergeIsIdempotent(){
        val dir=Files.createTempDirectory("yuedu-mig-stats").toFile()
        try{
            val repo=fresh(dir)
            val b1=File(dir,"b.txt"); b1.writeText("第1章 起\n正文。\n")
            val legacy=File(dir,"legado.db")
            fun build(ms:Long){ writeLegacy(legacy,listOf(Triple(b1.absolutePath,"书","作")),emptyList(),listOf(Rec("d","书",ms,1_700_000_000_000+ms))) }
            build(60000)
            val mig=LegacyMigration(repo,rules())
            mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
            assertEquals(60000L,repo.db.libraryQueries.sessionById("mig-legado-d-书").executeAsOne().active_ms)
            legacy.delete(); build(90000)
            val up=mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
            assertEquals(1,up.sessionsMerged)
            assertEquals(90000L,repo.db.libraryQueries.sessionById("mig-legado-d-书").executeAsOne().active_ms)
            legacy.delete(); build(50000)
            val down=mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
            assertEquals(0,down.sessionsMerged)
            assertEquals(90000L,repo.db.libraryQueries.sessionById("mig-legado-d-书").executeAsOne().active_ms)
            assertEquals(90000L,repo.db.libraryQueries.totalActive().executeAsOne())
        } finally { dir.deleteRecursively() }
    }

    @Test fun nonTxtSkippedAndAmbiguousPending(){
        val dir=Files.createTempDirectory("yuedu-mig-skip").toFile()
        try{
            val repo=fresh(dir)
            val b1=File(dir,"b.txt"); b1.writeText("第1章 起\n重复句。\n重复句。\n")
            val legacy=File(dir,"legado.db")
            writeLegacy(legacy,
                listOf(Triple(b1.absolutePath,"书","作"),Triple("http://x/y.epub","远程书","作"),Triple("/x/z.epub","本地epub","作")),
                listOf(Bm(1,"书","章","重复句","歧义书签")),
                listOf(Rec("d","书",1000,1_700_000_001_000),Rec("d","不存在书",500,1_700_000_000_500)))
            val mig=LegacyMigration(repo,rules())
            val pv=mig.previewLegado(legacy)
            assertEquals("skip",pv.books.first{it.title=="远程书"}.status)
            assertEquals("skip",pv.books.first{it.title=="本地epub"}.status)
            assertEquals("ambiguous",pv.stats.first{it.bookName=="不存在书"}.status)
            val rep=mig.executeLegado(pv,confirmEncoding={_,_->true})
            assertEquals(1,rep.booksImported)
            assertEquals(0,rep.bookmarksImported)
            assertTrue(rep.pending.any{it.contains("多处匹配")})
            assertTrue(rep.pending.any{it.contains("同名不确定")})
            assertTrue(rep.skipped.size>=2)
            assertEquals(0,repo.bookmarks(repo.shelf().first{it.title=="书"}.editionId).size)
            assertEquals(1,repo.shelf().size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun legacyFileIsReadOnlyAndUnchanged(){
        val dir=Files.createTempDirectory("yuedu-mig-ro").toFile()
        try{
            val repo=fresh(dir)
            val b1=File(dir,"b.txt"); b1.writeText("第1章 起\n正文。\n")
            val legacy=File(dir,"legado.db")
            writeLegacy(legacy,listOf(Triple(b1.absolutePath,"书","作")),emptyList(),emptyList())
            val before=sha(legacy)
            val mig=LegacyMigration(repo,rules())
            mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
            assertEquals(before,sha(legacy))
            assertFails{ openLegacyDb(legacy).use{ it.rows("UPDATE books SET name='x'") } }
            assertEquals(before,sha(legacy))
        } finally { dir.deleteRecursively() }
    }

    @Test fun reusedExistingEditionNoDuplicate(){
        val dir=Files.createTempDirectory("yuedu-mig-reuse").toFile()
        try{
            val repo=fresh(dir)
            val b1=File(dir,"b.txt"); b1.writeText("第1章 起\n万物复苏。\n")
            val pre=repo.importTxt(b1,rules=rules())
            val legacy=File(dir,"legado.db")
            writeLegacy(legacy,listOf(Triple(b1.absolutePath,"书","作")),
                listOf(Bm(1,"书","章","万物复苏","书签")),listOf(Rec("d","书",1000,1_700_000_001_000)))
            val mig=LegacyMigration(repo,rules())
            val rep=mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
            assertEquals(0,rep.booksImported); assertEquals(1,rep.booksReused)
            assertEquals(1,repo.shelf().size)
            assertEquals(pre.bookId,repo.db.libraryQueries.importedTarget("legado-book",b1.absolutePath).executeAsOne())
            assertEquals(1,repo.bookmarks(pre.edition).size)
            assertEquals(1000L,repo.db.libraryQueries.sessionById("mig-legado-d-书").executeAsOne().active_ms)
        } finally { dir.deleteRecursively() }
    }
}
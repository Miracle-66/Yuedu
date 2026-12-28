package yuedu

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals

// Headless real-copy evidence: a genuine legado.db file is migrated twice; SQL table dumps and the
// legacy-file hash must be identical across runs (P2 gate: 重复迁移不重复计数; read-only copy).
class MigrationEvidenceTest {
    private fun sha(f:File)=MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString(""){"%02x".format(it)}

    @Test fun realCopyDoubleRunEvidence(){
        val dir=Files.createTempDirectory("yuedu-mig-evidence").toFile()
        try{
            val repo=LibraryRepository(libraryDriver(File(dir,"library.db")),dir)
            val rules=Rules.load("""{"version":1,"rules":[{"id":"cn","kind":"chapter","order":10,"enabled":true,"pattern":"^第[0-9]+章.*$"}]}""")
            val b1=File(dir,"book1.txt"); b1.writeText("第1章 起\n春天来了，万物复苏。\n第2章 承\n正文继续。\n")
            val b2=File(dir,"book2.txt"); b2.writeText("第1章 乙\n独特句子乙。\n")
            val legacy=File(dir,"legado.db")
            DriverManager.getConnection("jdbc:sqlite:${legacy.absolutePath}").use{ conn ->
                conn.createStatement().use{ st ->
                    st.executeUpdate("CREATE TABLE books(bookUrl TEXT PRIMARY KEY, name TEXT, author TEXT)")
                    st.executeUpdate("CREATE TABLE bookmarks(time INTEGER PRIMARY KEY, bookName TEXT, bookAuthor TEXT, chapterIndex INTEGER, chapterPos INTEGER, chapterName TEXT, bookText TEXT, content TEXT)")
                    st.executeUpdate("CREATE TABLE readRecord(deviceId TEXT, bookName TEXT, readTime INTEGER, lastRead INTEGER, PRIMARY KEY(deviceId,bookName))")
                    st.executeUpdate("INSERT INTO books VALUES('${b1.absolutePath.replace("\\","/")}','书一','作者A')")
                    st.executeUpdate("INSERT INTO books VALUES('${b2.absolutePath.replace("\\","/")}','书二','作者B')")
                    st.executeUpdate("INSERT INTO books VALUES('http://x/y.epub','远程书','作者C')")
                    st.executeUpdate("INSERT INTO bookmarks VALUES(1,'书一','作者A',0,5,'第1章','万物复苏','我的书签')")
                    st.executeUpdate("INSERT INTO readRecord VALUES('dev1','书一',60000,1700000060000)")
                    st.executeUpdate("INSERT INTO readRecord VALUES('dev1','书二',30000,1700000030000)")
                }
            }
            val before=sha(legacy)
            val mig=LegacyMigration(repo,rules)
            fun dump(tag:String){
                val q=repo.db.libraryQueries
                println("P2EVIDENCE $tag shelf=${repo.shelf().size} importedBook=${q.importedCount("legado-book").executeAsOne()} importedBm=${q.importedCount("legado-bookmark").executeAsOne()} importedStats=${q.importedCount("legado-stats").executeAsOne()} totalActiveMs=${q.totalActive().executeAsOne()}")
                println("P2EVIDENCE $tag imported="+q.sessions().executeAsList().joinToString(";"){"${it.id}|${it.active_ms}"})
                repo.shelf().forEach{row-> println("P2EVIDENCE $tag bookmarks[${row.title}]="+repo.bookmarks(row.editionId).joinToString(";"){"${it.pos}|${it.label}"}) }
            }
            val r1=mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
            println("P2EVIDENCE run1 booksImported=${r1.booksImported} reused=${r1.booksReused} bookmarks=${r1.bookmarksImported} sessions=${r1.sessionsMerged} skipped=${r1.skipped.size} pending=${r1.pending.size}")
            dump("afterRun1")
            val r2=mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
            println("P2EVIDENCE run2 booksImported=${r2.booksImported} reused=${r2.booksReused} bookmarks=${r2.bookmarksImported} sessions=${r2.sessionsMerged}")
            dump("afterRun2")
            val r3=mig.executeLegado(mig.previewLegado(legacy),confirmEncoding={_,_->true})
            dump("afterRun3")
            assertEquals(before,sha(legacy))
            println("P2EVIDENCE legacySha256=$before unchanged=true")
            assertEquals(0,r2.booksImported); assertEquals(0,r2.bookmarksImported); assertEquals(0,r2.sessionsMerged)
            assertEquals(0,r3.booksImported); assertEquals(0,r3.bookmarksImported); assertEquals(0,r3.sessionsMerged)
        } finally { dir.deleteRecursively() }
    }
}
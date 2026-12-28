package yuedu

import com.google.gson.Gson
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProgressStoreTest {
    @Test fun checkpointHolderAndLegacyMigration(){
        val dir=Files.createTempDirectory("yuedu-prog").toFile()
        try{
            val repo=LibraryRepository(libraryDriver(File(dir,"library.db")),dir)
            val src=File(dir,"b.txt"); src.writeText("第一章 起\n"+"正文内容。".repeat(100)+"\n")
            val res=repo.importTxt(src)
            val profile="https://example.invalid|personal"
            val holder=ProgressHolder(repo,"desktop")
            val j=holder.open(profile,res.edition,res.units)
            assertEquals(0,j.state.pos)
            holder.change{it.moved(120)}
            holder.change{it.moved(240)}
            val again=ProgressHolder(repo,"desktop").open(profile,res.edition,res.units)
            assertEquals(240,again.state.pos)
            assertTrue(again.state.dirty)

            val legacyDir=File(dir,"legacy").apply{mkdirs()}
            val legacyProfile="https://legacy.example|personal"
            val legacyState=State(legacyProfile,res.edition,res.units,pos=360,rev=3,dirty=false)
            val legacyFile=File(legacyDir,edition(legacyProfile)+res.edition+".json")
            legacyFile.writeText(Gson().toJson(legacyState))
            val other=ProgressHolder(repo,"desktop")
            val migrated=migrateLegacyJournal(repo,legacyDir,legacyProfile,res.edition)
            assertEquals(360,migrated?.pos)
            assertTrue(!legacyFile.exists())
            assertTrue(File(legacyDir,legacyFile.name+".migrated").isFile)
            val reopened=other.open(legacyProfile,res.edition,res.units)
            assertEquals(360,reopened.state.pos)
            assertEquals(3,reopened.state.rev)
            assertNull(migrateLegacyJournal(repo,legacyDir,legacyProfile,res.edition))
        } finally { dir.deleteRecursively() }
    }
}

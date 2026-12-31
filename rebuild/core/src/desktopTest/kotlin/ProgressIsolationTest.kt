package yuedu

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

// Replays the real holder call order behind the "read A while shelf refresh opens B" bug:
// the write must land on the session it was bound to (A), never on the last-opened session (B).
class ProgressIsolationTest {
    @Test fun boundChangeTargetsItsOwnBook(){
        val dir=Files.createTempDirectory("yuedu-iso").toFile()
        val db=libraryDriver(File(dir,"library.db"))
        try {
            val repo=LibraryRepository(db,dir)
            fun book(n:String)=repo.importTxt(File(dir,"$n.txt").apply{ writeText(n.repeat(2500)) })
            val a=book("A"); val b=book("B")
            val h=ProgressHolder(repo,"desktop")
            val ja=h.open("offline",a.edition,a.units)
            val jb=h.open("offline",b.edition,b.units)   // refresh opens B after A
            ja.change{ it.moved(123) }                    // reading A's turn goes to A's session
            jb.change{ it.moved(0) }                       // no-op touch on B's session
            val read=ProgressHolder(repo,"desktop")
            val pa=read.open("offline",a.edition,a.units).state.pos
            val pb=read.open("offline",b.edition,b.units).state.pos
            assertEquals(123,pa)
            assertEquals(0,pb)
        } finally { db.close(); dir.deleteRecursively() }
    }

    @Test fun openReturnsSameSessionPerKey(){
        val dir=Files.createTempDirectory("yuedu-iso2").toFile()
        val db=libraryDriver(File(dir,"library.db"))
        try {
            val repo=LibraryRepository(db,dir)
            val res=repo.importTxt(File(dir,"x.txt").apply{ writeText("x".repeat(500)) })
            val h=ProgressHolder(repo,"desktop")
            val first=h.open("offline",res.edition,res.units)
            val other=repo.importTxt(File(dir,"y.txt").apply{ writeText("y".repeat(500)) })
            h.open("offline",other.edition,other.units)     // switches internal pointer elsewhere
            val again=h.open("offline",res.edition,res.units)
            assertEquals(first,again)                        // same edition -> same Journal instance
        } finally { db.close(); dir.deleteRecursively() }
    }
}

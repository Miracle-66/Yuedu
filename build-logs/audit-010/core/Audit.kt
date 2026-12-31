package yuedu
import java.io.File
import java.nio.file.Files
import kotlin.test.*
class Audit {
 @Test fun interleaving(){
  val dir=Files.createTempDirectory("yu30audit").toFile()
  val db=libraryDriver(File(dir,"db"))
  try {
   val repo=LibraryRepository(db,dir)
   fun book(n:String)=repo.importTxt(File(dir,"$n.txt").apply{writeText(n.repeat(2500))})
   val a=book("A");val b=book("B");val h=ProgressHolder(repo,"desktop")
   val ja=h.open("offline",a.edition,a.units)
   h.open("offline",b.edition,b.units)
   ja.change{it.moved(123)}
   val read=ProgressHolder(repo,"desktop")
   val pa=read.open("offline",a.edition,a.units).state.pos
   val pb=read.open("offline",b.edition,b.units).state.pos
   println("reading A -> refresh B -> turn A to 123: persisted A=$pa B=$pb")
   assertEquals(123,pa);assertEquals(0,pb)
  } finally {db.close();dir.deleteRecursively()}
 }
}

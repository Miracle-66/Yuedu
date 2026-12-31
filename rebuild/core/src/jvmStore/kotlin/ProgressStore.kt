package yuedu

import com.google.gson.Gson
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import yuedu.db.LibraryDatabase

class CheckpointStore(val db:LibraryDatabase,val profile:String,val edition:String):JournalStore {
    override fun read():String?=db.libraryQueries.checkpoint(profile,edition).executeAsOneOrNull()
    override fun write(text:String){ db.libraryQueries.putCheckpoint(profile,edition,text) }
}

// Single owner per profile + edition; UI only reads state or dispatches commands.
class ProgressHolder(val repo:LibraryRepository,val device:String) {
    private val journals=HashMap<Pair<String,String>,Pair<Long?,Journal>>()

    fun open(profile:String,edition:String,units:Int):Journal = synchronized(repo.lifecycle) {
        val k=profile to edition
        val version=repo.generations[edition]
        journals[k]?.let { if(it.first==version) return it.second }
        check(repo.db.libraryQueries.editionById(edition).executeAsOneOrNull()?.units==units.toLong()) { "书籍已移除或版本不匹配" }
        val delegate=CheckpointStore(repo.db,profile,edition)
        val store=object:JournalStore {
            override fun read()=delegate.read()
            override fun write(text:String)=synchronized(repo.lifecycle) {
                check(version==repo.generations[edition]) { "书籍已移除" }
                delegate.write(text)
            }
        }
        val j=Journal.open(store,State(profile,edition,units))
        journals[k]=version to j
        j
    }
    fun active(j:Journal):Boolean=synchronized(repo.lifecycle) {
        val s=j.state
        val entry=journals[s.profile to s.edition]
        entry?.second===j && entry.first==repo.generations[s.edition]
    }
    fun sync(j:Journal,endpoint:Endpoint,readOnly:Boolean=false):State = synchronized(j.networkLock) {
        check(active(j)) { "书籍已移除" }
        val sync=Sync(j,endpoint,device)
        if(readOnly) sync.pull() else sync.run()
    }
}

// One-time import of the Lab JSON journal into the checkpoint table, read-back verified before marking.
fun migrateLegacyJournal(repo:LibraryRepository,legacyDir:File,profile:String,edition:String):State? {
    val file=File(legacyDir,edition(profile)+edition+".json")
    if(!file.isFile) return null
    val text=file.readText()
    val st=runCatching{Gson().fromJson(text,State::class.java)}.getOrNull() ?: return null
    if(st.profile!=profile||st.edition!=edition) return null
    val existing=repo.db.libraryQueries.checkpoint(profile,edition).executeAsOneOrNull()
    if(existing!=null) return null
    repo.db.transaction{ repo.db.libraryQueries.putCheckpoint(profile,edition,text) }
    val back=repo.db.libraryQueries.checkpoint(profile,edition).executeAsOneOrNull()
    if(back!=text) return null
    Files.move(file.toPath(),File(file.absolutePath+".migrated").toPath(),REPLACE_EXISTING)
    return st
}

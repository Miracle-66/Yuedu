package yuedu

import com.google.gson.Gson
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.atomic.AtomicBoolean
import yuedu.db.LibraryDatabase

class CheckpointStore(val db:LibraryDatabase,val profile:String,val edition:String):JournalStore {
    override fun read():String?=db.libraryQueries.checkpoint(profile,edition).executeAsOneOrNull()
    override fun write(text:String){ db.libraryQueries.putCheckpoint(profile,edition,text) }
}

// Single owner per profile + edition; UI only reads state or dispatches commands.
class ProgressHolder(val repo:LibraryRepository,val device:String) {
    private var key:String?=null
    private var journal:Journal?=null
    private val busy=AtomicBoolean(false)

    @Synchronized fun open(profile:String,edition:String,units:Int):Journal {
        val k="$profile|$edition"
        if(k!=key||journal==null){
            val store=CheckpointStore(repo.db,profile,edition)
            journal=Journal.open(store,State(profile,edition,units))
            key=k
        }
        return journal!!
    }
    @Synchronized fun change(f:(State)->State):State {
        val j=journal?:error("未打开书籍")
        return j.change(f)
    }
    fun sync(j:Journal,endpoint:Endpoint):State {
        check(busy.compareAndSet(false,true)){"同步进行中"}
        try{ return Sync(j,endpoint,device).run() } finally { busy.set(false) }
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

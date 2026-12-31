package yuedu

import com.google.gson.Gson
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private val json=Gson()
interface JournalStore { fun read():String?; fun write(text:String) }
class FileJournalStore(private val file:File):JournalStore {
    override fun read():String?=if(file.exists()) file.readText() else null
    override fun write(text:String){
        val tmp=File(file.absolutePath+".tmp")
        tmp.outputStream().use { it.write(text.toByteArray()); it.fd.sync() }
        Files.move(tmp.toPath(),file.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
    }
}
class Journal private constructor(private val store:JournalStore, initial:State) {
    internal val networkLock=Any()
    constructor(file:File, initial:State):this(FileJournalStore(file),initial)
    @Volatile var state:State = store.read()?.let{json.fromJson(it,State::class.java)} ?: initial
        private set
    init {
        require(state.profile==initial.profile && state.edition==initial.edition && state.size==initial.size)
        require(state.size>0 && state.pos in 0..state.size && state.rev>=0)
    }
    @Synchronized fun change(f:(State)->State):State {
        val next=f(state)
        require(next.profile==state.profile && next.edition==state.edition && next.size==state.size)
        if(next!=state){
            store.write(json.toJson(next))
            state=next
        }
        return state
    }
    companion object { fun open(store:JournalStore, initial:State):Journal = Journal(store, initial) }
}

class Endpoint(val url:String,private val token:String,val account:String) {
    init {
        val u=URI(url)
        require(u.host!=null && u.rawAuthority==u.host+(if(u.port<0) "" else ":${u.port}") && u.rawPath.isEmpty() && u.query==null && u.fragment==null)
        require(u.scheme=="https" || (u.scheme=="http" && u.host=="127.0.0.1"))
        require(token.isNotBlank() && account.isNotBlank())
    }
    val profile="$url|$account"
    fun call(edition:String,w:Write?=null):Pair<Int,Head> {
        require(edition.matches(Regex("v1-[a-f0-9]{64}")))
        val c=URI("$url/v1/progress/$edition").toURL().openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false; c.connectTimeout=4000; c.readTimeout=5000
            c.setRequestProperty("Authorization","Bearer $token")
            if(w!=null){
                c.requestMethod="POST"; c.doOutput=true
                c.setRequestProperty("Content-Type","application/json")
                c.outputStream.use { it.write(json.toJson(w).toByteArray()) }
            }
            val code=c.responseCode
            check(code==200 || (w!=null && code==409)){"HTTP $code"}
            val stream=if(code==200) c.inputStream else c.errorStream
            val obj=stream.bufferedReader().use { json.fromJson(it,com.google.gson.JsonObject::class.java) }
            require(listOf("edition","rev","pos","size").all { obj.has(it) && !obj[it].isJsonNull })
            return code to json.fromJson(obj,Head::class.java)
        } finally {c.disconnect()}
    }
}

// Single owner per profile + edition. Run on IO, never hold the journal lock over HTTP.
class Sync(val journal:Journal,val endpoint:Endpoint,val device:String) {
    private val busy=AtomicBoolean()
    // Read-only refresh: pull the remote head and observe it locally, never upload local dirty state.
    fun pull():State {
        check(busy.compareAndSet(false,true))
        try {
            val s=journal.state
            require(s.profile==endpoint.profile)
            if(s.pending!=null) return s
            val h=endpoint.call(s.edition).second
            return journal.change { it.observe(h) }
        } finally {busy.set(false)}
    }
    fun run():State {
        check(busy.compareAndSet(false,true))
        try {
            val s=journal.state
            require(s.profile==endpoint.profile)
            if(s.pending==null){
                val h=endpoint.call(s.edition).second
                val seen=journal.change { it.observe(h) }
                if(seen.conflict!=null || !seen.dirty) return seen
                journal.change { it.begin(device,UUID.randomUUID().toString()) }
            }
            val (code,h)=endpoint.call(s.edition,requireNotNull(journal.state.pending))
            val after=journal.change {
                if(code==200) it.ack(h) else {
                    require(h.rev>it.rev)
                    it.copy(pending=null).observe(h)
                }
            }
            if(code!=200) return after
            // A replayed acknowledgement may already be behind another device.
            val latest=endpoint.call(s.edition).second
            return journal.change { it.observe(latest) }
        } finally {busy.set(false)}
    }
}

package yuedu

import java.util.UUID
import yuedu.db.LibraryDatabase

data class SessionRow(val id:String,val book:String?,val device:String,val startedMs:Long,val activeMs:Long)

// Foreground active reading only: pauses on blur/lock, splits at midnight, truncates long idle gaps.
class StatsRepository(val db:LibraryDatabase,val device:String,val idleLimitMs:Long=300_000) {
    private var id:String?=null
    private var book:String?=null
    private var started:Long=0
    private var active:Long=0
    private var lastTick:Long=0
    private var lastInteraction:Long=0
    private var day:Long=-1
    private var paused=false

    private fun dayOf(ms:Long)=java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()

    fun tick(now:Long,foreground:Boolean,interacted:Boolean,bookId:String){
        if(id!=null){
            if(book!=bookId){ flush(); close(); return }
            if(!foreground){ flush(); paused=true; return }
            if(dayOf(now)!=day){
                val resume=interacted || (!paused && now-lastInteraction<=idleLimitMs)
                flush(); close(); if(resume) begin(now,bookId)
            }
            else if(paused){ paused=false; lastTick=now; if(interacted) lastInteraction=now; flush(); return }
            else if(now-lastInteraction>idleLimitMs){ flush(); close(); return }
            else { active+=(now-lastTick).coerceAtLeast(0); lastTick=now }
        } else {
            if(!foreground||!interacted) return
            begin(now,bookId)
        }
        if(interacted) lastInteraction=now
        flush()
    }
    private fun begin(now:Long,bookId:String){
        id=UUID.randomUUID().toString(); book=bookId; started=now; active=0
        lastTick=now; lastInteraction=now; day=dayOf(now); paused=false
    }
    private fun close(){ id=null; book=null; active=0; paused=false }
    fun finishBook(bookId:String){ if(book==bookId){ flush(); close() } }
    fun flush(){
        val s=id?:return
        if(active>0) db.libraryQueries.upsertSession(s,book!!,device,started,active)
    }
    fun sessions():List<SessionRow> = db.libraryQueries.sessions().executeAsList().map{SessionRow(it.id,it.book,it.device,it.started_ms,it.active_ms)}
    fun totalMs():Long=db.libraryQueries.totalActive().executeAsOne()
    fun sinceMs(fromMs:Long):Long=db.libraryQueries.activeSince(fromMs).executeAsOne()
    fun merge(remote:List<SessionRow>){
        db.transaction{ remote.forEach{ r->
            val cur=db.libraryQueries.sessionById(r.id).executeAsOneOrNull()
            if(cur==null) db.libraryQueries.upsertSession(r.id,r.book,r.device,r.startedMs,r.activeMs)
            else if(r.activeMs>cur.active_ms) db.libraryQueries.upsertSession(r.id,r.book,r.device,cur.started_ms,r.activeMs)
        } }
    }
}

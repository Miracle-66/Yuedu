package yuedu

data class Head(val edition:String,val rev:Int,val pos:Int,val size:Int,val device:String?,val op:String?)
data class Write(val base:Int,val pos:Int,val size:Int,val device:String,val op:String)
data class State(val profile:String,val edition:String,val size:Int,val pos:Int=0,
    val rev:Int=0,val dirty:Boolean=false,val pending:Write?=null,val conflict:Head?=null) {
    fun moved(to:Int):State {
        require(to in 0..size)
        return if(to==pos) this else copy(pos=to,dirty=true)
    }
    fun observe(h:Head):State {
        require(pending==null && h.edition==edition && h.rev>=rev)
        require(if(h.rev==0) h.pos==0 && h.size==0 else h.size==size && h.pos in 0..size)
        if(h.rev==rev) return this
        if(dirty && h.pos!=pos) return copy(conflict=h)
        return copy(pos=h.pos,rev=h.rev,dirty=false,conflict=null)
    }
    fun choose(expected:Head,keepLocal:Boolean):State {
        require(expected==conflict)
        return copy(rev=expected.rev,pos=if(keepLocal) pos else expected.pos,
            dirty=keepLocal && pos!=expected.pos,conflict=null)
    }
    fun begin(device:String,op:String):State {
        require(dirty && pending==null && conflict==null)
        return copy(pending=Write(rev,pos,size,device,op))
    }
    fun ack(h:Head):State {
        val w=requireNotNull(pending)
        require(h==Head(edition,w.base+1,w.pos,size,w.device,w.op))
        return copy(rev=h.rev,pending=null,dirty=pos!=w.pos)
    }
}

data class Bookmark(val id:String,val edition:String,val pos:Int,val label:String)
data class ReadingSession(val id:String,val book:String,val device:String,val activeMs:Long)
fun activeMillis(events:List<ReadingSession>):Long = events.distinctBy { it.id }.sumOf { it.activeMs }
interface SpeechPort { fun speak(text:String); fun stop() }
interface SourcePort { suspend fun search(query:String):List<String>; suspend fun chapter(ref:String):String }

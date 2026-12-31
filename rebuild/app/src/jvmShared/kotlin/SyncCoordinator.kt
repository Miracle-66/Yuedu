package yuedu.app

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import yuedu.Endpoint
import yuedu.Journal
import yuedu.ProgressHolder

// Called on the UI dispatcher. Only HTTP/database work leaves that dispatcher.
internal class SyncCoordinator(
    private val scope:CoroutineScope, private val holder:ProgressHolder, private val endpoint:Endpoint,
    private val idleMs:Long=2000, private val maxWaitMs:Long=30000,
    private val result:(Journal,String?)->Unit
) {
    private class Slot {
        val start=System.nanoTime()
        var timer:Job?=null
        var running=false
        var again=false
        var retries=0
    }
    private val slots=mutableMapOf<Journal,Slot>()
    private val permits=Semaphore(2)
    private var closed=false
    private var denied=false

    fun close() {
        closed=true
        slots.values.forEach { it.timer?.cancel() }
        slots.clear()
    }

    fun request(j:Journal,now:Boolean=false,manual:Boolean=false) {
        if(closed || j.state.profile!=endpoint.profile || !holder.active(j) || j.state.conflict!=null) return
        if(manual) denied=false
        if(denied) { result(j,"认证失败，请检查令牌"); return }
        val slot=slots.getOrPut(j){Slot()}
        if(slot.running){ slot.again=true; return }
        val elapsed=(System.nanoTime()-slot.start)/1_000_000
        schedule(j,slot,if(now) 0 else minOf(idleMs,(maxWaitMs-elapsed).coerceAtLeast(0)))
    }

    private fun schedule(j:Journal,slot:Slot,wait:Long) {
        slot.timer?.cancel()
        slot.timer=scope.launch {
            delay(wait)
            slot.running=true
            val error=try {
                permits.withPermit {
                    if(closed || denied || !holder.active(j) || j.state.conflict!=null) {
                        slots.remove(j); return@launch
                    }
                    withContext(Dispatchers.IO){holder.sync(j,endpoint)}
                }
                null
            } catch(e:CancellationException){throw e}
              catch(e:Exception){ e }
            if(closed || !holder.active(j)){slots.remove(j);return@launch}
            slot.running=false
            slot.timer=null
            val reason=error?.message ?: if(error==null) null else "同步失败"
            if(reason=="HTTP 401" || reason=="HTTP 403") denied=true
            val retry=error is java.io.IOException || reason?.startsWith("HTTP 5")==true || reason=="HTTP 429"
            when {
                retry && slot.retries<3 && !denied -> schedule(j,slot,2000L shl slot.retries++)
                else -> {
                    slots.remove(j)
                    if(error==null && j.state.conflict==null && (slot.again || j.state.dirty)) request(j,now=true)
                }
            }
            result(j,reason)
        }
    }
}

package yuedu

import com.google.gson.Gson
import java.io.File

private val g=Gson()
private fun show(s:State){ println(g.toJson(s)) }

fun main(args:Array<String>){
    val dir=File(args[0]); val url=args[1]; val token=args[2]; val device=args[3]
    val txt=File(args[4]); val action=args[5]
    val data=decode(txt.readBytes())
    val key=edition(data)
    val profile=if(url.isBlank()) "offline" else "$url|personal"
    val j=Journal(File(dir,edition(profile)+key+".json"),State(profile,key,data.length))
    when(action){
        "read" -> show(j.state)
        "down" -> show(j.change{it.moved((it.pos+120).coerceAtMost(it.size))})
        "up" -> show(j.change{it.moved((it.pos-120).coerceAtLeast(0))})
        "move" -> show(j.change{it.moved(args[6].toInt())})
        "sync" -> show(Sync(j,Endpoint(url,token,"personal"),device).run())
        "keep-local" -> show(j.change{it.choose(requireNotNull(it.conflict),true)})
        "adopt-remote" -> show(j.change{it.choose(requireNotNull(it.conflict),false)})
        else -> error("unknown action $action")
    }
}

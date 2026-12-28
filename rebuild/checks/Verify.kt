package yuedu

import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.system.measureTimeMillis

fun main(args:Array<String>){
    val url=args.first()
    val api=Endpoint(url,"test","personal")
    val text="第一章 天光\n【示例广告】读到这里😀\n"+UUID.randomUUID()+"文".repeat(300)
    val key=edition(text)
    val anchor=Anchor.capture(text,30)
    check(anchor.candidate("序言\n"+text)==33 && anchor.candidate(text+text)==null)
    for(enc in listOf("UTF-8","UTF-16","GB18030")) check(edition(decode(text.replace("\n","\r\n").toByteArray(charset(enc))))==key)
    check(decode("中文".toByteArray(charset("GBK")))=="中文")
    val pack=File("rules/default.json").readText()
    val off=Rules.load(pack); val on=Rules.load(pack.replace("false","true"))
    val raw=text.lines()[1]; val start=text.indexOf(raw)
    val clean=on.render(raw,start,"demo")
    check(clean.text=="读到这里😀" && clean.source[0]==text.indexOf("读"))
    check(off.render(raw,start,"demo").displayIndex(clean.source[0])==raw.indexOf("读"))
    check(on.render("  第一章 天光",0,"demo").let {it.chapter=="cn" && it.text=="第一章 天光"})
    check(on.render("错別字",0,"demo").text=="错别字" && on.render("错別字",0,"other").text=="错別字")
    check(runCatching{Rules.load(pack.replace("\"en\"","\"cn\""))}.isFailure)
    check(Rules.load("""{"version":1,"rules":[]}""").render(raw,start,"demo").text==raw)
    println("PASS encodings, identity, rule toggles, deletion, scope, source mapping")
    val folder=Files.createTempDirectory("yuedu").toFile()
    val initial=State(api.profile,key,text.length)
    val down=Endpoint("http://127.0.0.1:1","test","personal")
    val offline=Journal(File(folder,"offline"),initial.copy(profile=down.profile))
    offline.change {it.moved(32)}
    check(runCatching{Sync(offline,down,"win").run()}.isFailure)
    check(offline.state.dirty && offline.state.pos==32)
    println("PASS local edition anchor, ambiguous match, network unavailable")
    fun client(id:String)=Sync(Journal(File(folder,id),initial),api,id)
    var a=client("win"); val b=client("phone")
    fun Sync.move(p:Int)=journal.change{it.moved(p)}
    check(a.run().rev==0)
    a.move(clean.source[0]); check(a.run().rev==1); check(b.run().pos==text.indexOf("读"))
    b.move(80); check(b.run().rev==2); check(a.run().pos==80)
    a.move(35); b.move(102); b.run()
    val clash=requireNotNull(a.run().conflict); check(clash.pos==102)
    a.journal.change {it.choose(clash,true)}; check(a.run().rev==4); check(b.run().pos==35)
    println("PASS bidirectional, offline conflict, explicit rewind")
    a.move(120); val flight=a.journal.change {it.begin("win","lost")}.pending!!
    api.call(key,flight) // commit succeeds but client never saves acknowledgement
    a.move(130); a=client("win")
    check(a.run().let{it.rev==5 && it.dirty && it.pos==130})
    check(a.run().rev==6 && b.run().pos==130)
    check(runCatching{api.call(key,flight.copy(pos=121))}.exceptionOrNull()?.message=="HTTP 422")
    check(runCatching{Endpoint(url,"wrong","personal").call(key)}.exceptionOrNull()?.message=="HTTP 401")
    check(runCatching{Sync(a.journal,Endpoint(url,"test","other"),"win").run()}.isFailure)
    println("PASS restart, lost ACK replay, later move, mismatched replay, auth and profile isolation")
    val results=java.util.concurrent.ConcurrentLinkedQueue<Int>()
    (1..2).map {i->thread {results.add(api.call(key,Write(6,160+i,text.length,"d$i","race$i")).first)}}.forEach{it.join()}
    check(results.sorted()==listOf(200,409))
    a.move(200); val remote=requireNotNull(a.run().conflict)
    check(!a.journal.change{it.choose(remote,false)}.dirty && a.run().pos==remote.pos)
    val blocked=Journal(File(folder,"missing/state"),initial)
    check(runCatching{blocked.change{it.moved(22)}}.isFailure && blocked.state==initial)
    val s=ReadingSession("one",key,"win",5000); check(activeMillis(listOf(s,s))==5000L)
    folder.deleteRecursively()
    println("PASS concurrent CAS, accept remote, failed storage, session deduplication")
    val sample="文".repeat(3500000).toByteArray()
    val ms=measureTimeMillis {check(edition(decode(sample)).length==67)}
    println("Probe: decode + hash ${sample.size} bytes = $ms ms (JVM only, not open time)")
}

package yuedu.app

import com.google.gson.Gson
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.test.*
import yuedu.*

class CoordinatorTest {
    @Test fun separateLibrariesDebounceConflictAndLostAck()=runBlocking {
        val dir=Files.createTempDirectory("two-readers").toFile()
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val json=Gson()
        val posts=AtomicInteger()
        val lose=AtomicBoolean()
        val receipts=mutableMapOf<String,Head>()
        val ep=Endpoint("http://127.0.0.1:${server.address.port}","local-test","personal")
        val events=Channel<String>(Channel.UNLIMITED)
        val clients=mutableListOf<SyncCoordinator>()
        fun client(device:String):Pair<SyncCoordinator,Journal> {
            val root=File(dir,device).apply {mkdirs()}
            val repo=LibraryRepository(libraryDriver(File(root,"db")),root)
            val book=repo.importTxt(File(root,"in.txt").apply {writeText("阅读测试\n".repeat(500))})
            val holder=ProgressHolder(repo,device)
            val sync=SyncCoordinator(this,holder,ep,50,500){_,err-> events.trySend(err ?: "ok") }
            clients.add(sync)
            return sync to holder.open(ep.profile,book.edition,book.units)
        }
        suspend fun next()=withTimeout(7000){ events.receive() }
        try {
            val (a,ja)=client("A");val (b,jb)=client("B")
            var head=Head(ja.state.edition,0,0,0,null,null)
            server.createContext("/"){ ex ->
                var code=200
                var response=head
                if(ex.requestMethod=="POST") {
                    posts.incrementAndGet()
                    val w=ex.requestBody.reader().use { json.fromJson(it,Write::class.java) }
                    val seen=receipts[w.op]
                    when {
                        seen!=null -> response=seen
                        w.base!=head.rev -> code=409
                        else -> {
                            head=Head(head.edition,w.base+1,w.pos,w.size,w.device,w.op)
                            receipts[w.op]=head;response=head
                            if(lose.getAndSet(false)) code=503
                        }
                    }
                }
                val bytes=json.toJson(response).toByteArray()
                ex.sendResponseHeaders(code,bytes.size.toLong());ex.responseBody.use {it.write(bytes)}
            }
            server.start()
            for(i in 1..10){ja.change{it.moved(i*100)};a.request(ja)}
            assertEquals("ok",next());assertEquals(1,posts.get());assertFalse(ja.state.dirty)
            b.request(jb,true);assertEquals("ok",next());assertEquals(1000,jb.state.pos)
            ja.change{it.moved(300)};lose.set(true);a.request(ja,true)
            assertEquals("HTTP 503",next());assertNotNull(ja.state.pending)
            assertEquals("ok",next());assertEquals(2,ja.state.rev);assertNull(ja.state.pending)
            assertEquals(3,posts.get())
            b.request(jb,true);assertEquals("ok",next());assertEquals(300,jb.state.pos)
            ja.change{it.moved(350)};jb.change{it.moved(500)}
            a.request(ja,true);assertEquals("ok",next())
            b.request(jb,true);assertEquals("ok",next());assertEquals(350,jb.state.conflict?.pos)
            assertEquals(500,jb.state.pos);assertEquals(4,posts.get())
            jb.change {it.choose(requireNotNull(it.conflict),true)};b.request(jb,true)
            assertEquals("ok",next());assertEquals(4,jb.state.rev);assertFalse(jb.state.dirty)
        } finally { clients.forEach {it.close()};server.stop(0);dir.deleteRecursively() }
    }
}

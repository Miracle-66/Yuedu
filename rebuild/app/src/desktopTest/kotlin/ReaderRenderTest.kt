@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package yuedu.app

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import java.io.File
import kotlin.test.*
import yuedu.*

class ReaderRenderTest {
    private fun ImageComposeScene.shot(name:String) {
        val output=File("build/reader-snapshots/$name.png")
        output.parentFile.mkdirs()
        repeat(5){render().close();Thread.sleep(45)}
        render().use { image -> image.encodeToData()!!.use { output.writeBytes(it.bytes) } }
        assertTrue(output.length()>8_000,"Empty frame: $name")
    }

    private fun ImageComposeScene.settle() {
        repeat(7){ render().close(); Thread.sleep(35) }
    }

    private fun ImageComposeScene.click(x:Int,y:Int) {
        val p=Offset(x.toFloat(),y.toFloat())
        sendPointerEvent(PointerEventType.Press,p)
        sendPointerEvent(PointerEventType.Release,p)
        settle()
    }

    private fun ImageComposeScene.drag(x1:Int,x2:Int,y:Int) {
        sendPointerEvent(PointerEventType.Press,Offset(x1.toFloat(),y.toFloat()),type=PointerType.Touch)
        render().close()
        repeat(8){ i-> sendPointerEvent(PointerEventType.Move,Offset((x1+(x2-x1)*(i+1)/8).toFloat(),y.toFloat()),type=PointerType.Touch); render().close() }
        sendPointerEvent(PointerEventType.Release,Offset(x2.toFloat(),y.toFloat()),type=PointerType.Touch)
        settle()
    }

    private fun sampleBook():Pair<BookFile,List<ChapterRow>> {
        val file=listOf(File("../fixtures/p0-sample.txt"),File("fixtures/p0-sample.txt")).first{it.isFile}
        val text=file.readText()
        val book=BookFile(file,BookIndex(listOf(Block(0,0)),text.length,file.length()))
        val rules=Rules.load(RuleStore.DEFAULT)
        val chs=ArrayList<ChapterRow>()
        book.eachLine{ l-> if(rules.chapterOf(l.text,"v1-test")!=null) chs.add(ChapterRow(l.start,l.text.trim())) }
        return book to chs
    }

    @Test fun chapterStartsNewPage() {
        val (book,chs)=sampleBook()
        assertEquals(6,chs.size)
        val rules=Rules.load(RuleStore.DEFAULT)
        var pos by mutableStateOf(0)
        val scene=ImageComposeScene(390,844) {
            YTheme(Platform.Android,false) {
                Reader(book,rules,"v1-test",pos,defaultPrefs(false),"id",chs,{pos=it},{},{},emptyList(),"p0",null,true,false,null,{},{},{})
            }
        }
        try {
            repeat(8){scene.render().close();Thread.sleep(40)}
            val visited=arrayListOf(pos)
            repeat(20){
                scene.click(330,422)
                if(visited.last()!=pos) visited.add(pos)
            }
            for(c in chs) assertTrue(c.start in visited,"chapter ${c.start} ${c.title} is not a page start: $visited")
            for(i in 1 until visited.size) for(c in chs)
                assertFalse(visited[i-1]<c.start && c.start<visited[i],"page ${visited[i-1]}->${visited[i]} skips chapter ${c.start}")
        } finally { scene.close() }
    }

    @Test fun turnsAreReversible() {
        val (book,chs)=sampleBook()
        val rules=Rules.load(RuleStore.DEFAULT)
        for(platform in Platform.values()) {
            val mobile=platform==Platform.Android
            val w=if(mobile) 390 else 1280
            val h=if(mobile) 844 else 800
            var pos by mutableStateOf(0)
            val scene=ImageComposeScene(w,h) {
                YTheme(platform,false) {
                    Reader(book,rules,"v1-test",pos,defaultPrefs(!mobile),"id",chs,{pos=it},{},{},emptyList(),"p0",null,true,false,null,{},{},{})
                }
            }
            try {
                repeat(8){scene.render().close();Thread.sleep(40)}
                val forward=arrayListOf(pos)
                repeat(4){
                    scene.click(w-60,h/2)
                    assertNotEquals(forward.last(),pos,"Forward turn stuck at $pos ($platform)")
                    forward.add(pos)
                }
                for(i in forward.lastIndex downTo 1) {
                    scene.click(60,h/2)
                    assertEquals(forward[i-1],pos,"Back from ${forward[i]} on $platform")
                }
            } finally { scene.close() }
        }
    }

    @Test fun swipeTurnsPages() {
        val file=File.createTempFile("swipe",".txt")
        val text="第一章 江上来信\n"+"江水向东流去，船舷边的灯火随波摇晃。远处有人问，明天还会下雨吗？".repeat(600)
        file.writeText(text)
        val book=BookFile(file,BookIndex(listOf(Block(0,0)),text.length,file.length()))
        val rules=Rules.load("""{"version":1,"rules":[{"id":"c","kind":"chapter","pattern":"第一章.*"}]}""")
        try { for(platform in Platform.values()) {
            val mobile=platform==Platform.Android
            val w=if(mobile) 390 else 1280
            val h=if(mobile) 844 else 800
            var pos by mutableStateOf(0)
            val scene=ImageComposeScene(w,h) {
                YTheme(platform,false) {
                    Reader(book,rules,"test",pos,defaultPrefs(!mobile),"id",listOf(ChapterRow(0,"第一章")),
                        {pos=it},{},{},emptyList(),"江上来信",null,true,false,null,{},{},{})
                }
            }
            try {
                repeat(8){scene.render().close();Thread.sleep(40)}
                scene.click(w-60,h/2)
                val second=pos
                assertTrue(second>0,"tap did not advance: $pos")
                scene.drag(w/3,w-60,h/2)
                assertEquals(0,pos,"swipe right did not return to first page ($platform): $pos")
                scene.drag(w-60,w/3,h/2)
                assertEquals(second,pos,"swipe left did not advance ($platform): $pos")
                scene.drag(w/3,w-60,h/2)
                assertEquals(0,pos,"second swipe right did not return ($platform): $pos")
            } finally { scene.close() }
        } } finally {file.delete()}
    }

    @Test fun finishingMarksRead() {
        val (book,chs)=sampleBook()
        val rules=Rules.load(RuleStore.DEFAULT)
        val units=book.index.units
        var pos by mutableStateOf(0)
        val scene=ImageComposeScene(390,844) {
            YTheme(Platform.Android,false) {
                Reader(book,rules,"v1-test",pos,defaultPrefs(false),"id",chs,{pos=it},{},{},emptyList(),"p0",null,true,false,null,{},{},{})
            }
        }
        try {
            repeat(8){scene.render().close();Thread.sleep(40)}
            var guard=0
            while(pos<units && guard++<30){ scene.click(330,422); repeat(2){scene.render().close()} }
            assertEquals(units,pos,"last page must mark the book finished")
            assertEquals("读完",pct(pos,units))
            scene.click(330,422)
            assertEquals(units,pos,"tapping past the end stays finished")
            scene.click(60,422)
            assertTrue(pos<units,"turning back must leave the finished state: $pos")
            pos=units
            repeat(3){scene.render().close();Thread.sleep(40)}
            assertEquals(units,pos,"reopening at the finished position stays finished")
            scene.click(60,422)
            assertTrue(pos<units,"back from reopened finish: $pos")
        } finally { scene.close() }
        var dpos by mutableStateOf(units)
        val desktop=ImageComposeScene(1280,800) {
            YTheme(Platform.Desktop,false) {
                Reader(book,rules,"v1-test",dpos,defaultPrefs(true),"id",chs,{dpos=it},{},{},emptyList(),"p0",null,true,false,null,{},{},{})
            }
        }
        try {
            repeat(8){desktop.render().close();Thread.sleep(40)}
            assertEquals(units,dpos)
            desktop.click(60,400)
            assertTrue(dpos<units,"desktop back from finish: $dpos")
        } finally { desktop.close() }
    }

    @Test fun opensSinglePageWithoutMarkingRead() {
        val file=File.createTempFile("single",".txt")
        val text="一篇还没读的文章。".repeat(12)
        file.writeText(text)
        val book=BookFile(file,BookIndex(listOf(Block(0,0)),text.length,file.length()))
        val rules=Rules.load("""{"version":1,"rules":[]}""")
        var pos by mutableStateOf(0)
        val scene=ImageComposeScene(390,844) {
            YTheme(Platform.Android,false) {
                Reader(book,rules,"v1-single",pos,defaultPrefs(false),"id",emptyList(),
                    {pos=it},{},{},emptyList(),"短篇",null,true,false,null,{},{},{})
            }
        }
        try {
            repeat(10){scene.render().close();Thread.sleep(40)}
            assertEquals(0,pos,"opening a single-page book must not mark it read")
        } finally { scene.close(); file.delete() }
    }

    @Test fun shelf() {
        val books=listOf("山海之间","星海","长安旧事","林深见鹿","潮汐","银河来信","夜航","远山").mapIndexed { i,t->
            ShelfRow("$i",t,"local","$i",100,"sample",null)
        }
        for(platform in Platform.values()) {
            val mobile=platform==Platform.Android
            val scene=ImageComposeScene(if(mobile) 390 else 1280,if(mobile) 844 else 800) {
                YTheme(platform,false) {
                    androidx.compose.material3.Surface {
                        ShelfScreen(defaultPrefs(!mobile),{},books,emptyMap(),true,{},false,"",{},{},{},{})
                    }
                }
            }
            try { scene.shot("shelf-$platform") } finally { scene.close() }
        }
    }

    @Test fun wheelTurnsPages() {
        val file=File.createTempFile("wheel",".txt")
        val text="第一章 江上来信\n"+"江水向东流去，船舷边的灯火随波摇晃。远处有人问，明天还会下雨吗？".repeat(600)
        file.writeText(text)
        val book=BookFile(file,BookIndex(listOf(Block(0,0)),text.length,file.length()))
        val rules=Rules.load("""{"version":1,"rules":[{"id":"c","kind":"chapter","pattern":"第一章.*"}]}""")
        try {
            var pos by mutableStateOf(0)
            val scene=ImageComposeScene(1280,800) {
                YTheme(Platform.Desktop,false) {
                    Reader(book,rules,"test",pos,defaultPrefs(true),"id",listOf(ChapterRow(0,"第一章")),
                        {pos=it},{},{},emptyList(),"江上来信",null,true,false,null,{},{},{})
                }
            }
            try {
                repeat(8){scene.render().close();Thread.sleep(60)}
                scene.sendPointerEvent(PointerEventType.Move,Offset(640f,400f))
                scene.render().close()
                scene.sendPointerEvent(PointerEventType.Scroll,Offset(640f,400f),scrollDelta=Offset(0f,1f))
                scene.settle()
                val afterDown=pos
                assertTrue(afterDown>0,"Wheel down did not turn page: $afterDown")
                Thread.sleep(150)
                scene.sendPointerEvent(PointerEventType.Scroll,Offset(640f,400f),scrollDelta=Offset(0f,-1f))
                scene.settle()
                assertEquals(0,pos,"Wheel up did not return to earlier page: $pos")
            } finally { scene.close() }
        } finally { file.delete() }
    }

    @Test fun screens() {
        val dir=java.nio.file.Files.createTempDirectory("yuedu-screens").toFile()
        val repo=LibraryRepository(libraryDriver(File(dir,"library.db")),dir)
        val books=listOf("山海之间","星海","长安旧事","林深见鹿").mapIndexed { i,t->
            ShelfRow("$i",t,"local","$i",100,"sample",null)
        }
        val store=RuleStore(dir)
        try {
            for(platform in Platform.values()) {
                val mobile=platform==Platform.Android
                val w=if(mobile) 390 else 1280
                val h=if(mobile) 844 else 800
                val dev=if(mobile) "android" else "desktop"
                val settings=ImageComposeScene(w,h) {
                    YTheme(platform,false) { androidx.compose.material3.Surface(color=androidx.compose.material3.MaterialTheme.colorScheme.background) {
                        SettingsScreen(prefs=defaultPrefs(!mobile),onPrefs={},url="",token="",onSaveSync={_,_->},device=dev,
                            busy=false,message="",waiting=emptyList(),onVerify={},onSyncNow={},onOpenRules={},dir=dir,
                            books=emptyList(),version="0.13",
                            mig=MigrationUi("",{},false,null,null,null,{},{}))
                    } }
                }
                try { settings.shot("settings-$platform") } finally { settings.close() }
                val rules=ImageComposeScene(w,h) {
                    YTheme(platform,false) { androidx.compose.material3.Surface(color=androidx.compose.material3.MaterialTheme.colorScheme.background) {
                        RulesScreen(store,null,emptyList(),"",{},{ _, _ -> },{})
                    } }
                }
                try { rules.shot("rules-$platform") } finally { rules.close() }
                val stats=ImageComposeScene(w,h) {
                    YTheme(platform,false) { androidx.compose.material3.Surface(color=androidx.compose.material3.MaterialTheme.colorScheme.background) {
                        StatsScreen(books,StatsRepository(repo.db,dev),dev)
                    } }
                }
                try { stats.shot("stats-$platform") } finally { stats.close() }
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun turnAndMenu() {
        val file=File.createTempFile("reader",".txt")
        val text="第一章 江上来信\n"+"江水向东流去，船舷边的灯火随波摇晃。远处有人问，明天还会下雨吗？".repeat(600)
        file.writeText(text)
        val book=BookFile(file,BookIndex(listOf(Block(0,0)),text.length,file.length()))
        val rules=Rules.load("""{"version":1,"rules":[{"id":"c","kind":"chapter","pattern":"第一章.*"}]}""")
        try { for(platform in Platform.values()) {
            val mobile=platform==Platform.Android
            val w=if(mobile) 390 else 1280
            val h=if(mobile) 844 else 800
            var pos by mutableStateOf(0)
            var moves=0
            val scene=ImageComposeScene(w,h) {
                YTheme(platform,false) {
                    Reader(book,rules,"test",pos,defaultPrefs(!mobile),"id",listOf(ChapterRow(0,"第一章")),
                        {pos=it;moves++},{},{},emptyList(),"江上来信",null,true,false,null,{},{},{})
                }
            }
            try {
                scene.shot("read-$platform")
                scene.click(w-60,h/2)
                scene.shot("next-$platform")
                assertTrue(pos in 10 until text.length,"Long paragraph did not advance: $pos")
                val before=pos
                scene.click(60,h/2)
                scene.shot("return-$platform")
                assertEquals(0,pos)
                assertEquals(2,moves)
                pos=before
                scene.shot("external-$platform")
                assertEquals(2,moves,"External position echoed as a new local movement")
                assertContentEquals(File("build/reader-snapshots/next-$platform.png").readBytes(),
                    File("build/reader-snapshots/external-$platform.png").readBytes())
                scene.click(w/2,h/2)
                scene.shot("menu-$platform")
                assertEquals(before,pos)
                scene.click(if(mobile) w/4 else w-28,if(mobile) h-28 else 20)
                scene.shot("type-$platform")
            } finally { scene.close() }
        } } finally {file.delete()}
    }
}

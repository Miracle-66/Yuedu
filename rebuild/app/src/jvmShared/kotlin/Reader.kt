package yuedu.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import yuedu.*
import yuedu.State

@Composable
fun Reader(bf:BookFile, rules:Rules, edition:String, initialPos:Int, prefs:Prefs, bookId:String,
           chapters:List<ChapterRow>, onMoved:(Int)->Unit, onPrefs:(Prefs)->Unit, onBookmark:(Int)->Unit,
           bookmarks:List<Pair<Int,String>>, bookTitle:String, state:State?, offline:Boolean, busy:Boolean,
           syncError:String?, onBack:()->Unit, onSync:()->Unit, onChoose:(Boolean)->Unit) = key(edition) {
    val desktop=isDesktop()
    val theme=ReadTheme.of(prefs.theme)
    val ink=theme.fg
    val accent=if(theme.night) Color(0xff96d9be) else Color(0xff176c58)
    val colors=if(theme.night) darkColorScheme(primary=accent) else lightColorScheme(primary=accent)
    val units=bf.index.units
    val pos=initialPos.coerceIn(0,units)
    var anchor by remember { mutableStateOf(pos) }
    var panel by remember { mutableStateOf("") }
    var auto by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    var brightness by remember { mutableStateOf(-1f) }
    var pinned by remember { mutableStateOf(false) }
    var hot by remember { mutableStateOf("") }
    var over by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val focus=remember { FocusRequester() }
    fun show(name:String, pin:Boolean=true) { panel=name; pinned=pin; hot=""; over=false }
    fun close()=show("",false)
    fun back() { when { panel!="" -> close(); full -> full=false; else -> onBack() } }
    fun jump(to:Int) { close(); val p=to.coerceIn(0,units); if(p!=pos) onMoved(p) }
    fun night()=onPrefs(if(theme.night) prefs.copy(theme=prefs.dayTheme) else prefs.copy(dayTheme=prefs.theme,theme="Night"))
    fun favorite()=onPrefs(prefs.copy(favorites=if(bookId in prefs.favorites) prefs.favorites-bookId else prefs.favorites+bookId))
    ReaderWindow(full,brightness,::back)
    LaunchedEffect(hot) { if(hot!="") { delay(500); show(hot,false) } }
    LaunchedEffect(notice) { if(notice!="") { delay(1800); notice="" } }
    LaunchedEffect(panel,over,pinned) { if(desktop && panel!="" && !over && !pinned) {delay(450); close()} }
    val chapter=remember(chapters,pos) { chapters.indexOfLast { it.start<=pos } }
    val start=chapters.getOrNull(chapter)?.start ?: 0
    val end=chapters.getOrNull(chapter+1)?.start ?: units
    val density=LocalDensity.current
    val measurer=rememberTextMeasurer()
    var failure by remember { mutableStateOf<String?>(null) }
    val lines by produceState<List<Pair<RawLine,Line>>>(emptyList(),bf,anchor,rules) {
        try {
            value=withContext(Dispatchers.IO) {
                bf.window(anchor,6000,12000).filter { it.end>anchor-6000 }.map { it to rules.render(it.text,it.start,edition) }
            }
            failure=null
        } catch(e:CancellationException){throw e} catch(e:Exception){failure=e.message ?: "正文读取失败"}
    }
    val first=lines.firstOrNull()?.first?.start ?: 0
    val last=lines.lastOrNull()?.first?.end ?: 0
    LaunchedEffect(pos,first,last) {
        if((first>0 && pos-first<2300) || (last<units && last-pos<4500)) anchor=pos
    }
    MaterialTheme(colorScheme=colors.copy(surface=theme.bg,onSurface=ink,onSurfaceVariant=ink.copy(.75f),
        surfaceVariant=ink.copy(.055f),primaryContainer=accent.copy(.13f),onPrimaryContainer=accent,
        secondaryContainer=ink.copy(.13f),onSecondaryContainer=accent)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(theme.bg)) {
            val count=if(desktop && !prefs.scroll && maxWidth>=700.dp) prefs.columns.coerceIn(1,2) else 1
            val margin=prefs.marginDp.coerceIn(4,64).dp
            val vertical=if(desktop) 46.dp else 32.dp
            val gap=if(count==2) 48.dp else 0.dp
            val width=with(density){ ((maxWidth-margin*2-gap)/count).toPx().toInt().coerceAtLeast(1) }
            val height=with(density){ (maxHeight-vertical*2).roundToPx().coerceAtLeast(1) }
            val para=with(density){ prefs.paragraph.dp.roundToPx() }
            val endMarker=if(lines.isNotEmpty() && last>=units) units else -1
            val rows=remember(lines,measurer,width,para,prefs.fontSize,prefs.lineSpacing,prefs.typeface,prefs.bold,
                prefs.tracking,prefs.justify,prefs.indent,prefs.indentSize,endMarker){layoutRows(lines,prefs,measurer,width,para,endMarker)}
            val finished=pos>=units
            val raw=remember(rows,pos){ if(rows.isEmpty()) 0 else rows.indexOfLast { it.source<=pos }.coerceAtLeast(0) }
            val at=remember(rows,pos,finished,height,count,prefs.scroll){
                when {
                    rows.isEmpty() -> 0
                    finished -> pageStartBefore(rows.size,rows.size,height,count,{rows[it].height},{rows[it].gap},{rows[it].chapter})
                    prefs.scroll -> raw
                    else -> pageStartAt(raw,rows.size,height,count,{rows[it].height},{rows[it].gap},{rows[it].chapter})
                }
            }
            val starts=remember(rows,at,height,count) {
                columnStarts(rows.size-at,height,{rows[at+it].height},{rows[at+it].gap},{rows[at+it].chapter},count)
                    .take(count+1).map { it+at }
            }
            fun turn(direction:Int) {
                if(rows.isEmpty()) return
                if(direction>0) {
                    val next=starts.getOrNull(count)
                    if(next!=null) jump(rows[next].source)
                    else if(last<units) jump(last)
                    else { auto=false; if(pos<units) jump(units); notice="已读完 · 进度 100%" }
                } else {
                    val cursor=if(at>0) pageStartBefore(at,rows.size,height,count,{rows[it].height},{rows[it].gap},{rows[it].chapter}) else 0
                    jump(if(cursor==at && first>0) first-1 else rows[cursor].source)
                }
            }
            val endReached=rows.isNotEmpty() && last>=units && starts.getOrNull(count)==null
            LaunchedEffect(endReached,pos,prefs.scroll) {
                if(!prefs.scroll && endReached && pos<units) jump(units)
            }
            val turnRef=remember { arrayOfNulls<(Int)->Unit>(1) }
            turnRef[0]=::turn
            val wheelGate=remember { longArrayOf(0L) }
            val foreground=androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(auto,pos,panel,prefs.autoSeconds,state?.conflict,rows.isEmpty(),foreground) {
                if(auto && foreground && panel=="" && state?.conflict==null && rows.isNotEmpty()) { delay(prefs.autoSeconds*1000L);turnRef[0]?.invoke(1) }
            }
            val tap by rememberUpdatedState<(Float)->Unit>({ x -> when {
                panel!="" -> close()
                prefs.tapPages && !prefs.scroll && x<.32f -> turnRef[0]?.invoke(-1)
                prefs.tapPages && !prefs.scroll && x>.68f -> turnRef[0]?.invoke(1)
                else -> show("menu")
            } })
            val body=Modifier.fillMaxSize().focusRequester(focus).onPreviewKeyEvent { e ->
                if(e.type!=KeyEventType.KeyDown) false else when {
                    e.key==Key.Escape -> { back();true }
                    e.key==Key.F && e.isCtrlPressed -> { show("全文搜索");true }
                    e.key==Key.DirectionLeft || e.key==Key.PageUp -> {turnRef[0]?.invoke(-1);true}
                    e.key==Key.DirectionRight || e.key==Key.PageDown -> {turnRef[0]?.invoke(1);true}
                    else -> false
                }
            }.focusable().pointerInput(Unit) { detectTapGestures { tap(it.x/size.width) } }
                .then(if(prefs.scroll) Modifier else Modifier.pointerInput(Unit) {
                    var dx=0f
                    detectHorizontalDragGestures(onDragStart={dx=0f},onDragEnd={
                        if(kotlin.math.abs(dx)>38.dp.toPx()) turnRef[0]?.invoke(if(dx<0) 1 else -1)
                    }) { change,d -> change.consume();dx+=d }
                }).then(if(desktop && !prefs.scroll) Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while(true) {
                            val e=awaitPointerEvent()
                            if(e.type==PointerEventType.Scroll) {
                                val dy=e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                if(dy!=0f) {
                                    e.changes.forEach { it.consume() }
                                    val now=System.currentTimeMillis()
                                    if(now-wheelGate[0]>110) { wheelGate[0]=now; turnRef[0]?.invoke(if(dy>0) 1 else -1) }
                                }
                            }
                        }
                    }
                } else Modifier).padding(horizontal=margin,vertical=vertical)
            LaunchedEffect(panel,prefs.scroll) { if(desktop && panel=="") focus.requestFocus() }
            if(prefs.scroll) {
                val list=rememberLazyListState()
                val current by rememberUpdatedState(pos)
                var userPos by remember { mutableStateOf(-1) }
                var positioning by remember { mutableStateOf(false) }
                LaunchedEffect(rows,pos) {
                    if(rows.isNotEmpty() && (pos!=userPos || rows.getOrNull(list.firstVisibleItemIndex)?.source!=pos)) {
                        positioning=true
                        try { list.scrollToItem(at);withFrameNanos { } } finally { positioning=false }
                    }
                }
                LaunchedEffect(list,rows) {
                    snapshotFlow { list.isScrollInProgress }.drop(1).filter { !it }.collect {
                        if(positioning) return@collect
                        val target=rows.getOrNull(list.firstVisibleItemIndex)?.source ?: return@collect
                        if(target!=current){userPos=target;onMoved(target)}
                    }
                }
                LazyColumn(body,state=list) { items(rows.size) { VisualText(rows[it],ink) } }
            } else Row(body,horizontalArrangement=Arrangement.spacedBy(gap)) {
                repeat(count) { c -> Column(Modifier.weight(1f)) {
                    val from=starts.getOrNull(c) ?: rows.size
                    for(i in from until (starts.getOrNull(c+1) ?: rows.size)) VisualText(rows[i],ink)
                } }
            }
            if(count==2) Box(Modifier.align(Alignment.Center).padding(vertical=vertical).fillMaxHeight().width(1.dp).background(ink.copy(.09f)))
            if(!desktop && panel!="") Box(Modifier.matchParentSize().background(Color.Black.copy(.32f)))
            if(failure!=null) Text(failure.orEmpty(),Modifier.align(Alignment.Center),color=colors.error)
            if(notice!="") Surface(Modifier.align(Alignment.BottomCenter).padding(bottom=if(desktop) 56.dp else 44.dp),
                shape=RoundedCornerShape(18.dp),color=ink.copy(.82f)) {
                Text(notice,Modifier.padding(horizontal=14.dp,vertical=7.dp),color=theme.bg,fontSize=13.sp)
            }
            if(desktop && panel=="") {
                fun hover(name:String,inside:Boolean){ if(inside) hot=name else if(hot==name) hot="" }
                listOf("top","bottom","目录","界面").forEachIndexed { i,name ->
                    val target=when(i){
                        0->Modifier.align(Alignment.TopCenter).fillMaxWidth().height(40.dp)
                        1->Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(40.dp)
                        else->Modifier.align(if(i==2) Alignment.CenterStart else Alignment.CenterEnd).width(40.dp).fillMaxHeight(.4f)
                    }
                    Box(target.watchHover { hover(name,it) }.pointerHoverIcon(PointerIcon.Hand).clickable {show(name)},contentAlignment=Alignment.Center) {
                        if(hot==name) YIcon(listOf(YGlyph.More,YGlyph.Adjust,YGlyph.Toc,YGlyph.Type)[i],ink.copy(.42f),18.dp)
                    }
                }
            }
            if(panel=="menu" || panel=="top") {
                Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().watchHover {over=it}
                    .background(theme.bg.copy(if(desktop) .95f else .98f))) {
                    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        YIconButton(YGlyph.Back,"返回书架",onBack)
                        YIconButton(YGlyph.Bookmark,"添加书签",{onBookmark(pos);show("书签")})
                        if(desktop) YIconButton(if(full) YGlyph.ExitFull else YGlyph.Full,"切换全屏",{full=!full})
                        Spacer(Modifier.weight(1f))
                        if(desktop){
                            YIconButton(YGlyph.Toc,"目录",{show("目录")})
                            YIconButton(YGlyph.Search,"全文搜索",{show("全文搜索")})
                        }
                        YIconButton(YGlyph.Heart,"收藏",::favorite,tint=if(bookId in prefs.favorites) accent else ink.copy(.7f))
                        YIconButton(YGlyph.Sync,"同步状态",{show("同步")})
                        if(desktop){
                            YIconButton(if(theme.night) YGlyph.Sun else YGlyph.Moon,"昼夜切换",::night)
                            YIconButton(YGlyph.Type,"排版",{show("界面")})
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(.07f)))
                }
            }
            if(panel=="menu" || panel=="bottom") {
                if(!desktop) Brightness(brightness){brightness=it}
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().watchHover {over=it}
                    .background(theme.bg.copy(if(desktop) .95f else 1f),
                        if(desktop) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart=20.dp, topEnd=20.dp))) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(.07f)))
                    Column(Modifier.padding(horizontal=12.dp)) {
                        if(!desktop) {
                            Box(Modifier.fillMaxWidth().padding(top=8.dp), contentAlignment=Alignment.Center) {
                                Box(Modifier.width(32.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(ink.copy(.16f)))
                            }
                            Row(Modifier.fillMaxWidth().padding(top=12.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
                                RoundTool(YGlyph.Search,"全文搜索"){show("全文搜索")}
                                RoundTool(if(auto) YGlyph.Pause else YGlyph.Play,"自动翻页"){auto=!auto;close()}
                                RoundTool(YGlyph.Bookmark,"书签"){show("书签")}
                                RoundTool(if(theme.night) YGlyph.Sun else YGlyph.Moon,"昼夜切换",::night)
                            }
                        }
                        val local=!desktop && prefs.chapterSeek && end>start && pos<end
                        Row(Modifier.padding(top=if(desktop) 4.dp else 6.dp),verticalAlignment=Alignment.CenterVertically) {
                            YIconButton(YGlyph.SkipBack,"上一章",{ jump(chapters.getOrNull(chapter-1)?.start ?: 0) },enabled=pos>0)
                            if(desktop) YIconButton(YGlyph.Prev,"上一页",{turn(-1)})
                            Seek(pos,if(local) start else 0,if(local) end-1 else units,::jump)
                            if(desktop) YIconButton(YGlyph.Next,"下一页",{turn(1)})
                            YIconButton(YGlyph.SkipForward,"下一章",{jump(end)},enabled=end<units)
                        }
                        if(!desktop) Row(Modifier.fillMaxWidth().padding(top=4.dp, bottom=8.dp),horizontalArrangement=Arrangement.SpaceAround) {
                            listOf("目录" to YGlyph.Toc,"背景" to YGlyph.Palette,"界面" to YGlyph.Type,"设置" to YGlyph.Settings).forEach { (name,icon)->
                                Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable {show(name)}.padding(horizontal=16.dp, vertical=6.dp),
                                    horizontalAlignment=Alignment.CenterHorizontally) {
                                    YIcon(icon,ink.copy(.82f),22.dp)
                                    Spacer(Modifier.height(3.dp))
                                    Text(name,fontSize=11.sp,color=ink.copy(.72f))
                                }
                            }
                        }
                    }
                }
            }
            if(panel !in listOf("","menu","top","bottom")) {
                ReaderPanel(panel,bookTitle,::close,{over=it},{show(it)},bf,chapters,chapter,bookmarks,::jump,prefs,onPrefs) {
                    SyncChip(state,offline,busy,syncError)
                    if(syncError!=null) Text(syncError,color=colors.error)
                    TextButton(onClick=onSync,enabled=!busy && !offline){Text(if(offline) "本机模式" else "立即同步")}
                }
            }
            state?.conflict?.let { c -> AlertDialog(onDismissRequest={},title={Text("进度冲突")},
                text={Text("本机 ${pct(pos,units)} · 远端 ${pct(c.pos,units)}")},
                confirmButton={TextButton({onChoose(false);close()}){Text("采用远端")}},
                dismissButton={TextButton({onChoose(true);close()}){Text("保留本机")}}) }
        }
    }
}

@Composable
internal fun Modifier.watchHover(change:(Boolean)->Unit):Modifier {
    val source=remember { MutableInteractionSource() }
    val inside by source.collectIsHoveredAsState()
    LaunchedEffect(inside){change(inside)}
    return hoverable(source)
}

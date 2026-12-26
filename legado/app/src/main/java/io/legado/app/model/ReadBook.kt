package io.legado.app.model

import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.constant.PageAnim.scrollPageAnim
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookProgress
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.ReadRecord
import io.legado.app.help.AppWebDav
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.book.isImage
import io.legado.app.help.book.isLocal
import io.legado.app.help.book.isLocalTxt
import io.legado.app.help.book.isPdf
import io.legado.app.help.book.isSameNameAuthor
import io.legado.app.help.book.readSimulating
import io.legado.app.help.book.simulatedTotalChapterNum
import io.legado.app.help.book.update
import io.legado.app.help.config.AppConfig
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.globalExecutor
import io.legado.app.model.localBook.TextFile
import io.legado.app.model.localBook.TxtCanonicalLocator
import io.legado.core.txt.TxtLocation
import io.legado.core.txt.TxtProgressSync
import io.legado.core.txt.TxtSyncConfig
import io.legado.core.txt.TxtSyncInput
import io.legado.core.txt.TxtSyncPendingRemote
import io.legado.core.txt.TxtSyncRecord
import io.legado.core.txt.TxtSyncState
import io.legado.core.txt.TxtSyncTransport
import io.legado.core.txt.TxtSyncHttpTransport
import io.legado.app.model.webBook.WebBook
import io.legado.app.service.BaseReadAloudService
import io.legado.app.service.CacheBookService
import io.legado.app.ui.book.read.page.entities.TextChapter
import io.legado.app.ui.book.read.page.provider.ChapterProvider
import io.legado.app.ui.book.read.page.provider.LayoutProgressListener
import io.legado.app.utils.postEvent
import io.legado.app.utils.stackTraceStr
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min


@Suppress("MemberVisibilityCanBePrivate")
object ReadBook : CoroutineScope by MainScope() {
    var book: Book? = null
    var callBack: CallBack? = null
    var inBookshelf = false
    var chapterSize = 0
    var simulatedChapterSize = 0
    var durChapterIndex = 0
    var durChapterPos = 0
    var isLocalBook = true
    var chapterChanged = false
    var prevTextChapter: TextChapter? = null
    var curTextChapter: TextChapter? = null
    var nextTextChapter: TextChapter? = null

    private data class PendingTxtRestore(
        val bookUrl: String,
        val chapterIndex: Int,
        val snippet: String,
        val originalChapterIndex: Int,
        val originalChapterPos: Int
    )

    private var pendingTxtRestore: PendingTxtRestore? = null
    private var pendingTxtRestoreFallback: Pair<Int, Int>? = null
    var bookSource: BookSource? = null
    var msg: String? = null
    private val loadingChapters = arrayListOf<Int>()
    private val readRecord = ReadRecord()
    private val chapterLoadingJobs = ConcurrentHashMap<Int, Coroutine<*>>()
    private val prevChapterLoadingLock = Mutex()
    private val curChapterLoadingLock = Mutex()
    private val nextChapterLoadingLock = Mutex()
    var readStartTime: Long = System.currentTimeMillis()

    /* 跳转进度前进度记录 */
    var lastBookProgress: BookProgress? = null

    /* web端阅读进度记录 */
    var webBookProgress: BookProgress? = null

    var preDownloadTask: Job? = null
    val downloadedChapters = hashSetOf<Int>()
    val downloadFailChapters = hashMapOf<Int, Int>()
    var contentProcessor: ContentProcessor? = null
    val downloadScope = CoroutineScope(SupervisorJob() + IO)
    val preDownloadSemaphore = Semaphore(2)
    val executor = globalExecutor
    private val txtSyncRunning = ConcurrentHashMap.newKeySet<String>()
    private val txtSyncLastStart = ConcurrentHashMap<String, Long>()
    private val txtSyncRetryJobs = ConcurrentHashMap<String, Job>()
    private val txtSyncScope = CoroutineScope(SupervisorJob() + IO)
    private val txtStateLock = Any()

    fun resetData(book: Book) {
        releaseAndCancel()
        pendingTxtRestore = null
        pendingTxtRestoreFallback = null
        TxtCanonicalLocator.clear()
        ReadBook.book = book
        readRecord.bookName = book.name
        readRecord.readTime = appDb.readRecordDao.getReadTime(book.name) ?: 0
        chapterSize = appDb.bookChapterDao.getChapterCount(book.bookUrl)
        simulatedChapterSize = if (book.readSimulating()) {
            book.simulatedTotalChapterNum()
        } else {
            chapterSize
        }
        contentProcessor = ContentProcessor.get(book)
        durChapterIndex = book.durChapterIndex
        durChapterPos = book.durChapterPos
        isLocalBook = book.isLocal
        clearTextChapter()
        callBack?.upContent()
        callBack?.upMenuView()
        callBack?.upPageAnim()
        upWebBook(book)
        lastBookProgress = null
        webBookProgress = null
        TextFile.clear()
        synchronized(this) {
            loadingChapters.clear()
            downloadedChapters.clear()
            downloadFailChapters.clear()
        }
    }

    fun upData(book: Book) {
        releaseAndCancel()
        ReadBook.book = book
        chapterSize = appDb.bookChapterDao.getChapterCount(book.bookUrl)
        simulatedChapterSize = if (book.readSimulating()) {
            book.simulatedTotalChapterNum()
        } else {
            chapterSize
        }
        val pending = pendingTxtRestore
        if (pending != null && pending.bookUrl == book.bookUrl) {
            durChapterIndex = pending.chapterIndex
            durChapterPos = 0
            clearTextChapter()
        } else if (durChapterIndex != book.durChapterIndex) {
            durChapterIndex = book.durChapterIndex
            durChapterPos = book.durChapterPos
            clearTextChapter()
        }
        if (curTextChapter?.isCompleted == false) {
            curTextChapter = null
        }
        if (nextTextChapter?.isCompleted == false) {
            nextTextChapter = null
        }
        if (prevTextChapter?.isCompleted == false) {
            prevTextChapter = null
        }
        callBack?.upMenuView()
        upWebBook(book)
        synchronized(this) {
            loadingChapters.clear()
            downloadedChapters.clear()
            downloadFailChapters.clear()
        }
    }

    fun upWebBook(book: Book) {
        if (book.isLocal) {
            bookSource = null
            if (book.getImageStyle().isNullOrBlank() && (book.isImage || book.isPdf)) {
                book.setImageStyle(Book.imgStyleFull)
            }
        } else {
            appDb.bookSourceDao.getBookSource(book.origin)?.let {
                bookSource = it
                if (book.getImageStyle().isNullOrBlank()) {
                    var imageStyle = it.getContentRule().imageStyle
                    if (imageStyle.isNullOrBlank() && (book.isImage || book.isPdf)) {
                        imageStyle = Book.imgStyleFull
                    }
                    book.setImageStyle(imageStyle)
                    if (imageStyle.equals(Book.imgStyleSingle, true)) {
                        book.setPageAnim(0)
                    }
                }
            } ?: let {
                bookSource = null
            }
        }
    }

    fun upReadBookConfig(book: Book) {
        val oldIndex = ReadBookConfig.styleSelect
        ReadBookConfig.isComic = book.isImage
        if (oldIndex != ReadBookConfig.styleSelect) {
            postEvent(EventBus.UP_CONFIG, arrayListOf(1, 2, 5))
            if (AppConfig.readBarStyleFollowPage) {
                postEvent(EventBus.UPDATE_READ_ACTION_BAR, true)
            }
        }
    }

    suspend fun prepareTxtRestore(book: Book) {
        if (!book.isLocalTxt) return
        val config = book.readConfig ?: return
        val offset = config.txtOffset ?: return
        if (config.txtStatus != null && config.txtStatus != "resolved") {
            AppLog.put("TXT恢复跳过: status=${config.txtStatus}")
            return
        }
        if (config.txtNormalizeVersion != null &&
            config.txtNormalizeVersion != TxtLocation.NORMALIZE_VERSION
        ) {
            AppLog.put("TXT恢复跳过: version=${config.txtNormalizeVersion}")
            return
        }
        val snapshot = withContext(IO) { TxtCanonicalLocator.getSnapshot(book) } ?: return
        val total = config.txtTotalLength
        if (total != null && total != snapshot.sourceMap.totalLength) {
            AppLog.put("TXT恢复跳过: total=$total/${snapshot.sourceMap.totalLength}")
            return
        }
        val hash = config.txtContentHash
        if (hash != null && hash != snapshot.contentHash) {
            AppLog.put("TXT恢复跳过: hash mismatch")
            return
        }
        val target = withContext(IO) {
            TxtCanonicalLocator.findChapterForOffset(book, offset)
        } ?: run {
            AppLog.put("TXT恢复失败: 未找到章节 offset=$offset")
            return
        }
        pendingTxtRestore = PendingTxtRestore(
            bookUrl = book.bookUrl,
            chapterIndex = target.chapterIndex,
            snippet = target.snippet,
            originalChapterIndex = durChapterIndex,
            originalChapterPos = durChapterPos
        )
        durChapterIndex = target.chapterIndex
        durChapterPos = 0
    }

    private fun applyPendingTxtRestore(textChapter: TextChapter, chapterIndex: Int) {
        val pending = pendingTxtRestore ?: return
        if (pending.bookUrl != book?.bookUrl || pending.chapterIndex != chapterIndex) {
            return
        }
        pendingTxtRestore = null
        val displayText = textChapter.getContent()
        val normalized = TxtLocation.normalizeV1(displayText)
        val normalizedIndex = TxtLocation.locateNormalizedSnippet(
            normalized,
            pending.snippet
        ) ?: run {
            AppLog.put("TXT恢复失败: 正文未找到片段 chapter=$chapterIndex snippet=${pending.snippet}")
            pendingTxtRestoreFallback = pending.originalChapterIndex to pending.originalChapterPos
            scheduleTxtRestoreFallback()
            return
        }
        val displayIndex = TxtLocation.toRawOffset(displayText, normalizedIndex)
        val pageIndex = textChapter.getPageIndexByCharIndex(displayIndex)
        durChapterPos = textChapter.getReadLength(pageIndex)
    }

    private fun scheduleTxtRestoreFallback() {
        val fallback = pendingTxtRestoreFallback ?: return
        pendingTxtRestoreFallback = null
        Coroutine.async(this, Main) {
            delay(150)
            openChapter(fallback.first, fallback.second)
        }
    }

    fun setProgress(progress: BookProgress) {
        if (progress.durChapterIndex < chapterSize &&
            (durChapterIndex != progress.durChapterIndex
                    || durChapterPos != progress.durChapterPos)
        ) {
            durChapterIndex = progress.durChapterIndex
            durChapterPos = progress.durChapterPos
            saveRead()
            clearTextChapter()
            callBack?.upContent()
            loadContent(resetPageOffset = true)
        }
    }

    //暂时保存跳转前进度
    fun saveCurrentBookProgress() {
        if (lastBookProgress != null) return //避免进度条连续跳转不能覆盖最初的进度记录
        lastBookProgress = book?.let { BookProgress(it) }
    }

    //恢复跳转前进度
    fun restoreLastBookProgress() {
        lastBookProgress?.let {
            setProgress(it)
            lastBookProgress = null
        }
    }

    fun clearTextChapter() {
        clearExpiredChapterLoadingJob(true)
        prevTextChapter = null
        curTextChapter = null
        nextTextChapter = null
    }

    fun clearSearchResult() {
        curTextChapter?.clearSearchResult()
        prevTextChapter?.clearSearchResult()
        nextTextChapter?.clearSearchResult()
    }

    fun uploadProgress(toast: Boolean = false, successAction: (() -> Unit)? = null) {
        book?.let {
            launch(IO) {
                AppWebDav.uploadBookProgress(it, toast) {
                    successAction?.invoke()
                }
                ensureActive()
                it.update()
            }
        }
    }

    /**
     * 同步阅读进度
     * 如果当前进度快于服务器进度或者没有进度进行上传，如果慢与服务器进度则执行传入动作
     */
    fun syncProgress(
        newProgressAction: ((progress: BookProgress) -> Unit)? = null,
        uploadSuccessAction: (() -> Unit)? = null,
        syncSuccessAction: (() -> Unit)? = null
    ) {
        if (!AppConfig.syncBookProgress) return
        val book = book ?: return
        if (book.isLocalTxt) return
        Coroutine.async {
            AppWebDav.getBookProgress(book)
        }.onError {
            AppLog.put("拉取阅读进度失败", it)
        }.onSuccess { progress ->
            if (progress == null || progress.durChapterIndex < book.durChapterIndex ||
                (progress.durChapterIndex == book.durChapterIndex
                        && progress.durChapterPos < book.durChapterPos)
            ) {
                // 服务器没有进度或者进度比服务器快，上传现有进度
                Coroutine.async {
                    AppWebDav.uploadBookProgress(BookProgress(book), uploadSuccessAction)
                    book.update()
                }
            } else if (progress.durChapterIndex > book.durChapterIndex ||
                progress.durChapterPos > book.durChapterPos
            ) {
                // 进度比服务器慢，执行传入动作
                newProgressAction?.invoke(progress)
            } else {
                syncSuccessAction?.invoke()
            }
        }
    }

    fun upReadTime() {
        if (!AppConfig.enableReadRecord) {
            return
        }
        executor.execute {
            readRecord.readTime = readRecord.readTime + System.currentTimeMillis() - readStartTime
            readStartTime = System.currentTimeMillis()
            readRecord.lastRead = System.currentTimeMillis()
            appDb.readRecordDao.insert(readRecord)
        }
    }

    fun upMsg(msg: String?) {
        if (ReadBook.msg != msg) {
            ReadBook.msg = msg
            callBack?.upContent()
        }
    }

    fun moveToNextPage(): Boolean {
        var hasNextPage = false
        curTextChapter?.let {
            val nextPagePos = it.getNextPageLength(durChapterPos)
            if (nextPagePos >= 0) {
                hasNextPage = true
                it.getPage(durPageIndex)?.removePageAloudSpan()
                durChapterPos = nextPagePos
                callBack?.cancelSelect()
                callBack?.upContent()
                saveRead(true)
            }
        }
        return hasNextPage
    }

    fun moveToPrevPage(): Boolean {
        var hasPrevPage = false
        curTextChapter?.let {
            val prevPagePos = it.getPrevPageLength(durChapterPos)
            if (prevPagePos >= 0) {
                hasPrevPage = true
                durChapterPos = prevPagePos
                callBack?.upContent()
                saveRead(true)
            }
        }
        return hasPrevPage
    }

    fun moveToNextChapter(upContent: Boolean, upContentInPlace: Boolean = true): Boolean {
        if (durChapterIndex < simulatedChapterSize - 1) {
            durChapterPos = 0
            durChapterIndex++
            clearExpiredChapterLoadingJob()
            prevTextChapter = curTextChapter
            curTextChapter = nextTextChapter
            nextTextChapter = null
            if (curTextChapter == null) {
                AppLog.putDebug("moveToNextChapter-章节未加载,开始加载")
                if (upContentInPlace) callBack?.upContent()
                loadContent(durChapterIndex, upContent, resetPageOffset = false)
            } else if (upContent && upContentInPlace) {
                AppLog.putDebug("moveToNextChapter-章节已加载,刷新视图")
                callBack?.upContent()
            }
            loadContent(durChapterIndex.plus(1), upContent, false)
            saveRead()
            callBack?.upMenuView()
            AppLog.putDebug("moveToNextChapter-curPageChanged()")
            curPageChanged()
            return true
        } else {
            AppLog.putDebug("跳转下一章失败,没有下一章")
            return false
        }
    }

    suspend fun moveToNextChapterAwait(
        upContent: Boolean,
        upContentInPlace: Boolean = true
    ): Boolean {
        if (durChapterIndex < simulatedChapterSize - 1) {
            durChapterPos = 0
            durChapterIndex++
            clearExpiredChapterLoadingJob()
            prevTextChapter = curTextChapter
            curTextChapter = nextTextChapter
            nextTextChapter = null
            if (curTextChapter == null) {
                AppLog.putDebug("moveToNextChapter-章节未加载,开始加载")
                if (upContentInPlace) callBack?.upContentAwait()
                loadContentAwait(durChapterIndex, upContent, resetPageOffset = false)
            } else if (upContent && upContentInPlace) {
                AppLog.putDebug("moveToNextChapter-章节已加载,刷新视图")
                callBack?.upContentAwait()
            }
            loadContent(durChapterIndex.plus(1), upContent, false)
            saveRead()
            callBack?.upMenuView()
            AppLog.putDebug("moveToNextChapter-curPageChanged()")
            curPageChanged()
            return true
        } else {
            AppLog.putDebug("跳转下一章失败,没有下一章")
            return false
        }
    }

    fun moveToPrevChapter(
        upContent: Boolean,
        toLast: Boolean = true,
        upContentInPlace: Boolean = true
    ): Boolean {
        if (durChapterIndex > 0) {
            durChapterPos = if (toLast) prevTextChapter?.lastReadLength ?: Int.MAX_VALUE else 0
            durChapterIndex--
            clearExpiredChapterLoadingJob()
            nextTextChapter = curTextChapter
            curTextChapter = prevTextChapter
            prevTextChapter = null
            if (curTextChapter == null) {
                if (upContentInPlace) callBack?.upContent()
                loadContent(durChapterIndex, upContent, resetPageOffset = false)
            } else if (upContent && upContentInPlace) {
                callBack?.upContent()
            }
            loadContent(durChapterIndex.minus(1), upContent, false)
            saveRead()
            callBack?.upMenuView()
            curPageChanged()
            return true
        } else {
            return false
        }
    }

    fun skipToPage(index: Int, success: (() -> Unit)? = null) {
        durChapterPos = curTextChapter?.getReadLength(index) ?: index
        callBack?.upContent {
            success?.invoke()
        }
        curPageChanged()
        saveRead(true)
    }

    fun setPageIndex(index: Int) {
        recycleRecorders(durPageIndex, index)
        durChapterPos = curTextChapter?.getReadLength(index) ?: index
        saveRead(true)
        curPageChanged(true)
    }

    fun recycleRecorders(beforeIndex: Int, afterIndex: Int) {
        if (!AppConfig.optimizeRender) {
            return
        }
        executor.execute {
            val textChapter = curTextChapter ?: return@execute
            if (afterIndex > beforeIndex) {
                textChapter.getPage(afterIndex - 2)?.recycleRecorders()
            }
            if (afterIndex < beforeIndex) {
                textChapter.getPage(afterIndex + 3)?.recycleRecorders()
            }
        }
    }

    fun openChapter(
        index: Int,
        durChapterPos: Int = 0,
        upContent: Boolean = true,
        success: (() -> Unit)? = null
    ) {
        if (index < chapterSize) {
            clearTextChapter()
            if (upContent) callBack?.upContent()
            durChapterIndex = index
            ReadBook.durChapterPos = durChapterPos
            saveRead()
            loadContent(resetPageOffset = true) {
                success?.invoke()
            }
        }
    }

    /**
     * 当前页面变化
     */
    private fun curPageChanged(pageChanged: Boolean = false) {
        callBack?.pageChanged()
        curTextChapter?.let {
            if (BaseReadAloudService.isRun && it.isCompleted) {
                val scrollPageAnim = pageAnim() == 3
                if (scrollPageAnim && pageChanged) {
                    ReadAloud.pause(appCtx)
                } else {
                    readAloud(!BaseReadAloudService.pause)
                }
            }
        }
        upReadTime()
        preDownload()
    }

    /**
     * 朗读
     */
    fun readAloud(play: Boolean = true, startPos: Int = 0) {
        book ?: return
        val textChapter = curTextChapter ?: return
        if (textChapter.isCompleted) {
            ReadAloud.play(appCtx, play, startPos = startPos)
        }
    }

    /**
     * 当前页数
     */
    val durPageIndex: Int
        get() {
            return curTextChapter?.getPageIndexByCharIndex(durChapterPos) ?: durChapterPos
        }

    /**
     * 是否排版到了当前阅读位置
     */
    val isLayoutAvailable inline get() = durPageIndex >= 0

    val isScroll inline get() = pageAnim() == scrollPageAnim

    val contentLoadFinish get() = curTextChapter != null || msg != null

    /**
     * chapterOnDur: 0为当前页,1为下一页,-1为上一页
     */
    fun textChapter(chapterOnDur: Int = 0): TextChapter? {
        return when (chapterOnDur) {
            0 -> curTextChapter
            1 -> nextTextChapter
            -1 -> prevTextChapter
            else -> null
        }
    }

    /**
     * 加载当前章节和前后一章内容
     * @param resetPageOffset 滚动阅读是否重置滚动位置
     * @param success 当前章节加载完成回调
     */
    fun loadContent(
        resetPageOffset: Boolean,
        success: (() -> Unit)? = null
    ) {
        loadContent(durChapterIndex, resetPageOffset = resetPageOffset) {
            success?.invoke()
        }
        loadContent(durChapterIndex + 1, resetPageOffset = resetPageOffset)
        loadContent(durChapterIndex - 1, resetPageOffset = resetPageOffset)
    }

    fun loadOrUpContent(success: (() -> Unit)? = null) {
        if (curTextChapter == null) {
            loadContent(durChapterIndex) {
                success?.invoke()
            }
        } else {
            callBack?.upContent()
        }
        if (nextTextChapter == null) {
            loadContent(durChapterIndex + 1)
        }
        if (prevTextChapter == null) {
            loadContent(durChapterIndex - 1)
        }
    }

    /**
     * 加载章节内容
     * @param index 章节序号
     * @param upContent 是否更新视图
     * @param resetPageOffset 滚动阅读是否重置滚动位置
     * @param success 加载完成回调
     */
    fun loadContent(
        index: Int,
        upContent: Boolean = true,
        resetPageOffset: Boolean = false,
        success: (() -> Unit)? = null
    ) {
        Coroutine.async {
            val book = book!!
            val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, index) ?: return@async
            if (addLoading(index)) {
                BookHelp.getContent(book, chapter)?.let {
                    contentLoadFinish(
                        book,
                        chapter,
                        it,
                        upContent,
                        resetPageOffset,
                        success = success
                    )
                } ?: download(
                    downloadScope,
                    chapter,
                    resetPageOffset
                )
            }
        }.onError {
            AppLog.put("加载正文出错\n${it.localizedMessage}")
        }
    }

    suspend fun loadContentAwait(
        index: Int,
        upContent: Boolean = true,
        resetPageOffset: Boolean = false,
        success: (() -> Unit)? = null
    ) = withContext(IO) {
        if (addLoading(index)) {
            try {
                val book = book!!
                val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, index)!!
                val content = BookHelp.getContent(book, chapter) ?: downloadAwait(chapter)
                contentLoadFinishAwait(book, chapter, content, upContent, resetPageOffset)
                success?.invoke()
            } catch (e: Exception) {
                AppLog.put("加载正文出错\n${e.localizedMessage}")
            } finally {
                removeLoading(index)
            }
        }
    }

    /**
     * 下载正文
     */
    private suspend fun downloadIndex(index: Int) {
        if (index < 0) return
        if (index > chapterSize - 1) {
            upToc()
            return
        }
        val book = book ?: return
        val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, index) ?: return
        if (BookHelp.hasContent(book, chapter)) {
            downloadedChapters.add(chapter.index)
        } else {
            delay(1000)
            if (addLoading(index)) {
                download(downloadScope, chapter, false, preDownloadSemaphore)
            }
        }
    }

    /**
     * 下载正文
     */
    private fun download(
        scope: CoroutineScope,
        chapter: BookChapter,
        resetPageOffset: Boolean,
        semaphore: Semaphore? = null,
        success: (() -> Unit)? = null
    ) {
        val book = book ?: return removeLoading(chapter.index)
        val bookSource = bookSource
        if (bookSource != null) {
            CacheBook.getOrCreate(bookSource, book).download(scope, chapter, semaphore)
        } else {
            val msg = if (book.isLocal) "无内容" else "没有书源"
            contentLoadFinish(
                book,
                chapter,
                "加载正文失败\n$msg",
                resetPageOffset = resetPageOffset,
                success = success
            )
        }
    }

    private suspend fun downloadAwait(chapter: BookChapter): String {
        val book = book!!
        val bookSource = bookSource
        if (bookSource != null) {
            return CacheBook.getOrCreate(bookSource, book).downloadAwait(chapter)
        } else {
            val msg = if (book.isLocal) "无内容" else "没有书源"
            return "加载正文失败\n$msg"
        }
    }

    @Synchronized
    private fun addLoading(index: Int): Boolean {
        if (loadingChapters.contains(index)) return false
        loadingChapters.add(index)
        return true
    }

    @Synchronized
    fun removeLoading(index: Int) {
        loadingChapters.remove(index)
    }

    /**
     * 内容加载完成
     */
    @Synchronized
    fun contentLoadFinish(
        book: Book,
        chapter: BookChapter,
        content: String,
        upContent: Boolean = true,
        resetPageOffset: Boolean,
        canceled: Boolean = false,
        success: (() -> Unit)? = null
    ) {
        removeLoading(chapter.index)
        if (canceled || chapter.index !in durChapterIndex - 1..durChapterIndex + 1) {
            return
        }
        chapterLoadingJobs[chapter.index]?.cancel()
        val job = Coroutine.async(this, start = CoroutineStart.LAZY) {
            val contentProcessor = ContentProcessor.get(book.name, book.origin)
            val displayTitle = chapter.getDisplayTitle(
                contentProcessor.getTitleReplaceRules(),
                book.getUseReplaceRule(),
                replaceBook = book.toReplaceBook()
            )
            val contents = contentProcessor
                .getContent(book, chapter, content, includeTitle = false)
            ensureActive()
            val textChapter = ChapterProvider.getTextChapterAsync(
                this, book, chapter, displayTitle, contents, simulatedChapterSize
            )
            when (val offset = chapter.index - durChapterIndex) {
                0 -> curChapterLoadingLock.withLock {
                    withContext(Main) {
                        ensureActive()
                        curTextChapter = textChapter
                    }
                    callBack?.upMenuView()
                    var available = false
                    for (page in textChapter.layoutChannel) {
                        val index = page.index
                        if (!available && page.containPos(durChapterPos)) {
                            if (upContent) {
                                callBack?.upContent(offset, resetPageOffset)
                            }
                            available = true
                        }
                        if (upContent && isScroll) {
                            if (max(index - 3, 0) < durPageIndex) {
                                callBack?.upContent(offset, false)
                            }
                        }
                        callBack?.onLayoutPageCompleted(index, page)
                    }
                    applyPendingTxtRestore(textChapter, chapter.index)
                    if (upContent) callBack?.upContent(offset, !available && resetPageOffset)
                    curPageChanged()
                    callBack?.contentLoadFinish()
                }

                -1 -> prevChapterLoadingLock.withLock {
                    withContext(Main) {
                        ensureActive()
                        prevTextChapter = textChapter
                    }
                    textChapter.layoutChannel.receiveAsFlow().collect()
                    if (upContent) callBack?.upContent(offset, resetPageOffset)
                }

                1 -> nextChapterLoadingLock.withLock {
                    withContext(Main) {
                        ensureActive()
                        nextTextChapter = textChapter
                    }
                    for (page in textChapter.layoutChannel) {
                        if (page.index > 1) {
                            continue
                        }
                        if (upContent) callBack?.upContent(offset, resetPageOffset)
                    }
                }
            }

            return@async
        }.onError {
            if (it is CancellationException) {
                return@onError
            }
            AppLog.put("ChapterProvider ERROR", it)
            appCtx.toastOnUi("ChapterProvider ERROR:\n${it.stackTraceStr}")
        }.onSuccess {
            success?.invoke()
        }
        chapterLoadingJobs[chapter.index] = job
        job.start()
    }

    suspend fun contentLoadFinishAwait(
        book: Book,
        chapter: BookChapter,
        content: String,
        upContent: Boolean = true,
        resetPageOffset: Boolean
    ) {
        removeLoading(chapter.index)
        if (chapter.index !in durChapterIndex - 1..durChapterIndex + 1) {
            return
        }
        kotlin.runCatching {
            val contentProcessor = ContentProcessor.get(book.name, book.origin)
            val displayTitle = chapter.getDisplayTitle(
                contentProcessor.getTitleReplaceRules(),
                book.getUseReplaceRule(),
                replaceBook = book.toReplaceBook()
            )
            val contents = contentProcessor
                .getContent(book, chapter, content, includeTitle = false)
            val textChapter = ChapterProvider.getTextChapterAsync(
                this@ReadBook, book, chapter, displayTitle, contents, simulatedChapterSize
            )
            when (val offset = chapter.index - durChapterIndex) {
                0 -> {
                    curTextChapter?.cancelLayout()
                    withContext(Main) {
                        curTextChapter = textChapter
                    }
                    callBack?.upMenuView()
                    var available = false
                    for (page in textChapter.layoutChannel) {
                        val index = page.index
                        if (!available && page.containPos(durChapterPos)) {
                            if (upContent) {
                                callBack?.upContent(offset, resetPageOffset)
                            }
                            available = true
                        }
                        if (upContent && isScroll) {
                            if (max(index - 3, 0) < durPageIndex) {
                                callBack?.upContent(offset, false)
                            }
                        }
                        callBack?.onLayoutPageCompleted(index, page)
                    }
                    applyPendingTxtRestore(textChapter, chapter.index)
                    if (upContent) callBack?.upContent(offset, !available && resetPageOffset)
                    curPageChanged()
                    callBack?.contentLoadFinish()
                }

                -1 -> {
                    prevTextChapter?.cancelLayout()
                    withContext(Main) {
                        prevTextChapter = textChapter
                    }
                    textChapter.layoutChannel.receiveAsFlow().collect()
                    if (upContent) callBack?.upContent(offset, resetPageOffset)
                }

                1 -> {
                    nextTextChapter?.cancelLayout()
                    withContext(Main) {
                        nextTextChapter = textChapter
                    }
                    for (page in textChapter.layoutChannel) {
                        if (page.index > 1) {
                            continue
                        }
                        if (upContent) callBack?.upContent(offset, resetPageOffset)
                    }
                }
            }
        }.onFailure {
            if (it is CancellationException) {
                return@onFailure
            }
            AppLog.put("ChapterProvider ERROR", it)
            appCtx.toastOnUi("ChapterProvider ERROR:\n${it.stackTraceStr}")
        }
    }

    /**
     * 预下载时，章节已完，更新目录
     */
    @Synchronized
    fun upToc() {
        val bookSource = bookSource ?: return
        val book = book ?: return
        if (!book.canUpdate) return
        if (chapterSize - durChapterIndex - 1 >= 3) return
        if (System.currentTimeMillis() - book.lastCheckTime < 600000) return
        book.lastCheckTime = System.currentTimeMillis()
        val oldBook = book.copy()
        WebBook.getChapterList(this, bookSource, book).onSuccess(IO) { cList ->
            ensureActive()
            if (cList.size > chapterSize) {
                if (oldBook.bookUrl == book.bookUrl) {
                    appDb.bookDao.update(book)
                } else {
                    appDb.bookDao.replace(oldBook, book)
                    BookHelp.updateCacheFolder(oldBook, book)
                }
                appDb.bookChapterDao.delByBook(oldBook.bookUrl)
                appDb.bookChapterDao.insert(*cList.toTypedArray())
                onChapterListUpdated(book, false)
                nextTextChapter ?: loadContent(durChapterIndex + 1)
            }
        }
    }

    fun pageAnim(): Int {
        return book?.getPageAnim() ?: ReadBookConfig.pageAnim
    }

    fun setCharset(charset: String) {
        book?.let {
            it.charset = charset
            callBack?.loadChapterList(it)
        }
        saveRead()
    }

    fun saveRead(pageChanged: Boolean = false) {
        val book = book ?: return
        val chapterIndex = durChapterIndex
        val chapterPos = durChapterPos
        val durTime = System.currentTimeMillis()
        val isLocalTxt = book.isLocalTxt
        val pageSnippet = if (isLocalTxt) {
            val page = curTextChapter?.getPageByReadPos(chapterPos)
            val text = page?.text
            if (page == null || text.isNullOrEmpty()) {
                null
            } else {
                var start = (chapterPos - page.chapterPosition).coerceIn(0, text.length)
                if (start in 1 until text.length && Character.isLowSurrogate(text[start])) {
                    start--
                }
                var end = minOf(text.length, start + 64)
                if (end in 1 until text.length && Character.isHighSurrogate(text[end - 1])) {
                    end--
                }
                text.substring(start, end)
            }
        } else {
            null
        }
        val previousOffset = if (isLocalTxt) book.config.txtOffset ?: -1 else -1
        executor.execute {
            kotlin.runCatching {
                book.lastCheckCount = 0
                book.durChapterTime = durTime
                val chapterChanged = book.durChapterIndex != chapterIndex
                book.durChapterIndex = chapterIndex
                book.durChapterPos = chapterPos
                if (!pageChanged || chapterChanged) {
                    appDb.bookChapterDao.getChapter(book.bookUrl, chapterIndex)?.let {
                        book.durChapterTitle = it.getDisplayTitle(
                            ContentProcessor.get(book.name, book.origin).getTitleReplaceRules(),
                            book.getUseReplaceRule(),
                            replaceBook = book.toReplaceBook()
                        )
                        SourceCallBack.callBackBook(SourceCallBack.SAVE_READ, bookSource, book, it, durTime.toString())
                    }
                }
                val resolution = if (pageSnippet != null && isLocalTxt) {
                    runCatching {
                        TxtCanonicalLocator.resolve(book, pageSnippet, previousOffset)
                    }.onFailure {
                        AppLog.put("更新 TXT 标准位置失败", it)
                    }.getOrNull()
                } else {
                    null
                }
                synchronized(txtStateLock) {
                    if (pageSnippet != null) {
                        if (resolution?.offset != null) {
                            book.config.txtOffset = resolution.offset
                            book.config.txtTotalLength = resolution.snapshot.sourceMap.totalLength
                            book.config.txtNormalizeVersion = TxtLocation.NORMALIZE_VERSION
                            book.config.txtContentHash = resolution.snapshot.contentHash
                            book.config.txtStatus = "resolved"
                        } else {
                            book.config.txtStatus = "unresolved"
                        }
                    }
                    if (isLocalTxt) {
                        val storedConfig = appDb.bookDao.getBook(book.bookUrl)?.config
                        if (resolution?.offset != null) {
                            val syncState = TxtProgressSync.stateFromJson(
                                storedConfig?.txtSyncState ?: book.config.txtSyncState
                            )
                            val nextState = TxtProgressSync.markLocal(
                                syncState,
                                TxtSyncInput(
                                    contentHash = resolution.snapshot.contentHash,
                                    offset = resolution.offset,
                                    totalLength = resolution.snapshot.sourceMap.totalLength,
                                    normalizeVersion = TxtLocation.NORMALIZE_VERSION,
                                    bookKey = book.bookUrl
                                )
                            )
                            book.config.txtSyncState = TxtProgressSync.stateToJson(nextState)
                        } else if (storedConfig?.txtSyncState != null) {
                            book.config.txtSyncState = storedConfig.txtSyncState
                        }
                    }
                    book.update()
                }
                triggerTxtSync(book)
            }.onFailure {
                AppLog.put("保存书籍阅读进度信息出错\n$it", it)
            }
        }
    }

    fun discoverTxtSyncAsync(onResult: ((String?) -> Unit)? = null) {
        if (!AppConfig.txtSyncEnabled) {
            onResult?.let {
                txtSyncScope.launch(Main) { it(null) }
            }
            return
        }
        txtSyncScope.launch {
            val configured = AppConfig.txtSyncBaseUrl.orEmpty().trim()
            val preferred = if (configured.startsWith("http://") || configured.startsWith("https://")) {
                listOf(configured)
            } else {
                emptyList()
            }
            val discovered = TxtSyncDiscovery.discover(preferred)
            withContext(Main) { onResult?.invoke(discovered) }
        }
    }

    fun adoptTxtSyncService(url: String, onDone: ((Boolean) -> Unit)? = null) {
        if (!AppConfig.txtSyncEnabled) {
            onDone?.let { txtSyncScope.launch(Main) { it(false) } }
            return
        }
        txtSyncScope.launch {
            synchronized(txtStateLock) {
                if (!AppConfig.txtSyncEnabled) {
                    txtSyncScope.launch(Main) { onDone?.invoke(false) }
                    return@launch
                }
                AppConfig.rotateTxtProfile()
                AppConfig.txtSyncBaseUrl = url
                AppConfig.txtSyncToken = TxtSyncDiscovery.TOKEN
                if (AppConfig.txtSyncDeviceId.orEmpty().isBlank()) {
                    AppConfig.txtSyncDeviceId = "android"
                }
            }
            withContext(Main) { onDone?.invoke(true) }
        }
    }

    private fun triggerTxtSync(book: Book) {
        if (!book.isLocalTxt) return
        if (!AppConfig.txtSyncEnabled) return
        val baseUrl = AppConfig.txtSyncBaseUrl.orEmpty()
        val token = AppConfig.txtSyncToken.orEmpty()
        if (baseUrl.isBlank() || token.isBlank()) {
            return
        }
        val now = System.currentTimeMillis()
        val last = txtSyncLastStart[book.bookUrl] ?: 0L
        val elapsed = now - last
        if (elapsed < 15000) {
            scheduleTxtSyncRetry(book.bookUrl, 15000 - elapsed)
            return
        }
        if (!txtSyncRunning.add(book.bookUrl)) {
            scheduleTxtSyncRetry(book.bookUrl, 15000 - elapsed)
            return
        }
        txtSyncRetryJobs.remove(book.bookUrl)?.cancel()
        txtSyncLastStart[book.bookUrl] = now
        txtSyncScope.launch {
            try {
                val fresh = appDb.bookDao.getBook(book.bookUrl) ?: return@launch
                syncTxtProgress(fresh)
            } catch (e: Exception) {
                AppLog.put("同步 TXT 进度失败", e)
            } finally {
                txtSyncRunning.remove(book.bookUrl)
                val state = TxtProgressSync.stateFromJson(
                    appDb.bookDao.getBook(book.bookUrl)?.config?.txtSyncState
                )
                if (state?.dirty == true && state.lastError == null) {
                    scheduleTxtSyncRetry(book.bookUrl, 1000)
                }
            }
        }
    }

    private fun scheduleTxtSyncRetry(bookUrl: String, delayMs: Long) {
        if (txtSyncRetryJobs[bookUrl]?.isActive == true) return
        txtSyncRetryJobs[bookUrl] = txtSyncScope.launch {
            delay(delayMs.coerceAtLeast(500))
            txtSyncRetryJobs.remove(bookUrl)
            val fresh = appDb.bookDao.getBook(bookUrl) ?: return@launch
            triggerTxtSync(fresh)
        }
    }

    private fun mergeSyncOutcome(
        latestState: TxtSyncState?,
        outcomeState: TxtSyncState,
        sentLocalSeq: Int
    ): TxtSyncState {
        if (latestState == null || latestState.localSeq == sentLocalSeq) {
            return outcomeState
        }
        val baseRevision = outcomeState.baseRevision ?: latestState.baseRevision
        val baseOffset = outcomeState.baseOffset ?: latestState.baseOffset
        return latestState.copy(
            baseRevision = baseRevision,
            baseOffset = baseOffset,
            inFlight = null,
            pendingRemote = outcomeState.pendingRemote ?: latestState.pendingRemote,
            lastError = outcomeState.lastError,
            retryAt = outcomeState.retryAt,
            lastSuccessAt = outcomeState.lastSuccessAt ?: latestState.lastSuccessAt,
            dirty = baseOffset == null || latestState.localOffset != baseOffset
        )
    }

    private fun currentProfile(config: TxtSyncConfig, id: String) =
        AppConfig.txtSyncEnabled && id == AppConfig.txtProfileId && config == buildTxtSyncConfig()

    private fun guardedTransport(config: TxtSyncConfig, id: String, urlKey: String, expected: TxtSyncState) =
        object : TxtSyncTransport {
            private fun validate() {
                check(currentProfile(config, id))
                val latest = appDb.bookDao.getBook(urlKey) ?: error("Removed TXT")
                val state = TxtProgressSync.stateFromJson(latest.config.txtSyncState) ?: error("Missing TXT state")
                check(TxtProgressSync.bindProfile(state, id) == expected)
            }
            override fun get(url: String, token: String) = run {
                validate()
                TxtSyncHttpTransport.get(url, token)
            }
            override fun put(url: String, token: String, body: String) = run {
                validate()
                TxtSyncHttpTransport.put(url, token, body)
            }
        }

    fun syncTxtProgress(book: Book? = this.book): TxtSyncState? {
        val target = book ?: return null
        if (!target.isLocalTxt) return null
        if (!AppConfig.txtSyncEnabled) return null
        val baseUrl = AppConfig.txtSyncBaseUrl.orEmpty().trim()
        val token = AppConfig.txtSyncToken.orEmpty().trim()
        if (baseUrl.isEmpty() || token.isEmpty()) return null
        val state = synchronized(txtStateLock) {
            val current = appDb.bookDao.getBook(target.bookUrl) ?: target
            TxtProgressSync.stateFromJson(current.config.txtSyncState)
        } ?: return null
        val config = TxtSyncConfig(
            baseUrl = baseUrl,
            token = token,
            deviceId = AppConfig.txtSyncDeviceId.orEmpty().ifBlank { "android" }
        )
        val id = AppConfig.txtProfileId
        val bound = TxtProgressSync.bindProfile(state, id)
        val outcome = TxtProgressSync.sync(config, bound, guardedTransport(config, id, target.bookUrl, bound))
        val outcomeState = outcome.state ?: return null
        return synchronized(txtStateLock) {
            val latest = appDb.bookDao.getBook(target.bookUrl) ?: return null
            val latestState = TxtProgressSync.stateFromJson(latest.config.txtSyncState)
            if (!currentProfile(config, id) || latestState != state) return null
            val merged = mergeSyncOutcome(latestState, outcomeState, state.localSeq)
            latest.config.txtSyncState = TxtProgressSync.stateToJson(merged)
            latest.update()
            this@ReadBook.book?.takeIf { it.bookUrl == latest.bookUrl }?.let {
                it.config.txtSyncState = latest.config.txtSyncState
            }
            merged
        }
    }

    data class TxtPullResult(
        val applied: Boolean,
        val status: String,
        val error: String? = null
    )

    fun pullTxtProgress(book: Book? = this.book): TxtPullResult {
        val target = book ?: return TxtPullResult(false, "error", "no_book")
        if (!target.isLocalTxt) return TxtPullResult(false, "error", "not_txt")
        if (!AppConfig.txtSyncEnabled) return TxtPullResult(false, "error", "disabled")
        val baseUrl = AppConfig.txtSyncBaseUrl.orEmpty().trim()
        val token = AppConfig.txtSyncToken.orEmpty().trim()
        if (baseUrl.isEmpty() || token.isEmpty()) {
            return TxtPullResult(false, "error", "not_configured")
        }
        val state = synchronized(txtStateLock) {
            val current = appDb.bookDao.getBook(target.bookUrl) ?: target
            TxtProgressSync.stateFromJson(current.config.txtSyncState)
        } ?: return TxtPullResult(false, "error", "no_state")
        val config = TxtSyncConfig(
            baseUrl = baseUrl,
            token = token,
            deviceId = AppConfig.txtSyncDeviceId.orEmpty().ifBlank { "android" }
        )
        val id = AppConfig.txtProfileId
        val bound = TxtProgressSync.bindProfile(state, id)
        val outcome = TxtProgressSync.pull(config, bound, guardedTransport(config, id, target.bookUrl, bound))
        val outcomeState = outcome.state ?: return TxtPullResult(false, "error", "protocol")
        var applied = false
        var finalError = outcomeState.lastError
        synchronized(txtStateLock) {
            val latest = appDb.bookDao.getBook(target.bookUrl) ?: return TxtPullResult(false, "error", "removed")
            val latestState = TxtProgressSync.stateFromJson(latest.config.txtSyncState)
            if (!currentProfile(config, id) || latestState != state) return TxtPullResult(false, "error", "stale")
            val merged = mergeSyncOutcome(latestState, outcomeState, state.localSeq)
            finalError = merged.lastError
            latest.config.txtSyncState = TxtProgressSync.stateToJson(merged)
            val record = outcome.record
            if (record != null &&
                (outcome.status == "remote" || outcome.status == "synced") &&
                merged.baseOffset == record.offset &&
                latestState?.localSeq == state.localSeq
            ) {
                latest.config.txtOffset = record.offset
                latest.config.txtTotalLength = merged.totalLength
                latest.config.txtNormalizeVersion = merged.normalizeVersion
                latest.config.txtContentHash = merged.contentHash
                latest.config.txtStatus = "resolved"
                applied = true
            }
            latest.update()
            this@ReadBook.book?.takeIf { it.bookUrl == latest.bookUrl }?.let {
                it.config.txtOffset = latest.config.txtOffset
                it.config.txtTotalLength = latest.config.txtTotalLength
                it.config.txtNormalizeVersion = latest.config.txtNormalizeVersion
                it.config.txtContentHash = latest.config.txtContentHash
                it.config.txtStatus = latest.config.txtStatus
                it.config.txtSyncState = latest.config.txtSyncState
            }
        }
        return TxtPullResult(applied, outcome.status, finalError)
    }

    private fun resolveTxtSyncTarget(book: Book?): Book? {
        val current = book ?: this.book
        return if (current?.isLocalTxt == true) {
            appDb.bookDao.getBook(current.bookUrl) ?: current
        } else {
            appDb.bookDao.getLastReadLocalTxt()
        }
    }

    fun pullTxtProgressAsync(
        book: Book? = this.book,
        onConflict: ((Book, TxtSyncState) -> Unit)? = null
    ) {
        txtSyncScope.launch {
            try {
                val target = resolveTxtSyncTarget(book)
                if (target == null) {
                    withContext(Main) { appCtx.toastOnUi(R.string.txt_sync_no_book) }
                    return@launch
                }
                if (AppConfig.txtSyncBaseUrl.orEmpty().isBlank() ||
                    AppConfig.txtSyncToken.orEmpty().isBlank()
                ) {
                    withContext(Main) { appCtx.toastOnUi(R.string.txt_sync_not_configured) }
                    return@launch
                }
                val conflict = pendingTxtConflict(target)
                if (conflict != null) {
                    withContext(Main) {
                        if (onConflict != null) {
                            onConflict(target, conflict)
                        } else {
                            appCtx.toastOnUi(R.string.txt_sync_pull_conflict)
                        }
                    }
                    return@launch
                }
                val result = pullTxtProgress(target)
                if (result.applied && this@ReadBook.book?.bookUrl == target.bookUrl) {
                    val current = appDb.bookDao.getBook(target.bookUrl)
                    if (current != null) {
                        prepareTxtRestore(current)
                        if (callBack != null) {
                            withContext(Main) {
                                clearTextChapter()
                                callBack?.upContent()
                                loadContent(resetPageOffset = true)
                            }
                        }
                    }
                }
                val messageRes = when {
                    result.applied || result.status == "remote" || result.status == "synced" ->
                        R.string.txt_sync_pull_done
                    result.status == "conflict" -> R.string.txt_sync_pull_conflict
                    result.status == "auth_error" -> R.string.txt_sync_pull_auth
                    result.status == "retry" || result.error == "network" ->
                        R.string.txt_sync_pull_network
                    result.status == "clean" -> R.string.txt_sync_pull_latest
                    result.error == "not_configured" -> R.string.txt_sync_not_configured
                    else -> R.string.txt_sync_pull_error
                }
                withContext(Main) { appCtx.toastOnUi(messageRes) }
            } catch (e: Exception) {
                AppLog.put("拉取 TXT 进度失败", e)
                withContext(Main) { appCtx.toastOnUi(R.string.txt_sync_pull_error) }
            }
        }
    }

    data class TxtPullPreview(
        val kind: String,
        val localOffset: Int,
        val remoteOffset: Int?,
        val remote: TxtSyncRecord? = null,
        val error: String? = null,
        val expected: TxtSyncState? = null,
        val profile: String? = null,
        val urlKey: String? = null
    )

    fun checkTxtProgressForBook(book: Book, onResult: (TxtPullPreview) -> Unit) {
        txtSyncScope.launch {
            val preview = checkTxtProgressForBookSync(book)
            withContext(Main) { onResult(preview) }
        }
    }

    private fun checkTxtProgressForBookSync(book: Book): TxtPullPreview {
        if (!AppConfig.txtSyncEnabled) return TxtPullPreview("disabled", 0, null)
        if (!book.isLocalTxt) return TxtPullPreview("not_txt", 0, null)
        val config = buildTxtSyncConfig()
            ?: return TxtPullPreview("not_configured", 0, null)
        val state = synchronized(txtStateLock) {
            TxtProgressSync.stateFromJson(
                appDb.bookDao.getBook(book.bookUrl)?.config?.txtSyncState
            )
        } ?: return TxtPullPreview("no_state", 0, null)
        val id = AppConfig.txtProfileId
        val cloud = TxtProgressSync.check(config, state)
        if (!currentProfile(config, id)) return TxtPullPreview("error", state.localOffset, null)
        return when (cloud.status) {
            "not_uploaded" -> TxtPullPreview("not_uploaded", state.localOffset, null)
            "remote" -> {
                val remote = cloud.record
                if (remote == null) {
                    TxtPullPreview("error", state.localOffset, null, null, "protocol")
                } else {
                    val kind =
                        if (state.localOffset == remote.offset) "same" else "remote"
                    TxtPullPreview(kind, state.localOffset, remote.offset, remote,
                        expected = state, profile = id, urlKey = book.bookUrl)
                }
            }
            "auth_error" -> TxtPullPreview("auth_error", state.localOffset, null, null, "auth")
            "retry" -> TxtPullPreview("retry", state.localOffset, null, null, "network")
            else -> TxtPullPreview("error", state.localOffset, null, null, cloud.status)
        }
    }

    fun applyRemoteTxtProgressForBook(book: Book, preview: TxtPullPreview, onDone: ((Boolean) -> Unit)? = null) {
        txtSyncScope.launch {
            var ok = false
            try {
                if (AppConfig.txtSyncEnabled && book.isLocalTxt) {
                    val config = buildTxtSyncConfig()
                    val remote = preview.remote
                    val state = preview.expected
                    val id = preview.profile
                    if (config != null && remote != null && state != null && id != null &&
                        preview.urlKey == book.bookUrl && currentProfile(config, id) &&
                        TxtProgressSync.check(config, state).record == remote && currentProfile(config, id)) {
                        ok = applyRemoteProgress(book.bookUrl, remote, state, id) != null
                    }
                    if (ok && this@ReadBook.book?.bookUrl == book.bookUrl) {
                        appDb.bookDao.getBook(book.bookUrl)?.let { prepareTxtRestore(it) }
                    }
                }
            } catch (e: Exception) {
                AppLog.put("应用本书 TXT 进度失败", e)
            }
            withContext(Main) { onDone?.invoke(ok) }
        }
    }

    data class TxtSyncDiff(
        val bookUrl: String,
        val bookName: String,
        val localOffset: Int,
        val remoteOffset: Int?,
        val totalLength: Int,
        val kind: String
    )

    data class TxtSyncReport(
        val checked: Int,
        val same: Int,
        val applied: Int,
        val uploaded: Int,
        val conflicts: Int,
        val failed: Int,
        val authFailed: Boolean,
        val error: String?,
        val diffs: List<TxtSyncDiff>,
        val appliedUrls: List<String> = emptyList()
    )

    private fun buildTxtSyncConfig(): TxtSyncConfig? {
        val baseUrl = AppConfig.txtSyncBaseUrl.orEmpty().trim()
        val token = AppConfig.txtSyncToken.orEmpty().trim()
        if (baseUrl.isEmpty() || token.isEmpty()) return null
        return TxtSyncConfig(
            baseUrl = baseUrl,
            token = token,
            deviceId = AppConfig.txtSyncDeviceId.orEmpty().ifBlank { "android" }
        )
    }

    fun syncAllTxtBooksAsync(mode: String, onResult: (TxtSyncReport) -> Unit) {
        txtSyncScope.launch {
            val report = try {
                syncAllTxtBooksInternal(mode)
            } catch (e: Exception) {
                AppLog.put("TXT 批量同步失败", e)
                TxtSyncReport(0, 0, 0, 0, 0, 1, false, "exception", emptyList())
            }
            if (report.appliedUrls.isNotEmpty()) {
                val memUrl = this@ReadBook.book?.bookUrl
                if (memUrl != null && memUrl in report.appliedUrls) {
                    appDb.bookDao.getBook(memUrl)?.let { prepareTxtRestore(it) }
                }
            }
            withContext(Main) { onResult(report) }
        }
    }

    private fun syncAllTxtBooksInternal(mode: String): TxtSyncReport {
        require(mode == "sync" || mode == "check")
        val id = AppConfig.txtProfileId
        if (!AppConfig.txtSyncEnabled) {
            return TxtSyncReport(0, 0, 0, 0, 0, 0, false, "disabled", emptyList())
        }
        val config = buildTxtSyncConfig()
            ?: return TxtSyncReport(0, 0, 0, 0, 0, 0, false, "not_configured", emptyList())
        val books = appDb.bookDao.getAllLocalTxt()
        val diffs = mutableListOf<TxtSyncDiff>()
        val appliedUrls = mutableListOf<String>()
        var checked = 0
        var same = 0
        var applied = 0
        var uploaded = 0
        var conflicts = 0
        var failed = 0
        var authFailed = false
        for (book in books) {
            if (!currentProfile(config, id)) break
            val fresh = appDb.bookDao.getBook(book.bookUrl) ?: continue
            val original = TxtProgressSync.stateFromJson(fresh.config.txtSyncState) ?: continue
            val state = TxtProgressSync.bindProfile(original, id)
            if (state.contentHash.isBlank()) continue
            checked++
            val cloud = TxtProgressSync.check(config, state)
            if (!currentProfile(config, id)) { failed++; break }
            if (TxtProgressSync.stateFromJson(appDb.bookDao.getBook(book.bookUrl)?.config?.txtSyncState) != original) {
                failed++
                continue
            }
            when (cloud.status) {
                "auth_error" -> {
                    failed++
                    authFailed = true
                    break
                }
                "retry", "error" -> failed++
                "not_uploaded" -> {
                    diffs.add(
                        TxtSyncDiff(
                            fresh.bookUrl,
                            fresh.name,
                            state.localOffset,
                            null,
                            state.totalLength,
                            "local_only"
                        )
                    )
                    if (mode == "sync") {
                        resetTxtSyncBaseForUpload(fresh.bookUrl)
                        val after = syncTxtProgress(fresh)
                        when {
                            after != null && !after.dirty -> uploaded++
                            after?.pendingRemote != null -> conflicts++
                            else -> failed++
                        }
                    }
                }
                "remote" -> {
                    val remote = cloud.record
                    if (remote == null) {
                        failed++
                        continue
                    }
                    if (remote.totalLength != state.totalLength || remote.offset !in 0..state.totalLength) {
                        failed++
                        continue
                    }
                    val total = state.totalLength
                    if (state.localOffset == remote.offset) {
                        same++
                        if (mode != "check" && state.baseRevision != remote.revision) {
                            pullTxtProgress(fresh)
                        }
                        continue
                    }
                    val localChanged = state.dirty || state.baseRevision == null
                    val remoteSameAsBase =
                        state.baseRevision != null && state.baseRevision == remote.revision && state.baseOffset == remote.offset
                    when {
                        !localChanged -> {
                            diffs.add(
                                TxtSyncDiff(
                                    fresh.bookUrl, fresh.name, state.localOffset,
                                    remote.offset, total, "different"
                                )
                            )
                            if (mode == "sync" && remote.revision > (state.baseRevision ?: 0)) {
                                if (applyRemoteProgress(fresh.bookUrl, remote, original, id) != null) {
                                    applied++
                                    appliedUrls.add(fresh.bookUrl)
                                } else {
                                    failed++
                                }
                            }
                        }
                        remoteSameAsBase -> {
                            diffs.add(
                                TxtSyncDiff(
                                    fresh.bookUrl, fresh.name, state.localOffset,
                                    remote.offset, total, "local_newer"
                                )
                            )
                            when (mode) {
                                "sync" -> {
                                    val after = syncTxtProgress(fresh)
                                    when {
                                        after != null && !after.dirty -> uploaded++
                                        after?.pendingRemote != null -> conflicts++
                                        else -> failed++
                                    }
                                }
                            }
                        }
                        else -> {
                            diffs.add(
                                TxtSyncDiff(
                                    fresh.bookUrl, fresh.name, state.localOffset,
                                    remote.offset, total, "conflict"
                                )
                            )
                            conflicts++
                            if (mode == "sync") stageTxtConflict(fresh, remote, original, id)
                        }
                    }
                }
                else -> failed++
            }
        }
        return TxtSyncReport(
            checked, same, applied, uploaded, conflicts, failed, authFailed,
            if (checked == 0 && books.isNotEmpty()) "no_state" else null, diffs, appliedUrls
        )
    }

    private fun resetTxtSyncBaseForUpload(bookUrl: String) {
        synchronized(txtStateLock) {
            val latest = appDb.bookDao.getBook(bookUrl) ?: return
            val state = TxtProgressSync.stateFromJson(latest.config.txtSyncState) ?: return
            val reset = state.copy(
                baseRevision = null,
                baseOffset = null,
                inFlight = null,
                pendingRemote = null,
                dirty = true,
                lastError = null,
                retryAt = null
            )
            latest.config.txtSyncState = TxtProgressSync.stateToJson(reset)
            latest.update()
            this@ReadBook.book?.takeIf { it.bookUrl == latest.bookUrl }?.let {
                it.config.txtSyncState = latest.config.txtSyncState
            }
        }
    }

    private fun applyRemoteProgress(bookUrl: String, remote: TxtSyncRecord, expected: TxtSyncState, id: String): Book? {
        var updated: Book? = null
        synchronized(txtStateLock) {
            val latest = appDb.bookDao.getBook(bookUrl) ?: return@synchronized
            val state = TxtProgressSync.stateFromJson(latest.config.txtSyncState)
                ?: return@synchronized
            if (!AppConfig.txtSyncEnabled || AppConfig.txtProfileId != id || state != expected ||
                remote.totalLength != state.totalLength || remote.offset !in 0..state.totalLength) return@synchronized
            val merged = state.copy(
                profileId = id,
                localOffset = remote.offset,
                totalLength = if (remote.totalLength > 0) remote.totalLength else state.totalLength,
                baseRevision = remote.revision,
                baseOffset = remote.offset,
                dirty = false,
                pendingRemote = null,
                inFlight = null,
                lastError = null,
                retryAt = null,
                lastSuccessAt = System.currentTimeMillis()
            )
            latest.config.txtSyncState = TxtProgressSync.stateToJson(merged)
            latest.config.txtOffset = remote.offset
            latest.config.txtTotalLength = merged.totalLength
            latest.config.txtNormalizeVersion = merged.normalizeVersion
            latest.config.txtContentHash = merged.contentHash
            latest.config.txtStatus = "resolved"
            latest.update()
            this@ReadBook.book?.takeIf { it.bookUrl == latest.bookUrl }?.let {
                it.config.txtOffset = latest.config.txtOffset
                it.config.txtTotalLength = latest.config.txtTotalLength
                it.config.txtNormalizeVersion = latest.config.txtNormalizeVersion
                it.config.txtContentHash = latest.config.txtContentHash
                it.config.txtStatus = latest.config.txtStatus
                it.config.txtSyncState = latest.config.txtSyncState
            }
            updated = latest
        }
        return updated
    }

    private fun stageTxtConflict(book: Book, remote: TxtSyncRecord, expected: TxtSyncState, id: String) {
        synchronized(txtStateLock) {
            val latest = appDb.bookDao.getBook(book.bookUrl) ?: return
            val state = TxtProgressSync.stateFromJson(latest.config.txtSyncState) ?: return
            if (!AppConfig.txtSyncEnabled || AppConfig.txtProfileId != id || state != expected) return
            if (state.localOffset == remote.offset) return
            val staged = TxtProgressSync.bindProfile(state, id).copy(
                pendingRemote = TxtSyncPendingRemote(remote, state.localOffset),
                lastError = "conflict"
            )
            latest.config.txtSyncState = TxtProgressSync.stateToJson(staged)
            latest.update()
            this@ReadBook.book?.takeIf { it.bookUrl == latest.bookUrl }?.let {
                it.config.txtSyncState = latest.config.txtSyncState
            }
        }
    }

    fun pendingTxtConflict(book: Book? = this.book): TxtSyncState? {
        val target = book ?: return null
        if (!target.isLocalTxt) return null
        val json = synchronized(txtStateLock) {
            appDb.bookDao.getBook(target.bookUrl)?.config?.txtSyncState
        } ?: target.config.txtSyncState
        return TxtProgressSync.stateFromJson(json)?.takeIf { it.profileId == AppConfig.txtProfileId && it.pendingRemote != null }
    }

    fun resolveTxtConflictAsync(choice: String, book: Book? = this.book) {
        val target = book ?: resolveTxtSyncTarget(null) ?: return
        txtSyncScope.launch {
            try {
                val appliedRemote = resolveTxtConflict(choice, target)
                if (appliedRemote && this@ReadBook.book?.bookUrl == target.bookUrl) {
                    val current = appDb.bookDao.getBook(target.bookUrl)
                    if (current != null) {
                        prepareTxtRestore(current)
                        if (callBack != null) {
                            withContext(Main) {
                                clearTextChapter()
                                callBack?.upContent()
                                loadContent(resetPageOffset = true)
                            }
                        }
                    }
                }
                val messageRes = if (pendingTxtConflict(target) != null) {
                    R.string.txt_sync_pull_error
                } else if (choice == "remote") {
                    R.string.txt_sync_conflict_remote_done
                } else {
                    R.string.txt_sync_conflict_local_done
                }
                withContext(Main) { appCtx.toastOnUi(messageRes) }
            } catch (e: Exception) {
                AppLog.put("解决 TXT 同步冲突失败", e)
                withContext(Main) { appCtx.toastOnUi(R.string.txt_sync_pull_error) }
            }
        }
    }

    fun resolveTxtConflict(choice: String, book: Book? = this.book): Boolean {
        val target = book ?: return false
        if (!target.isLocalTxt) return false
        var appliedRemote = false
        var shouldSync = false
        synchronized(txtStateLock) {
            val latest = appDb.bookDao.getBook(target.bookUrl) ?: target
            val state = TxtProgressSync.stateFromJson(latest.config.txtSyncState) ?: return false
            if (!AppConfig.txtSyncEnabled || state.profileId != AppConfig.txtProfileId) return false
            val pending = state.pendingRemote ?: return false
            val resolved = TxtProgressSync.resolveConflict(state, choice) ?: return false
            val finalState = if (choice == "remote") {
                resolved.copy(totalLength = pending.record.totalLength)
            } else {
                resolved
            }
            latest.config.txtSyncState = TxtProgressSync.stateToJson(finalState)
            if (choice == "remote") {
                latest.config.txtOffset = pending.record.offset
                latest.config.txtTotalLength = pending.record.totalLength
                latest.config.txtNormalizeVersion = finalState.normalizeVersion
                latest.config.txtContentHash = finalState.contentHash
                latest.config.txtStatus = "resolved"
                appliedRemote = true
            } else {
                shouldSync = finalState.dirty
            }
            latest.update()
            this@ReadBook.book?.takeIf { it.bookUrl == latest.bookUrl }?.let {
                it.config.txtOffset = latest.config.txtOffset
                it.config.txtTotalLength = latest.config.txtTotalLength
                it.config.txtNormalizeVersion = latest.config.txtNormalizeVersion
                it.config.txtContentHash = latest.config.txtContentHash
                it.config.txtStatus = latest.config.txtStatus
                it.config.txtSyncState = latest.config.txtSyncState
            }
        }
        if (shouldSync) {
            txtSyncScope.launch {
                try {
                    syncTxtProgress(target)
                } catch (e: Exception) {
                    AppLog.put("同步 TXT 进度失败", e)
                }
            }
        }
        return appliedRemote
    }

    /**
     * 预下载
     */
    private fun preDownload() {
        if (book?.isLocal == true) return
        executor.execute {
            if (AppConfig.preDownloadNum < 2) {
                upToc()
                return@execute
            }
            preDownloadTask?.cancel()
            preDownloadTask = launch(IO) {
                //预下载
                launch {
                    val maxChapterIndex =
                        min(durChapterIndex + AppConfig.preDownloadNum, chapterSize)
                    for (i in durChapterIndex.plus(2)..maxChapterIndex) {
                        if (downloadedChapters.contains(i)) continue
                        if ((downloadFailChapters[i] ?: 0) >= 3) continue
                        downloadIndex(i)
                    }
                }
                launch {
                    val minChapterIndex = durChapterIndex - min(5, AppConfig.preDownloadNum)
                    for (i in durChapterIndex.minus(2) downTo minChapterIndex) {
                        if (downloadedChapters.contains(i)) continue
                        if ((downloadFailChapters[i] ?: 0) >= 3) continue
                        downloadIndex(i)
                    }
                }
            }
        }
    }

    fun cancelPreDownloadTask() {
        if (contentLoadFinish) {
            preDownloadTask?.cancel()
            downloadScope.coroutineContext.cancelChildren()
        }
    }

    fun onChapterListUpdated(newBook: Book, loadContent: Boolean = true) {
        if (newBook.isSameNameAuthor(book)) {
            book = newBook
            chapterSize = newBook.totalChapterNum
            simulatedChapterSize = newBook.simulatedTotalChapterNum()
            if (simulatedChapterSize > 0 && durChapterIndex > simulatedChapterSize - 1) {
                durChapterIndex = simulatedChapterSize - 1
            }
            callBack?.upMenuView()
            if (callBack == null) {
                clearTextChapter()
            } else if (loadContent) {
                loadContent(true)
            }
        }
    }

    private fun clearExpiredChapterLoadingJob(clearAll: Boolean = false) {
        val iterator = chapterLoadingJobs.iterator()
        while (iterator.hasNext()) {
            val (index, job) = iterator.next()
            if (clearAll || index !in durChapterIndex - 1..durChapterIndex + 1) {
                job.cancel()
                iterator.remove()
            }
        }
    }

    /**
     * 注册回调
     */
    fun register(cb: CallBack) {
        callBack?.notifyBookChanged()
        callBack = cb
    }

    /**
     * 取消注册回调
     */
    fun unregister(cb: CallBack) {
        if (callBack === cb) {
            callBack = null
        }
        releaseAndCancel()
    }

    private fun releaseAndCancel() {
        msg = null
        preDownloadTask?.cancel()
        downloadScope.coroutineContext.cancelChildren()
        coroutineContext.cancelChildren()
        ImageProvider.clear()
        clearExpiredChapterLoadingJob(true)
        if (!CacheBookService.isRun) {
            CacheBook.close()
        }
    }

    interface CallBack : LayoutProgressListener {
        fun upMenuView()

        fun loadChapterList(book: Book)

        fun upContent(
            relativePosition: Int = 0,
            resetPageOffset: Boolean = true,
            success: (() -> Unit)? = null
        )

        suspend fun upContentAwait(
            relativePosition: Int = 0,
            resetPageOffset: Boolean = true,
            success: (() -> Unit)? = null
        )

        fun pageChanged()

        fun contentLoadFinish()

        fun upPageAnim(upRecorder: Boolean = false)

        fun notifyBookChanged()

        fun sureNewProgress(progress: BookProgress)

        fun cancelSelect()
    }

}

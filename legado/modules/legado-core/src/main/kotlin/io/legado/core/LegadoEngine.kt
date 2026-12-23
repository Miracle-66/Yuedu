package io.legado.core

import io.legado.core.data.entities.Book
import io.legado.core.data.entities.BookChapter
import io.legado.core.data.entities.BookSource
import io.legado.core.data.entities.SearchBook
import io.legado.core.model.webBook.WebBook
import io.legado.core.model.analyzeRule.AnalyzeUrl
import io.legado.core.model.analyzeRule.RuleData
import io.legado.core.utils.GSON
import io.legado.core.utils.fromJsonArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Legado 书源引擎核心入口
 *
 * 纯 Kotlin/JVM 实现，可在 Windows 和 Android 上使用。
 * 提供搜索、获取书籍信息、获取目录、获取正文等核心能力。
 *
 * 用法:
 * ```kotlin
 * val engine = LegadoEngine()
 * val sources = engine.loadSources(jsonString)
 * val results = engine.search(sources.first(), "诡秘之主")
 * ```
 */
class LegadoEngine {

    /**
     * 从 JSON 字符串加载书源列表
     *
     * @param json 书源 JSON 字符串（数组格式）
     * @return 解析后的书源列表
     */
    fun loadSources(json: String): List<BookSource> {
        return GSON.fromJsonArray<BookSource>(json).getOrNull() ?: emptyList()
    }

    /**
     * 从 JSON 字符串加载单个书源
     */
    fun loadSource(json: String): BookSource? {
        return try {
            GSON.fromJson(json, BookSource::class.java)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 使用指定书源搜索书籍
     *
     * @param source 书源
     * @param key 搜索关键词
     * @param page 页码，默认第1页
     * @return 搜索结果列表
     */
    suspend fun search(
        source: BookSource,
        key: String,
        page: Int = 1
    ): List<SearchBook> {
        return WebBook.searchBookAwait(source, key, page)
    }

    /**
     * 获取书籍详细信息
     *
     * @param source 书源
     * @param book 书籍（至少需要包含 bookUrl）
     * @return 填充了详细信息的书籍对象
     */
    suspend fun getBookInfo(
        source: BookSource,
        book: Book
    ): Book {
        return WebBook.getBookInfoAwait(source, book)
    }

    /**
     * 获取书籍目录
     *
     * @param source 书源
     * @param book 书籍
     * @return 章节列表
     */
    suspend fun getChapterList(
        source: BookSource,
        book: Book
    ): List<BookChapter> {
        return WebBook.getChapterListAwait(source, book).getOrThrow()
    }

    /**
     * 获取章节正文内容
     *
     * @param source 书源
     * @param book 书籍
     * @param chapter 章节
     * @param nextChapterUrl 下一章节URL（用于正文分页，可选）
     * @return 正文文本
     */
    suspend fun getContent(
        source: BookSource,
        book: Book,
        chapter: BookChapter,
        nextChapterUrl: String? = null
    ): String {
        val content = WebBook.getContentAwait(
            bookSource = source,
            book = book,
            bookChapter = chapter,
            nextChapterUrl = nextChapterUrl
        )
        return content
    }

    /**
     * 多源并发搜索
     *
     * @param sources 书源列表
     * @param key 搜索关键词
     * @param maxConcurrency 最大并发数，默认5
     * @return 搜索结果流，每个书源的结果会逐步发射
     */
    fun searchAll(
        sources: List<BookSource>,
        key: String,
        maxConcurrency: Int = 5
    ): Flow<SearchBook> = channelFlow {
        val semaphore = Semaphore(maxConcurrency)
        val enabledSources = sources.filter { it.enabled }

        enabledSources.forEach { source ->
            launch(Dispatchers.IO) {
                semaphore.withPermit {
                    try {
                        val results = WebBook.searchBookAwait(source, key, 1)
                        results.forEach { send(it) }
                    } catch (e: Exception) {
                        // 单个书源失败不影响其他书源
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * 将 SearchBook 转换为 Book 对象（用于获取详情和目录）
     */
    fun searchBookToBook(searchBook: SearchBook): Book {
        return searchBook.toBook()
    }

    companion object {
        /** 全局单例 */
        val instance by lazy { LegadoEngine() }
    }
}

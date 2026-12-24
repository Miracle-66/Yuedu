package io.legado.app.model.localBook

import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.help.book.isLocalTxt
import io.legado.core.txt.TxtLocation

object TxtCanonicalLocator {

    data class Snapshot(
        val canonicalText: String,
        val sourceMap: TxtLocation.TxtSourceMap,
        val contentHash: String
    )

    data class Resolution(
        val snapshot: Snapshot,
        val offset: Int?
    )

    data class ChapterTarget(
        val chapterIndex: Int,
        val snippet: String
    )

    private data class CacheEntry(
        val key: String,
        val snapshot: Snapshot
    )

    private var cache: CacheEntry? = null

    private fun cacheKey(book: Book): String {
        val modified = runCatching {
            LocalBook.getLastModified(book).getOrNull()
        }.getOrNull() ?: 0L
        return "${book.bookUrl}|${book.charset ?: ""}|$modified"
    }

    @Synchronized
    fun getSnapshot(book: Book): Snapshot? {
        if (!book.isLocalTxt) return null
        val key = cacheKey(book)
        cache?.let {
            if (it.key == key) return it.snapshot
        }
        val bytes = runCatching {
            LocalBook.getBookInputStream(book).use { it.readBytes() }
        }.getOrNull() ?: return null
        val rawText = TxtLocation.strictDecode(bytes, book.fileCharset()) ?: return null
        val snapshot = Snapshot(
            canonicalText = TxtLocation.normalizeV1(rawText),
            sourceMap = TxtLocation.buildTxtSourceMap(rawText),
            contentHash = TxtLocation.contentHashV1(rawText)
        )
        cache = CacheEntry(key, snapshot)
        return snapshot
    }

    @Synchronized
    fun resolve(book: Book, pageSnippet: String, hint: Int = -1): Resolution? {
        val snapshot = getSnapshot(book) ?: return null
        val needle = TxtLocation.normalizeV1(pageSnippet)
        val offset = if (needle.length < 6) {
            null
        } else {
            TxtLocation.locateNormalizedSnippet(
                snapshot.canonicalText,
                needle,
                hint = hint
            )
        }
        return Resolution(snapshot, offset)
    }

    @Synchronized
    fun clear() {
        cache = null
    }

    fun findChapterForOffset(book: Book, canonicalOffset: Int): ChapterTarget? {
        val snapshot = getSnapshot(book) ?: return null
        if (canonicalOffset !in 0 until snapshot.sourceMap.totalLength) {
            return null
        }
        val snippets = buildRestoreSnippets(snapshot.canonicalText, canonicalOffset)
        if (snippets.isEmpty()) return null
        val chapters = appDb.bookChapterDao.getChapterList(book.bookUrl)
            .sortedBy { it.index }
        if (chapters.isEmpty()) return null
        val currentIndex = book.durChapterIndex
        for (snippet in snippets) {
            findChapterForSnippet(book, chapters, currentIndex, snippet)?.let {
                return it
            }
        }
        return null
    }

    private fun findChapterForSnippet(
        book: Book,
        chapters: List<BookChapter>,
        currentIndex: Int,
        snippet: String
    ): ChapterTarget? {
        chapters.firstOrNull { it.index == currentIndex }?.let { chapter ->
            if (chapterMatches(book, chapter, snippet)) {
                return ChapterTarget(chapter.index, snippet)
            }
        }
        val matched = mutableListOf<Int>()
        for (chapter in chapters) {
            if (chapter.index == currentIndex) continue
            if (chapterMatches(book, chapter, snippet)) {
                matched.add(chapter.index)
            }
        }
        return if (matched.size == 1) {
            ChapterTarget(matched[0], snippet)
        } else {
            null
        }
    }

    private fun chapterMatches(
        book: Book,
        chapter: BookChapter,
        snippet: String
    ): Boolean {
        val content = runCatching {
            TextFile.getContent(book, chapter)
        }.getOrNull() ?: return false
        val normalized = TxtLocation.normalizeV1(content)
        if (TxtLocation.locateNormalizedSnippet(normalized, snippet) != null) {
            return true
        }
        val withTitle = TxtLocation.normalizeV1(chapter.title) + normalized
        return TxtLocation.locateNormalizedSnippet(withTitle, snippet) != null
    }

    private fun buildRestoreSnippets(canonicalText: String, offset: Int): List<String> {
        if (canonicalText.isEmpty()) return emptyList()
        val starts = listOf(offset - 8, offset, offset - 24, offset - 16)
        val snippets = mutableListOf<String>()
        for (rawStart in starts) {
            var start = rawStart.coerceIn(0, (canonicalText.length - 6).coerceAtLeast(0))
            if (start in 1 until canonicalText.length &&
                Character.isLowSurrogate(canonicalText[start])
            ) {
                start--
            }
            var end = minOf(canonicalText.length, start + 24)
            if (end in 1 until canonicalText.length &&
                Character.isHighSurrogate(canonicalText[end - 1])
            ) {
                end--
            }
            if (end - start < 6) continue
            val snippet = canonicalText.substring(start, end)
            if (snippet !in snippets) snippets.add(snippet)
        }
        return snippets
    }
}

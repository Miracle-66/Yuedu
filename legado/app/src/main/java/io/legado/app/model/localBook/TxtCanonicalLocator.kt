package io.legado.app.model.localBook

import io.legado.app.data.entities.Book
import io.legado.app.help.book.isLocalTxt
import io.legado.core.txt.TxtLocation

object TxtCanonicalLocator {

    data class Snapshot(
        val canonicalText: String,
        val sourceMap: TxtLocation.TxtSourceMap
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
        val rawText = String(bytes, book.fileCharset())
        val snapshot = Snapshot(
            canonicalText = TxtLocation.normalizeV1(rawText),
            sourceMap = TxtLocation.buildTxtSourceMap(rawText)
        )
        cache = CacheEntry(key, snapshot)
        return snapshot
    }

    @Synchronized
    fun resolveOffset(book: Book, pageSnippet: String): Int? {
        val snapshot = getSnapshot(book) ?: return null
        val needle = TxtLocation.normalizeV1(pageSnippet)
        if (needle.length < 6) return null
        return TxtLocation.locateNormalizedSnippet(
            snapshot.canonicalText,
            needle
        )
    }
}

package io.legado.core.help

import java.io.File
import java.util.concurrent.ConcurrentHashMap

object RuleBigDataHelp {

    private val bookVariables = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    private val chapterVariables = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    private val rssVariables = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()

    suspend fun clearInvalid() {
        bookVariables.clear()
        chapterVariables.clear()
        rssVariables.clear()
    }

    fun putBookVariable(bookUrl: String, key: String, value: String?) {
        val map = bookVariables.computeIfAbsent(bookUrl) { ConcurrentHashMap() }
        if (value == null) {
            map.remove(key)
        } else {
            map[key] = value
        }
    }

    fun getBookVariable(bookUrl: String, key: String?): String? {
        key ?: return null
        return bookVariables[bookUrl]?.get(key)
    }

    fun hasBookVariable(bookUrl: String, key: String): Boolean {
        return bookVariables[bookUrl]?.containsKey(key) == true
    }

    fun putChapterVariable(bookUrl: String, chapterUrl: String, key: String, value: String?) {
        val subKey = "$bookUrl@@$chapterUrl"
        val map = chapterVariables.computeIfAbsent(subKey) { ConcurrentHashMap() }
        if (value == null) {
            map.remove(key)
        } else {
            map[key] = value
        }
    }

    fun getChapterVariable(bookUrl: String, chapterUrl: String, key: String): String? {
        val subKey = "$bookUrl@@$chapterUrl"
        return chapterVariables[subKey]?.get(key)
    }

    fun getDanmakuFile(bookUrl: String, chapterUrl: String): File? {
        return null
    }

    fun putRssVariable(origin: String, link: String, key: String, value: String?) {
        val subKey = "$origin@@$link"
        val map = rssVariables.computeIfAbsent(subKey) { ConcurrentHashMap() }
        if (value == null) {
            map.remove(key)
        } else {
            map[key] = value
        }
    }

    fun getRssVariable(origin: String, link: String, key: String): String? {
        val subKey = "$origin@@$link"
        return rssVariables[subKey]?.get(key)
    }
}

package io.legado.core.help

import io.legado.core.model.analyzeRule.QueryTTF
import java.util.concurrent.ConcurrentHashMap

private val queryTTFMap = ConcurrentHashMap<String, QueryTTF>()
private val memoryCache = ConcurrentHashMap<String, CacheItem>()

private data class CacheItem(
    val value: Any,
    val deadline: Long = 0L
) {
    fun isExpired(): Boolean = deadline != 0L && deadline < System.currentTimeMillis()
}

object AppCacheManager {
    fun put(key: String, queryTTF: QueryTTF) {
        queryTTFMap[key] = queryTTF
    }

    fun getQueryTTF(key: String): QueryTTF? {
        return queryTTFMap[key]
    }

    fun clearSourceVariables() {
        memoryCache.keys.removeIf {
            it.startsWith("v_") || it.startsWith("userInfo_") || it.startsWith("loginHeader_") || it.startsWith("sourceVariable_")
        }
    }
}

@Suppress("unused")
object CacheManager {

    @JvmOverloads
    fun put(key: String, value: Any, saveTime: Int = 0) {
        val deadline = if (saveTime == 0) 0L else System.currentTimeMillis() + saveTime * 1000L
        memoryCache[key] = CacheItem(value, deadline)
    }

    fun putMemory(key: String, value: Any) {
        put(key, value, 0)
    }

    fun getFromMemory(key: String): Any? {
        val item = memoryCache[key] ?: return null
        if (item.isExpired()) {
            memoryCache.remove(key)
            return null
        }
        return item.value
    }

    fun deleteMemory(key: String) {
        memoryCache.remove(key)
    }

    fun get(key: String): String? {
        val item = memoryCache[key] ?: return null
        if (item.isExpired()) {
            memoryCache.remove(key)
            return null
        }
        return item.value.toString()
    }

    fun get(key: String, onlyDisk: Boolean): String? {
        return get(key)
    }

    fun getInt(key: String): Int? = get(key)?.toIntOrNull()
    fun getLong(key: String): Long? = get(key)?.toLongOrNull()
    fun getDouble(key: String): Double? = get(key)?.toDoubleOrNull()
    fun getFloat(key: String): Float? = get(key)?.toFloatOrNull()
    fun getByteArray(key: String): ByteArray? = getFromMemory(key) as? ByteArray

    fun putFile(key: String, value: String, saveTime: Int = 0) {
        put(key, value, saveTime)
    }

    fun getFile(key: String): String? {
        return get(key)
    }

    fun delete(key: String) {
        deleteMemory(key)
    }
}

@Suppress("unused")
object WebCacheManager {
    @JvmOverloads
    fun put(key: String, value: String, saveTime: Int = 0) {
        CacheManager.put(key, value, saveTime)
    }

    fun putMemory(key: String, value: String) {
        CacheManager.putMemory(key, value)
    }

    fun getFromMemory(key: String): String? {
        return CacheManager.getFromMemory(key)?.toString()
    }

    fun deleteMemory(key: String) {
        CacheManager.deleteMemory(key)
    }

    fun get(key: String): String? {
        return CacheManager.get(key)
    }

    fun get(key: String, onlyDisk: Boolean): String? {
        return CacheManager.get(key, onlyDisk)
    }

    fun putFile(key: String, value: String, saveTime: Int = 0) {
        CacheManager.putFile(key, value, saveTime)
    }

    fun getFile(key: String): String? {
        return CacheManager.getFile(key)
    }

    fun delete(key: String) {
        CacheManager.delete(key)
    }
}
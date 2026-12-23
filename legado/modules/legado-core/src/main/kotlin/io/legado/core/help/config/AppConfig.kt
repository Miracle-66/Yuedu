package io.legado.core.help.config

import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

@Suppress("MemberVisibilityCanBePrivate", "ConstPropertyName")
object AppConfig {
    private val prefs = ConcurrentHashMap<String, Any>()

    fun getPrefBoolean(key: String, def: Boolean = false): Boolean = prefs[key] as? Boolean ?: def
    fun putPrefBoolean(key: String, value: Boolean) { prefs[key] = value }

    fun getPrefInt(key: String, def: Int = 0): Int = prefs[key] as? Int ?: def
    fun putPrefInt(key: String, value: Int) { prefs[key] = value }

    fun getPrefLong(key: String, def: Long = 0L): Long = prefs[key] as? Long ?: def
    fun putPrefLong(key: String, value: Long) { prefs[key] = value }

    fun getPrefString(key: String, def: String? = null): String? = prefs[key] as? String ?: def
    fun putPrefString(key: String, value: String?) { 
        if (value == null) prefs.remove(key) else prefs[key] = value 
    }

    val isCronet = false
    var userAgent: String = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"
    var customHosts: String? = null

    var threadCount: Int
        get() = getPrefInt("threadCount", 16)
        set(value) { putPrefInt("threadCount", value) }

    var adaptSpecialStyle: Boolean
        get() = getPrefBoolean("adaptSpecialStyle", true)
        set(value) { putPrefBoolean("adaptSpecialStyle", value) }

    var tocCountWords: Boolean
        get() = getPrefBoolean("tocCountWords", false)
        set(value) { putPrefBoolean("tocCountWords", value) }

    var replaceEnableDefault: Boolean
        get() = getPrefBoolean("replaceEnableDefault", true)
        set(value) { putPrefBoolean("replaceEnableDefault", value) }

    var chineseConverterType: Int
        get() = getPrefInt("chineseConverterType", 0)
        set(value) { putPrefInt("chineseConverterType", value) }

    val addressCache = emptyMap<String, List<InetAddress>>()
}

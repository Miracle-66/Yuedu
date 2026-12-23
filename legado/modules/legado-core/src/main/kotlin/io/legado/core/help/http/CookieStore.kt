@file:Suppress("unused")

package io.legado.core.help.http

import io.legado.core.constant.AppPattern.equalsRegex
import io.legado.core.constant.AppPattern.semicolonRegex
import io.legado.core.help.CacheManager
import io.legado.core.help.http.CookieManager.getCookieNoSession
import io.legado.core.help.http.CookieManager.mergeCookiesToMap
import io.legado.core.utils.NetworkUtils

interface CookieManagerInterface {
    fun setCookie(url: String, cookie: String?)
    fun replaceCookie(url: String, cookie: String)
    fun getCookie(url: String): String
    fun removeCookie(url: String)
    fun cookieToMap(cookie: String): MutableMap<String, String>
    fun mapToCookie(cookieMap: Map<String, String>?): String?
}

object CookieStore : CookieManagerInterface {

    override fun setCookie(url: String, cookie: String?) {
        val domain = NetworkUtils.getSubDomain(url)
        CacheManager.put("${domain}_cookie", cookie ?: "")
    }

    fun setWebCookie(url: String, cookie: String) {
        setCookie(url, cookie)
    }

    override fun replaceCookie(url: String, cookie: String) {
        if (url.isEmpty() || cookie.isEmpty()) {
            return
        }
        val oldCookie = getCookieNoSession(url)
        if (oldCookie.isEmpty()) {
            setCookie(url, cookie)
        } else {
            val cookieMap = cookieToMap(oldCookie)
            cookieMap.putAll(cookieToMap(cookie))
            val newCookie = mapToCookie(cookieMap)
            setCookie(url, newCookie)
        }
    }

    override fun getCookie(url: String): String {
        val domain = NetworkUtils.getSubDomain(url)
        val cookie = getCookieNoSession(url)
        val sessionCookie = CookieManager.getSessionCookie(domain)
        val cookieMap = mergeCookiesToMap(cookie, sessionCookie)

        var ck = mapToCookie(cookieMap) ?: ""
        while (ck.length > 4096) {
            val removeKey = cookieMap.keys.random()
            CookieManager.removeCookie(url, removeKey)
            cookieMap.remove(removeKey)
            ck = mapToCookie(cookieMap) ?: ""
        }
        return ck
    }

    fun getKey(url: String, key: String): String {
        val cookie = getCookie(url)
        val sessionCookie = CookieManager.getSessionCookie(url)
        val cookieMap = mergeCookiesToMap(cookie, sessionCookie)
        return cookieMap[key] ?: ""
    }

    override fun removeCookie(url: String) {
        val domain = NetworkUtils.getSubDomain(url)
        CacheManager.delete("${domain}_cookie")
        CacheManager.delete("${domain}_session_cookie")
    }

    override fun cookieToMap(cookie: String): MutableMap<String, String> {
        val cookieMap = mutableMapOf<String, String>()
        if (cookie.isBlank()) {
            return cookieMap
        }
        val pairArray = cookie.split(semicolonRegex).dropLastWhile { it.isEmpty() }.toTypedArray()
        for (pair in pairArray) {
            val pairs = pair.split(equalsRegex, 2).dropLastWhile { it.isEmpty() }.toTypedArray()
            if (pairs.size <= 1) {
                continue
            }
            val key = pairs[0].trim { it <= ' ' }
            val value = pairs[1]
            if (value.isNotBlank() || value.trim { it <= ' ' } == "null") {
                cookieMap[key] = value.trim { it <= ' ' }
            }
        }
        return cookieMap
    }

    override fun mapToCookie(cookieMap: Map<String, String>?): String? {
        if (cookieMap.isNullOrEmpty()) {
            return null
        }
        val builder = StringBuilder()
        cookieMap.keys.forEachIndexed { index, key ->
            if (index > 0) builder.append("; ")
            builder.append(key).append("=").append(cookieMap[key])
        }
        return builder.toString()
    }

    fun clear() {
        // no-op
    }
}
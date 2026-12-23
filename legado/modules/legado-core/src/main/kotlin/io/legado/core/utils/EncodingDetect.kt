package io.legado.core.utils

import java.io.File
import java.nio.charset.Charset

object EncodingDetect {
    private val charsetRegex = "(?i)<meta[^>]+charset=[\"']?([\\w-]+)".toRegex()

    fun getHtmlEncode(bytes: ByteArray): String {
        try {
            val preview = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
            val match = charsetRegex.find(preview)
            if (match != null) {
                val charset = match.groupValues[1].trim()
                if (Charset.isSupported(charset)) {
                    return charset
                }
            }
        } catch (_: Exception) {}
        return "UTF-8"
    }

    fun getEncode(bytes: ByteArray): String = "UTF-8"

    fun getEncode(file: File): String = "UTF-8"
}

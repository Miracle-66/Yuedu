package io.legado.core.utils

import java.util.Base64

/**
 * 编码工具 escape base64
 */
@Suppress("unused")
object EncoderUtils {

    const val DEFAULT = 0
    const val NO_WRAP = 2

    fun escape(src: String): String {
        val tmp = StringBuilder()
        for (char in src) {
            val charCode = char.code
            if (charCode in 48..57 || charCode in 65..90 || charCode in 97..122) {
                tmp.append(char)
                continue
            }

            val prefix = when {
                charCode < 16 -> "%0"
                charCode < 256 -> "%"
                else -> "%u"
            }
            tmp.append(prefix).append(charCode.toString(16))
        }
        return tmp.toString()
    }

    @JvmOverloads
    fun base64Decode(str: String, flags: Int = DEFAULT): String {
        val bytes = base64DecodeToByteArray(str, flags)
        return String(bytes)
    }

    @JvmOverloads
    fun base64Encode(str: String, flags: Int = NO_WRAP): String? {
        return base64Encode(str.toByteArray(), flags)
    }

    @JvmOverloads
    fun base64Encode(bytes: ByteArray, flags: Int = NO_WRAP): String {
        return Base64.getEncoder().encodeToString(bytes)
    }
    
    @JvmOverloads
    fun base64DecodeToByteArray(str: String, flags: Int = DEFAULT): ByteArray {
        val cleanStr = str.replace("\n", "").replace("\r", "").trim()
        return try {
            Base64.getDecoder().decode(cleanStr)
        } catch (e: Exception) {
            Base64.getUrlDecoder().decode(cleanStr)
        }
    }
}

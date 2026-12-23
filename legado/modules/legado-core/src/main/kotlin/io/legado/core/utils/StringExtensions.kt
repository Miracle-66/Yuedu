package io.legado.core.utils

import java.net.InetAddress
import java.text.Collator
import java.util.Locale
import java.util.regex.Pattern

private val dataUriRegex by lazy {
    Pattern.compile("^data:.*?;base64,.*", Pattern.CASE_INSENSITIVE).toRegex()
}

fun String?.isAbsUrl(): Boolean =
    this?.let {
        it.startsWith("http://", true) || it.startsWith("https://", true)
    } ?: false

fun String?.isDataUrl(): Boolean =
    this?.let {
        dataUriRegex.matches(it)
    } ?: false

fun String?.isJson(): Boolean =
    this?.run {
        val str = this.trim()
        when {
            str.startsWith("{") && str.endsWith("}") -> true
            str.startsWith("[") && str.endsWith("]") -> true
            else -> false
        }
    } ?: false

fun String?.isJsonObject(): Boolean =
    this?.run {
        val str = this.trim()
        str.startsWith("{") && str.endsWith("}")
    } ?: false

fun String?.isJsonArray(): Boolean =
    this?.run {
        val str = this.trim()
        str.startsWith("[") && str.endsWith("]")
    } ?: false

fun String?.isXml(): Boolean =
    this?.run {
        val str = this.trim()
        str.startsWith("<") && str.endsWith(">")
    } ?: false

fun String?.isTrue(nullIsTrue: Boolean = false): Boolean {
    if (this.isNullOrBlank() || this == "null") {
        return nullIsTrue
    }
    return !this.trim().matches("(?i)^(?:false|no|not|0|0.0)$".toRegex())
}

fun String.isHex(): Boolean {
    return all { c ->
        c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f'
    }
}

fun String.splitNotBlank(vararg delimiter: String, limit: Int = 0): Array<String> = run {
    this.split(*delimiter, limit = limit).map { it.trim() }.filterNot { it.isBlank() }
        .toTypedArray()
}

fun String.splitNotBlank(regex: Regex, limit: Int = 0): Array<String> = run {
    this.split(regex, limit).map { it.trim() }.filterNot { it.isBlank() }.toTypedArray()
}

fun String.cnCompare(other: String): Int {
    return Collator.getInstance(Locale.CHINA).compare(this, other)
}

fun String?.memorySize(): Int {
    this ?: return 0
    return this.length * 2 + 40
}

fun String.toStringArray(): Array<String> {
    val list = ArrayList<String>(this.length)
    var offset = 0
    while (offset < this.length) {
        val codePoint = this.codePointAt(offset)
        list.add(String(Character.toChars(codePoint)))
        offset += Character.charCount(codePoint)
    }
    return list.toTypedArray()
}

fun String.parseIpsFromString(): List<InetAddress>? =
    split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { it.runCatching { InetAddress.getByName(this) }.getOrNull() }
        .takeIf { it.isNotEmpty() }

fun String.quoteReplacementJs(): String {
    if (!this.contains('\\')) {
        return this
    }
    val sb = StringBuilder()
    for (c in this) {
        if (c == '\\') {
            sb.append("\\\\")
        } else {
            sb.append(c)
        }
    }
    return sb.toString()
}

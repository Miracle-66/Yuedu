package io.legado.core.help.source

import io.legado.core.constant.BookSourceType
import io.legado.core.constant.BookType
import io.legado.core.data.entities.BookSource
import io.legado.core.utils.isJsonArray

fun BookSource.exploreKindsJson(): String {
    return exploreUrl?.takeIf { it.isJsonArray() } ?: ""
}

fun BookSource.getBookType(): Int {
    return when (bookSourceType) {
        BookSourceType.file -> BookType.text or BookType.webFile
        BookSourceType.image -> BookType.image
        BookSourceType.audio -> BookType.audio
        BookSourceType.video -> BookType.video
        else -> BookType.text
    }
}

package io.legado.core.utils

val isMainThread: Boolean
    get() = Thread.currentThread().name == "main"

fun Throwable.printOnDebug() {
    printStackTrace()
}

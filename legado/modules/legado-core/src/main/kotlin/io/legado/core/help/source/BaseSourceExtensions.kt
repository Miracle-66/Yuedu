package io.legado.core.help.source

import io.legado.core.data.entities.BaseSource
import io.legado.core.data.entities.BookSource
import io.legado.core.model.SharedJsScope
import org.mozilla.javascript.Scriptable
import kotlin.coroutines.CoroutineContext

fun BaseSource.getShareScope(coroutineContext: CoroutineContext? = null): Scriptable? {
    return SharedJsScope.getScope(jsLib, coroutineContext)
}

fun BookSource.clearExploreKindsCache() {
    // no-op in JVM core
}

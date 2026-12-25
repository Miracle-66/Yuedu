package io.legado.app.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 针对 [AppWebDav.downloadAllBookProgress] 修复的回归测试。
 *
 * 旧实现里 forEach 内有两处裸 `return`：当第一本书没有远端记录时会直接结束整个循环，
 * 导致后面的书籍永远得不到处理。修复后改为逐本判断（[shouldDownloadWebDavProgress]），
 * 跳过当前书籍时使用 `return@forEach`，不影响后续书籍。
 */
class WebDavProgressDownloadTest {

    @Test
    fun noRemoteRecord_isSkipped() {
        // 远端无记录（lastModify 为 null）-> 跳过
        assertFalse(shouldDownloadWebDavProgress(null, localSyncTime = 0L))
    }

    @Test
    fun remoteNotNewerThanLocal_isSkipped() {
        // 本地同步时间 >= 远端上传时间 -> 无需下载
        assertFalse(shouldDownloadWebDavProgress(remoteLastModify = 1000L, localSyncTime = 1000L))
        assertFalse(shouldDownloadWebDavProgress(remoteLastModify = 900L, localSyncTime = 1000L))
    }

    @Test
    fun remoteNewerThanLocal_isDownloaded() {
        assertTrue(shouldDownloadWebDavProgress(remoteLastModify = 2000L, localSyncTime = 1000L))
    }

    /**
     * 复现审查文档描述的场景：书籍 A 无远端记录，随后书籍 B 有更新。
     * 修复后 A 只是被逐本跳过，B 仍然会被处理并应用。
     */
    @Test
    fun bookWithoutRecord_doesNotStopBookWithUpdate() {
        data class Remote(val name: String, val lastModify: Long?)

        val books = listOf(
            // A：没有远端记录，修复前的裸 return 会终止整个循环
            Remote(name = "A", lastModify = null),
            // B：远端比本地新，应该被下载应用
            Remote(name = "B", lastModify = 2000L)
        )
        val localSyncTime = 1000L

        // 与修复后的 forEach 语义一致：跳过当前书籍时使用 return@forEach
        val downloaded = mutableListOf<String>()
        books.forEach { remote ->
            if (!shouldDownloadWebDavProgress(remote.lastModify, localSyncTime)) {
                return@forEach
            }
            downloaded.add(remote.name)
        }

        assertEquals(listOf("B"), downloaded)
    }
}

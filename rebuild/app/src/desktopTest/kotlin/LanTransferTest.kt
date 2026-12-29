package yuedu.app

import java.io.File
import java.nio.file.Files
import kotlin.test.*
import yuedu.*

class LanTransferTest {
    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()
    private fun sample(): File =
        listOf(File("../fixtures/p0-sample.txt"), File("fixtures/p0-sample.txt")).first { it.isFile }
    private fun newRepo(dir: File) = LibraryRepository(libraryDriver(File(dir, "library.db")), dir)

    private fun waitFor(ms: Long = 5000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (cond()) return true
            Thread.sleep(30)
        }
        return cond()
    }

    private fun tmpCount(dir: File): Int = File(dir, "tmp").listFiles()?.size ?: 0

    @Test fun lanUriRoundTrip() {
        val u = LanUri("192.168.1.5", 45678, "0123456789abcdef", "ab".repeat(32), 1_700_000_000_000L)
        assertEquals(u, LanUri.parse(u.text()))
        assertNotNull(LanUri.parse("  " + u.text() + "\n"))
        val upper = u.text().replace("s=0123456789abcdef", "s=0123456789ABCDEF").replace("f=ab", "f=AB")
        assertEquals(u, LanUri.parse(upper))
        assertNull(LanUri.parse("hello"))
        assertNull(LanUri.parse(u.text().replace("yuedu-lan://v1?", "yuedu-lan://v2?")))
        assertNull(LanUri.parse(u.text().replace("s=0123456789abcdef", "s=xyz")))
        assertNull(LanUri.parse(u.text().replace("f=ab", "f=zz")))
        assertNull(LanUri.parse(u.text().replace("p=45678", "p=0")))
        assertNull(LanUri.parse(u.text().replace("p=45678", "p=70000")))
        assertNull(LanUri.parse(u.text().replace("e=1700000000", "e=0")))
        assertNull(LanUri.parse(u.text().replace("h=192.168.1.5", "h=")))
    }

    @Test fun pairedTransferRequiresApprovalAndVerifiesDigest() {
        val sdir = tempDir("yuedu-lan-send")
        val rdir = tempDir("yuedu-lan-recv")
        val sender = newRepo(sdir)
        val receiver = newRepo(rdir)
        var host: LanHost? = null
        try {
            val imported = sender.importTxt(sample(), title = "示例书")
            host = LanHost(sender, "测试发送端", {}, ttlMs = 60_000L, announce = false)
            host.start()
            assertEquals("waiting", host.phase)
            assertEquals(1, host.items.size)
            val item = host.items.single()
            assertEquals(imported.edition, item.edition)
            assertEquals(imported.bytes, item.bytes)
            assertEquals(64, item.rawSha.length)

            val client = LanClient(LanUri("127.0.0.1", host.port, host.sid, host.fp, host.expiresAt))
            assertEquals("测试发送端", client.hello())
            assertTrue(waitFor { host.phase == "request" }, "host did not see the hello request")
            assertEquals("pending", client.shelf().second)
            host.approve()
            assertEquals("connected", host.phase)
            val (items, st) = client.shelf()
            assertEquals("ok", st)
            assertEquals(listOf(item), items)

            val dest = File(rdir, "download.part")
            val (len, sha) = client.download(item.edition, dest)
            assertEquals(item.bytes, len)
            assertEquals(item.rawSha, sha)
            val res = receiver.importTxt(dest, title = item.title, rules = Rules.load(RuleStore.DEFAULT))
            assertEquals(item.edition, res.edition)
            assertEquals(item.bytes, res.bytes)
            assertEquals(listOf("示例书"), receiver.shelf().map { it.title })

            host.close()
            assertEquals("closed", host.phase)
            assertFailsWith<Exception> { client.hello() }
        } finally {
            host?.close()
            sdir.deleteRecursively(); rdir.deleteRecursively()
        }
    }

    @Test fun receiverPullsThroughSessionAndImportsIntoLibrary() {
        val sdir = tempDir("yuedu-lan-send2")
        val rdir = tempDir("yuedu-lan-recv2")
        val sender = newRepo(sdir)
        val receiver = newRepo(rdir)
        var host: LanHost? = null
        val recv = LanReceiver {}
        try {
            sender.importTxt(sample(), title = "示例书")
            host = LanHost(sender, "测试发送端", {}, ttlMs = 60_000L, announce = false)
            host.start()
            recv.connect(LanUri("127.0.0.1", host.port, host.sid, host.fp, host.expiresAt).text())
            assertTrue(waitFor { host.phase == "request" }, "sender never saw the hello")
            host.approve()
            assertTrue(waitFor { recv.phase == "connected" }, "receiver did not connect: ${recv.phase} ${recv.message}")
            assertEquals("测试发送端", recv.hostName)
            val item = recv.items.single()

            var done: String? = null
            recv.pull(item, receiver, Rules.load(RuleStore.DEFAULT), { _, _ -> true }, { done = it })
            assertTrue(waitFor(10_000) { done != null }, "pull did not finish")
            assertTrue(done!!.startsWith("已接收：《示例书》"), done!!)
            val row = receiver.shelf().single()
            assertEquals(item.edition, row.editionId)
            assertEquals("示例书", row.title)
            assertEquals(item.units, row.units)
            assertEquals(0, tmpCount(rdir))
            assertEquals(0, tmpCount(sdir))

            var again: String? = null
            recv.pull(item, receiver, Rules.load(RuleStore.DEFAULT), { _, _ -> true }, { again = it })
            assertTrue(waitFor(10_000) { again != null }, "second pull did not finish")
            assertTrue(again!!.startsWith("已在书架：《示例书》"), again!!)
            assertEquals(1, receiver.shelf().size)
            assertEquals(0, tmpCount(rdir))
        } finally {
            recv.close(); host?.close()
            sdir.deleteRecursively(); rdir.deleteRecursively()
        }
    }

    @Test fun receiverRejectsMismatchedSizeDigestOrEdition() {
        val sdir = tempDir("yuedu-lan-send3")
        val rdir = tempDir("yuedu-lan-recv3")
        val sender = newRepo(sdir)
        val receiver = newRepo(rdir)
        var host: LanHost? = null
        val recv = LanReceiver {}
        try {
            sender.importTxt(sample(), title = "示例书")
            host = LanHost(sender, "测试发送端", {}, ttlMs = 60_000L, announce = false)
            host.start()
            recv.connect(LanUri("127.0.0.1", host.port, host.sid, host.fp, host.expiresAt).text())
            assertTrue(waitFor { host.phase == "request" })
            host.approve()
            assertTrue(waitFor { recv.phase == "connected" }, "receiver did not connect: ${recv.phase} ${recv.message}")
            val good = recv.items.single()
            val rules = Rules.load(RuleStore.DEFAULT)

            var r1: String? = null
            recv.pull(good.copy(rawSha = "0".repeat(64)), receiver, rules, { _, _ -> true }, { r1 = it })
            assertTrue(waitFor(10_000) { r1 != null })
            assertTrue(r1!!.startsWith("接收失败") && r1!!.contains("摘要不一致"), r1!!)
            assertTrue(receiver.shelf().isEmpty())
            assertEquals(0, tmpCount(rdir))

            var r2: String? = null
            recv.pull(good.copy(bytes = good.bytes + 1), receiver, rules, { _, _ -> true }, { r2 = it })
            assertTrue(waitFor(10_000) { r2 != null })
            assertTrue(r2!!.startsWith("接收失败") && r2!!.contains("大小不一致"), r2!!)
            assertTrue(receiver.shelf().isEmpty())
            assertEquals(0, tmpCount(rdir))

            var r3: String? = null
            recv.pull(good.copy(edition = "v1-" + "0".repeat(64)), receiver, rules, { _, _ -> true }, { r3 = it })
            assertTrue(waitFor(10_000) { r3 != null })
            assertTrue(r3!!.startsWith("接收失败"), r3!!)
            assertTrue(receiver.shelf().isEmpty())
            assertEquals(0, tmpCount(rdir))
        } finally {
            recv.close(); host?.close()
            sdir.deleteRecursively(); rdir.deleteRecursively()
        }
    }

    @Test fun handshakeRejectsWrongFingerprintAndWrongSession() {
        val sdir = tempDir("yuedu-lan-send4")
        val sender = newRepo(sdir)
        var host: LanHost? = null
        try {
            sender.importTxt(sample(), title = "示例书")
            host = LanHost(sender, "测试发送端", {}, ttlMs = 60_000L, announce = false)
            host.start()
            val fp = host.fp
            val badFp = (if (fp[0] == '0') '1' else '0') + fp.substring(1)
            val wrongFp = LanClient(LanUri("127.0.0.1", host.port, host.sid, badFp, host.expiresAt))
            assertFailsWith<Exception> { wrongFp.hello() }
            val wrongSid = LanClient(LanUri("127.0.0.1", host.port, "0000000000000000", host.fp, host.expiresAt))
            val e = assertFailsWith<LanException> { wrongSid.hello() }
            assertTrue(e.message!!.contains("403"), e.message)
            assertEquals("waiting", host.phase)
        } finally {
            host?.close(); sdir.deleteRecursively()
        }
    }

    @Test fun expiredSessionStopsServing() {
        val sdir = tempDir("yuedu-lan-send5")
        val sender = newRepo(sdir)
        var host: LanHost? = null
        val recv = LanReceiver {}
        try {
            sender.importTxt(sample(), title = "示例书")
            host = LanHost(sender, "短时", {}, ttlMs = 400L, announce = false)
            host.start()
            val uri = LanUri("127.0.0.1", host.port, host.sid, host.fp, host.expiresAt)
            assertTrue(waitFor(4000) { host.phase == "expired" }, "host did not expire: ${host.phase}")
            assertFailsWith<Exception> { LanClient(uri).hello() }
            recv.connect(LanUri("127.0.0.1", 1, host.sid, host.fp, 1000L).text())
            assertEquals("error", recv.phase)
            assertTrue(recv.message.contains("过期"), recv.message)
        } finally {
            recv.close(); host?.close(); sdir.deleteRecursively()
        }
    }

    @Test fun deniedRequestKeepsShelfClosed() {
        val sdir = tempDir("yuedu-lan-send6")
        val sender = newRepo(sdir)
        var host: LanHost? = null
        val recv = LanReceiver {}
        try {
            sender.importTxt(sample(), title = "示例书")
            host = LanHost(sender, "测试发送端", {}, ttlMs = 60_000L, announce = false)
            host.start()
            val raw = LanUri("127.0.0.1", host.port, host.sid, host.fp, host.expiresAt).text()
            recv.connect(raw)
            assertTrue(waitFor { host.phase == "request" })
            host.deny()
            assertTrue(waitFor { recv.phase == "error" }, "receiver did not see the deny: ${recv.phase}")
            assertTrue(recv.message.contains("拒绝"), recv.message)
            val client = LanClient(LanUri.parse(raw)!!)
            assertEquals("denied", client.shelf().second)
        } finally {
            recv.close(); host?.close(); sdir.deleteRecursively()
        }
    }

    @Test fun discoveryFindsLocalSender() {
        val sdir = tempDir("yuedu-lan-send7")
        val sender = newRepo(sdir)
        var host: LanHost? = null
        val recv = LanReceiver {}
        try {
            sender.importTxt(sample(), title = "示例书")
            recv.startDiscovery()
            host = LanHost(sender, "测试发送端", {}, ttlMs = 60_000L, announce = true)
            host.start()
            assertTrue(waitFor(6000) { recv.found.any { it.sid == host.sid } }, "discovery did not see the sender")
            val f = recv.found.first { it.sid == host.sid }
            assertEquals(host.port, f.port)
            assertEquals(host.fp, f.fp)
            assertEquals("测试发送端", f.name)
            assertEquals(host.sid, LanUri.parse(f.uri())!!.sid)
        } finally {
            recv.close(); host?.close(); sdir.deleteRecursively()
        }
    }
}

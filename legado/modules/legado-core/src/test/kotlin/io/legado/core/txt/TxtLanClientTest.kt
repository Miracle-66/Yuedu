package io.legado.core.txt

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TxtLanClientTest {

    private val raw = "甲𠀀广告行乙\n第二行"
    private val rawBytes = raw.toByteArray(Charsets.UTF_8)
    private val fileHash = MessageDigest.getInstance("SHA-256").digest(rawBytes)
        .joinToString("") { "%02x".format(it) }
    private val contentHash = TxtLocation.contentHashV1(raw)
    private val totalUnits = raw.length

    private fun startServer(
        onDownload: (com.sun.net.httpserver.HttpExchange, String?) -> Unit = { _, _ -> }
    ): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/lan/pair") { exchange ->
            val body = exchange.requestBody.bufferedReader().use { it.readText() }
            val ok = body.contains("123456")
            val response = if (ok) {
                """{"token":"tok"}"""
            } else {
                """{"code":"PAIRING_FAILED"}"""
            }
            val bytes = response.toByteArray()
            exchange.sendResponseHeaders(if (ok) 200 else 401, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/lan/catalog") { exchange ->
            val body = """{"version":1,"books":[${manifestJson()}],"removed":[]}"""
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/lan/books/t-1") { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization")
            if (auth != "Bearer tok") {
                val bytes = """{"code":"UNAUTHORIZED"}""".toByteArray()
                exchange.sendResponseHeaders(401, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
                return@createContext
            }
            onDownload(exchange, exchange.requestHeaders.getFirst("Range"))
            val range = exchange.requestHeaders.getFirst("Range")
            if (range != null && range.startsWith("bytes=")) {
                val start = range.removePrefix("bytes=").substringBefore("-").toInt()
                val slice = rawBytes.copyOfRange(start, rawBytes.size)
                exchange.responseHeaders.add("ETag", "\"$fileHash\"")
                exchange.responseHeaders.add(
                    "Content-Range",
                    "bytes $start-${rawBytes.size - 1}/${rawBytes.size}"
                )
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.responseHeaders.add("ETag", "\"$fileHash\"")
                exchange.sendResponseHeaders(200, rawBytes.size.toLong())
                exchange.responseBody.use { it.write(rawBytes) }
            }
        }
        server.start()
        return server
    }

    private fun manifestJson(): String =
        """{"transferId":"t-1","bookUuid":"u-1","name":"测试书.txt","size":${rawBytes.size},"fileHash":"$fileHash","contentHash":"$contentHash","encoding":"utf-8","normalizeVersion":1,"totalUnits":$totalUnits}"""

    @Test
    fun pairCatalogAndFullDownload() {
        val server = startServer()
        val dir = Files.createTempDirectory("lan-client-test")
        try {
            val client = TxtLanClient("http://127.0.0.1:${server.address.port}")
            assertFailsWith<TxtLanException> { client.pair("bad") }
            assertEquals("tok", client.pair("123456"))
            val catalog = client.catalog()
            assertEquals(1, catalog.version)
            assertEquals(1, catalog.books.size)
            val manifest = catalog.books[0]
            assertEquals("t-1", manifest.transferId)
            assertEquals(fileHash, manifest.fileHash)
            assertEquals(contentHash, manifest.contentHash)
            assertEquals(totalUnits, manifest.totalUnits)
            val destination = dir.resolve("book.txt")
            val result = client.download("t-1", destination, manifest)
            assertEquals("full", result.mode)
            assertTrue(destination.toFile().readBytes().contentEquals(rawBytes))
            assertFalse(Files.exists(dir.resolve("book.txt.part")))
        } finally {
            server.stop(0)
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun resumesFromPartialAndVerifiesCompletePart() {
        val server = startServer()
        val dir = Files.createTempDirectory("lan-client-resume")
        try {
            val client = TxtLanClient("http://127.0.0.1:${server.address.port}")
            client.pair("123456")
            val manifest = client.catalog().books[0]
            val destination = dir.resolve("book.txt")
            val part = dir.resolve("book.txt.part")
            Files.write(part, rawBytes.copyOfRange(0, 5))
            val resumed = client.download("t-1", destination, manifest)
            assertEquals("resumed", resumed.mode)
            assertTrue(destination.toFile().readBytes().contentEquals(rawBytes))

            Files.delete(destination)
            Files.write(part, rawBytes)
            val verified = client.download("t-1", destination, manifest)
            assertEquals("verified", verified.mode)
            assertTrue(destination.toFile().readBytes().contentEquals(rawBytes))
        } finally {
            server.stop(0)
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun rejectsTamperedManifest() {
        val server = startServer()
        val dir = Files.createTempDirectory("lan-client-bad")
        try {
            val client = TxtLanClient("http://127.0.0.1:${server.address.port}")
            client.pair("123456")
            val manifest = client.catalog().books[0]
            val destination = dir.resolve("bad.txt")
            assertFailsWith<TxtLanException> {
                client.download("t-1", destination, manifest.copy(contentHash = "0".repeat(64)))
            }
            assertFalse(Files.exists(destination))
            assertFalse(Files.exists(dir.resolve("bad.txt.part")))
            assertFailsWith<TxtLanException> {
                client.download("t-1", destination, manifest.copy(fileHash = "0".repeat(64)))
            }
            assertFalse(Files.exists(destination))
        } finally {
            server.stop(0)
            dir.toFile().deleteRecursively()
        }
    }
}

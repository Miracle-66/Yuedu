package io.legado.core.txt

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TxtProgressSyncTest {

    private val config = TxtSyncConfig("http://sync.test", "token", "phone")
    private val input = TxtSyncInput("a".repeat(64), 100, 1000)
    private val bookKey = "book-1"

    private class FakeTransport : TxtSyncTransport {
        var record: TxtSyncRecord? = null
        override fun get(url: String, token: String): TxtSyncHttpResponse {
            val current = record
            return if (current == null) {
                TxtSyncHttpResponse(404, """{"code":"NO_PROGRESS"}""")
            } else {
                TxtSyncHttpResponse(200, gson().toJson(current))
            }
        }

        override fun put(url: String, token: String, body: String): TxtSyncHttpResponse {
            val obj = com.google.gson.JsonParser.parseString(body).asJsonObject
            val base = obj.get("baseRevision").asInt
            val offset = obj.get("offset").asInt
            val total = obj.get("totalLength").asInt
            val mutation = obj.get("mutationId").asString
            val current = record
            if (current == null) {
                if (base != 0) {
                    return TxtSyncHttpResponse(409, """{"code":"CONFLICT","current":null}""")
                }
                val created = TxtSyncRecord(
                    offset = offset,
                    totalLength = total,
                    revision = 1,
                    deviceId = "phone",
                    mutationId = mutation,
                    updatedAt = "2026-12-24T00:00:00Z"
                )
                record = created
                return TxtSyncHttpResponse(201, gson().toJson(created))
            }
            if (current.deviceId == "phone" &&
                current.mutationId == mutation &&
                current.offset == offset &&
                current.totalLength == total &&
                current.revision == base + 1
            ) {
                return TxtSyncHttpResponse(200, gson().toJson(current))
            }
            if (current.revision != base) {
                return TxtSyncHttpResponse(
                    409,
                    """{"code":"CONFLICT","current":${gson().toJson(current)}}"""
                )
            }
            val next = current.copy(
                offset = offset,
                revision = current.revision + 1,
                mutationId = mutation
            )
            record = next
            return TxtSyncHttpResponse(200, gson().toJson(next))
        }

        private fun gson() = com.google.gson.Gson()
    }

    private fun stateWithKey(): TxtSyncState =
        TxtProgressSync.markLocal(null, input).copy(bookKey = bookKey)

    @Test
    fun createsUpdatesAndRejectsStaleRevision() {
        val transport = FakeTransport()
        val state = stateWithKey()
        val created = TxtProgressSync.sync(config, state, transport)
        assertEquals("synced", created.status)
        assertEquals(1, created.record?.revision)
        assertEquals(100, transport.record?.offset)

        val marked = TxtProgressSync.markLocal(
            created.state,
            input.copy(offset = 200)
        )
        val updated = TxtProgressSync.sync(config, marked, transport)
        assertEquals("synced", updated.status)
        assertEquals(2, updated.record?.revision)
        assertEquals(200, transport.record?.offset)

        val stale = TxtProgressSync.markLocal(
            created.state!!.copy(dirty = true, localOffset = 300),
            input.copy(offset = 300)
        )
        val conflict = TxtProgressSync.sync(config, stale, transport)
        assertEquals("conflict", conflict.status)
        assertEquals(2, conflict.record?.revision)
        assertEquals(200, transport.record?.offset)
    }

    @Test
    fun resolvesConflictLocalAndRemote() {
        val transport = FakeTransport()
        val created = TxtProgressSync.sync(config, stateWithKey(), transport)
        transport.record = transport.record!!.copy(
            offset = 500,
            revision = 2,
            mutationId = "other"
        )
        val marked = TxtProgressSync.markLocal(
            created.state,
            input.copy(offset = 200)
        )
        val conflict = TxtProgressSync.sync(config, marked, transport)
        assertEquals("conflict", conflict.status)

        val local = TxtProgressSync.resolveConflict(conflict.state!!, "local")
        assertNotNull(local)
        assertEquals(2, local.baseRevision)
        assertEquals(200, local.localOffset)
        val synced = TxtProgressSync.sync(config, local, transport)
        assertEquals("synced", synced.status)
        assertEquals(3, synced.record?.revision)

        val remote = TxtProgressSync.resolveConflict(conflict.state!!, "remote")
        assertNotNull(remote)
        assertEquals(500, remote.localOffset)
        assertEquals(false, remote.dirty)
    }

    @Test
    fun pullsRemoteAndReportsConflictWhenDirty() {
        val transport = FakeTransport()
        val created = TxtProgressSync.sync(config, stateWithKey(), transport)
        transport.record = transport.record!!.copy(
            offset = 300,
            revision = 2,
            mutationId = "other"
        )
        val pulled = TxtProgressSync.pull(config, created.state!!, transport)
        assertEquals("remote", pulled.status)
        assertEquals(300, pulled.state?.localOffset)

        transport.record = transport.record!!.copy(
            offset = 400,
            revision = 3,
            mutationId = "other2"
        )
        val marked = TxtProgressSync.markLocal(
            pulled.state,
            input.copy(offset = 350)
        )
        val conflict = TxtProgressSync.pull(config, marked, transport)
        assertEquals("conflict", conflict.status)
        assertEquals(400, conflict.record?.offset)
    }

    @Test
    fun roundTripsStateAndIgnoresUnchangedLocalOffset() {
        val state = stateWithKey()
        val json = TxtProgressSync.stateToJson(state)
        val decoded = TxtProgressSync.stateFromJson(json)
        assertEquals(state, decoded)

        val synced = TxtProgressSync.markLocal(
            decoded!!.copy(dirty = false, localOffset = 100, localSeq = 2),
            input
        )
        assertEquals(false, synced.dirty)
        assertEquals(2, synced.localSeq)
        assertNull(TxtProgressSync.resolveConflict(synced, "local"))
    }

    @Test
    fun httpTransportSendsBearerAndParsesJson() {
        var auth: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/txt/1/${"a".repeat(64)}") { exchange ->
            auth = exchange.requestHeaders.getFirst("Authorization")
            val body = """{"offset":11,"totalLength":21,"revision":1,"deviceId":"phone","mutationId":"m","updatedAt":"2026-12-24T00:00:00Z"}"""
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val config = TxtSyncConfig(
                "http://127.0.0.1:${server.address.port}",
                "secret",
                "phone"
            )
            val state = TxtProgressSync.markLocal(
                null,
                input.copy(bookKey = bookKey, offset = 11)
            )
            val outcome = TxtProgressSync.pull(config, state, TxtSyncHttpTransport)
            assertEquals("remote", outcome.status)
            assertEquals(11, outcome.record?.offset)
            assertEquals("Bearer secret", auth)
            assertTrue(TxtProgressSync.stateFromJson(TxtProgressSync.stateToJson(state)) == state)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun checksCloudProgressWithoutMutatingLocalState() {
        val transport = FakeTransport()
        val state = stateWithKey().copy(localOffset = 100, dirty = true)
        val empty = TxtProgressSync.check(config, state, transport)
        assertEquals("not_uploaded", empty.status)
        assertNull(empty.record)

        transport.record = TxtSyncRecord(
            offset = 250,
            totalLength = 1000,
            revision = 2,
            deviceId = "tablet",
            mutationId = "m",
            updatedAt = "2026-12-24T00:00:00Z"
        )
        val remote = TxtProgressSync.check(config, state, transport)
        assertEquals("remote", remote.status)
        assertEquals(250, remote.record?.offset)
        assertEquals(100, state.localOffset)
        assertTrue(state.dirty)

        val authTransport = object : TxtSyncTransport {
            override fun get(url: String, token: String) =
                TxtSyncHttpResponse(401, """{"code":"UNAUTHORIZED"}""")

            override fun put(url: String, token: String, body: String) =
                TxtSyncHttpResponse(401, """{"code":"UNAUTHORIZED"}""")
        }
        assertEquals("auth_error", TxtProgressSync.check(config, state, authTransport).status)
    }
}

package io.legado.core.txt

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID

data class TxtSyncConfig(
    val baseUrl: String,
    val token: String,
    val deviceId: String
)

data class TxtSyncInput(
    val contentHash: String,
    val offset: Int,
    val totalLength: Int,
    val normalizeVersion: Int = 1,
    val bookKey: String = ""
)

data class TxtSyncInFlight(
    val mutationId: String,
    val offset: Int,
    val totalLength: Int,
    val baseRevision: Int,
    val localSeq: Int
)

data class TxtSyncPendingRemote(
    val record: TxtSyncRecord,
    val localOffset: Int
)

data class TxtSyncState(
    val bookKey: String,
    var contentHash: String,
    var totalLength: Int,
    var normalizeVersion: Int,
    var localOffset: Int,
    var localSeq: Int,
    var dirty: Boolean,
    var baseRevision: Int? = null,
    var baseOffset: Int? = null,
    var inFlight: TxtSyncInFlight? = null,
    var pendingRemote: TxtSyncPendingRemote? = null,
    var lastSuccessAt: Long? = null,
    var retryAt: Long? = null,
    var lastError: String? = null,
    var profileId: String? = null
)

data class TxtSyncRecord(
    val offset: Int,
    val totalLength: Int,
    val revision: Int,
    val deviceId: String,
    val mutationId: String,
    val updatedAt: String
)

data class TxtSyncOutcome(
    val status: String,
    val state: TxtSyncState? = null,
    val record: TxtSyncRecord? = null
)

data class TxtCloudCheck(
    val status: String,
    val record: TxtSyncRecord? = null,
    val error: String? = null
)

data class TxtSyncHttpResponse(
    val status: Int,
    val body: String?
)

interface TxtSyncTransport {
    fun get(url: String, token: String): TxtSyncHttpResponse
    fun put(url: String, token: String, body: String): TxtSyncHttpResponse
}

object TxtSyncHttpTransport : TxtSyncTransport {
    override fun get(url: String, token: String): TxtSyncHttpResponse =
        request("GET", url, token, null)

    override fun put(url: String, token: String, body: String): TxtSyncHttpResponse =
        request("PUT", url, token, body)

    private fun request(
        method: String,
        url: String,
        token: String,
        body: String?
    ): TxtSyncHttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = method
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use {
                    it.write(body.toByteArray(StandardCharsets.UTF_8))
                }
            }
            val status = connection.responseCode
            val stream =
                if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            TxtSyncHttpResponse(status, text)
        } finally {
            connection.disconnect()
        }
    }
}

object TxtProgressSync {
    fun bindProfile(state: TxtSyncState, profileId: String): TxtSyncState =
        if (state.profileId == profileId) state else state.copy(
            profileId = profileId, baseRevision = null, baseOffset = null,
            inFlight = null, pendingRemote = null, dirty = true,
            retryAt = null, lastSuccessAt = null, lastError = null
        )

    private val gson = Gson()

    fun stateToJson(state: TxtSyncState): String = gson.toJson(state)

    fun stateFromJson(json: String?): TxtSyncState? {
        if (json.isNullOrBlank()) return null
        return runCatching { gson.fromJson(json, TxtSyncState::class.java) }.getOrNull()
    }

    fun markLocal(existing: TxtSyncState?, input: TxtSyncInput): TxtSyncState {
        val bookKey = existing?.bookKey?.takeIf { it.isNotBlank() } ?: input.bookKey
        val editionChanged = existing == null ||
            existing.contentHash != input.contentHash ||
            existing.totalLength != input.totalLength ||
            existing.normalizeVersion != input.normalizeVersion
        if (!editionChanged && existing != null && existing.localOffset == input.offset) {
            return existing
        }
        val state = existing?.copy() ?: TxtSyncState(
            bookKey = bookKey,
            contentHash = input.contentHash,
            totalLength = input.totalLength,
            normalizeVersion = input.normalizeVersion,
            localOffset = input.offset,
            localSeq = 0,
            dirty = false
        )
        if (editionChanged) {
            state.contentHash = input.contentHash
            state.totalLength = input.totalLength
            state.normalizeVersion = input.normalizeVersion
            state.baseRevision = null
            state.baseOffset = null
            state.inFlight = null
            state.pendingRemote = null
            state.lastError = null
        }
        state.localOffset = input.offset
        state.localSeq += 1
        state.dirty = true
        state.retryAt = null
        return state
    }

    private fun normalizeBaseUrl(value: String): String = value.trim().trimEnd('/')

    private fun endpoint(config: TxtSyncConfig, state: TxtSyncState): String =
        "${normalizeBaseUrl(config.baseUrl)}/v1/txt/${state.normalizeVersion}/${state.contentHash}"

    private fun parseObject(body: String?): JsonObject? {
        if (body.isNullOrBlank()) return null
        return runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
    }

    private fun parseRecord(obj: JsonObject?): TxtSyncRecord? {
        if (obj == null) return null
        return runCatching {
            fun intField(name: String): Int? {
                val el = obj.get(name) ?: return null
                if (!el.isJsonPrimitive || !el.asJsonPrimitive.isNumber) return null
                return el.asInt
            }
            fun stringField(name: String): String? {
                val el = obj.get(name) ?: return null
                if (!el.isJsonPrimitive || !el.asJsonPrimitive.isString) return null
                return el.asString
            }
            val offset = intField("offset") ?: return null
            val total = intField("totalLength") ?: return null
            val revision = intField("revision") ?: return null
            val device = stringField("deviceId") ?: return null
            val mutation = stringField("mutationId") ?: return null
            val updated = stringField("updatedAt") ?: return null
            TxtSyncRecord(offset, total, revision, device, mutation, updated)
        }.getOrNull()
    }

    private fun parseCurrent(body: String?): TxtSyncRecord? {
        val obj = parseObject(body) ?: return null
        return parseRecord(obj.getAsJsonObject("current"))
    }

    private fun code(body: String?): String? {
        val obj = parseObject(body) ?: return null
        val el = obj.get("code") ?: return null
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else null
    }

    private fun result(
        status: String,
        state: TxtSyncState,
        record: TxtSyncRecord? = null
    ): TxtSyncOutcome = TxtSyncOutcome(status, state, record)

    fun check(
        config: TxtSyncConfig,
        state: TxtSyncState,
        transport: TxtSyncTransport = TxtSyncHttpTransport
    ): TxtCloudCheck {
        return try {
            val response = transport.get(endpoint(config, state), config.token)
            when {
                response.status == 404 && code(response.body) == "NO_PROGRESS" ->
                    TxtCloudCheck("not_uploaded")
                response.status == 200 -> {
                    val record = parseRecord(parseObject(response.body))
                    if (record == null) {
                        TxtCloudCheck("error", error = "protocol")
                    } else {
                        TxtCloudCheck("remote", record)
                    }
                }
                response.status == 401 || response.status == 403 ->
                    TxtCloudCheck("auth_error", error = "unauthorized")
                response.status == 429 || response.status >= 500 ->
                    TxtCloudCheck("retry", error = "retry")
                else -> TxtCloudCheck("error", error = "protocol")
            }
        } catch (_: Exception) {
            TxtCloudCheck("retry", error = "network")
        }
    }

    fun sync(
        config: TxtSyncConfig,
        existing: TxtSyncState,
        transport: TxtSyncTransport = TxtSyncHttpTransport
    ): TxtSyncOutcome {
        val state = existing.copy()
        if (state.pendingRemote != null) {
            return result("conflict", state, state.pendingRemote?.record)
        }
        if (!state.dirty && state.inFlight == null && state.baseRevision != null) {
            return result("clean", state)
        }
        try {
            if (state.baseRevision == null) {
                val response = transport.get(endpoint(config, state), config.token)
                if (response.status == 404 && code(response.body) == "NO_PROGRESS") {
                    state.baseRevision = 0
                    state.baseOffset = null
                } else if (response.status == 200) {
                    val remote = parseRecord(parseObject(response.body))
                    if (remote == null) {
                        state.lastError = "protocol"
                        return result("error", state)
                    }
                    if (state.dirty && state.localOffset != remote.offset) {
                        state.pendingRemote = TxtSyncPendingRemote(remote, state.localOffset)
                        state.lastError = "conflict"
                        return result("conflict", state, remote)
                    }
                    state.baseRevision = remote.revision
                    state.baseOffset = remote.offset
                    state.localOffset = remote.offset
                    state.dirty = false
                    state.lastSuccessAt = System.currentTimeMillis()
                    state.lastError = null
                    return result("synced", state, remote)
                } else if (response.status == 401 || response.status == 403) {
                    state.lastError = "unauthorized"
                    return result("auth_error", state)
                } else if (response.status == 429 || response.status >= 500) {
                    state.lastError = "retry"
                    state.retryAt = System.currentTimeMillis() + 5000
                    return result("retry", state)
                } else {
                    state.lastError = "protocol"
                    return result("error", state)
                }
            }

            repeat(3) {
                if (state.inFlight == null) {
                    if (!state.dirty || state.baseRevision == null) {
                        return result("clean", state)
                    }
                    state.inFlight = TxtSyncInFlight(
                        mutationId = UUID.randomUUID().toString(),
                        offset = state.localOffset,
                        totalLength = state.totalLength,
                        baseRevision = state.baseRevision as Int,
                        localSeq = state.localSeq
                    )
                }
                val inFlight = state.inFlight!!
                val body = gson.toJson(
                    mapOf(
                        "baseRevision" to inFlight.baseRevision,
                        "offset" to inFlight.offset,
                        "totalLength" to inFlight.totalLength,
                        "mutationId" to inFlight.mutationId
                    )
                )
                val response = transport.put(endpoint(config, state), config.token, body)
                if ((response.status == 200 || response.status == 201)) {
                    val record = parseRecord(parseObject(response.body))
                    if (record == null) {
                        state.lastError = "protocol"
                        state.inFlight = null
                        return result("error", state)
                    }
                    state.baseRevision = record.revision
                    state.baseOffset = record.offset
                    state.lastSuccessAt = System.currentTimeMillis()
                    state.lastError = null
                    state.retryAt = null
                    state.inFlight = null
                    if (state.localSeq == inFlight.localSeq ||
                        state.localOffset == record.offset
                    ) {
                        state.dirty = false
                    }
                    if (!state.dirty) {
                        return result("synced", state, record)
                    }
                    return@repeat
                }
                if (response.status == 409 || response.status == 422) {
                    val current = parseCurrent(response.body)
                    state.inFlight = null
                    if (current != null) {
                        state.pendingRemote = TxtSyncPendingRemote(current, state.localOffset)
                    }
                    state.lastError =
                        if (response.status == 422) "length_mismatch" else "conflict"
                    return result(
                        if (response.status == 422) "length_mismatch" else "conflict",
                        state,
                        current
                    )
                }
                if (response.status == 401 || response.status == 403) {
                    state.lastError = "unauthorized"
                    return result("auth_error", state)
                }
                if (response.status == 429 || response.status >= 500) {
                    state.lastError = "retry"
                    state.retryAt = System.currentTimeMillis() + 5000
                    return result("retry", state)
                }
                state.lastError = "protocol"
                state.inFlight = null
                return result("error", state)
            }
            return result(if (state.dirty) "retry" else "clean", state)
        } catch (_: Exception) {
            state.lastError = "network"
            state.retryAt = System.currentTimeMillis() + 5000
            return result("retry", state)
        }
    }

    fun pull(
        config: TxtSyncConfig,
        existing: TxtSyncState,
        transport: TxtSyncTransport = TxtSyncHttpTransport
    ): TxtSyncOutcome {
        val state = existing.copy()
        if (state.pendingRemote != null) {
            return result("conflict", state, state.pendingRemote?.record)
        }
        try {
            val response = transport.get(endpoint(config, state), config.token)
            if (response.status == 404 && code(response.body) == "NO_PROGRESS") {
                if (state.baseRevision == null) {
                    state.baseRevision = 0
                    return result("clean", state)
                }
                state.lastError = "remote_missing"
                return result("error", state)
            }
            if (response.status == 401 || response.status == 403) {
                state.lastError = "unauthorized"
                return result("auth_error", state)
            }
            if (response.status == 429 || response.status >= 500) {
                state.lastError = "retry"
                state.retryAt = System.currentTimeMillis() + 5000
                return result("retry", state)
            }
            if (response.status != 200) {
                state.lastError = "protocol"
                return result("error", state)
            }
            val remote = parseRecord(parseObject(response.body))
            if (remote == null) {
                state.lastError = "protocol"
                return result("error", state)
            }
            val baseRevision = state.baseRevision
            if (baseRevision == null) {
                state.baseRevision = remote.revision
                state.baseOffset = remote.offset
                if (state.dirty && state.localOffset != remote.offset) {
                    state.pendingRemote = TxtSyncPendingRemote(remote, state.localOffset)
                    state.lastError = "conflict"
                    return result("conflict", state, remote)
                }
                state.localOffset = remote.offset
                state.dirty = false
                state.lastSuccessAt = System.currentTimeMillis()
                state.lastError = null
                return result("remote", state, remote)
            }
            if (remote.revision < baseRevision) {
                state.lastError = "revision_regressed"
                return result("error", state, remote)
            }
            if (remote.revision == baseRevision) {
                return result("clean", state, remote)
            }
            if (state.dirty || state.inFlight != null) {
                if (state.localOffset == remote.offset && state.inFlight == null) {
                    state.baseRevision = remote.revision
                    state.baseOffset = remote.offset
                    state.dirty = false
                    state.lastSuccessAt = System.currentTimeMillis()
                    state.lastError = null
                    return result("synced", state, remote)
                }
                state.pendingRemote = TxtSyncPendingRemote(remote, state.localOffset)
                state.lastError = "conflict"
                return result("conflict", state, remote)
            }
            state.baseRevision = remote.revision
            state.baseOffset = remote.offset
            state.localOffset = remote.offset
            state.dirty = false
            state.lastSuccessAt = System.currentTimeMillis()
            state.lastError = null
            return result("remote", state, remote)
        } catch (_: Exception) {
            state.lastError = "network"
            state.retryAt = System.currentTimeMillis() + 5000
            return result("retry", state)
        }
    }

    fun resolveConflict(existing: TxtSyncState, choice: String): TxtSyncState? {
        val pending = existing.pendingRemote ?: return null
        val state = existing.copy()
        val remote = pending.record
        state.baseRevision = remote.revision
        state.baseOffset = remote.offset
        state.pendingRemote = null
        state.inFlight = null
        state.retryAt = null
        state.lastError = null
        if (choice == "remote") {
            state.localOffset = remote.offset
            state.dirty = false
            state.lastSuccessAt = System.currentTimeMillis()
        } else {
            state.dirty = state.localOffset != remote.offset
        }
        return state
    }
}

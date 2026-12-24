package io.legado.core.txt

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

data class TxtLanManifest(
    val transferId: String,
    val bookUuid: String,
    val name: String,
    val size: Long,
    val fileHash: String,
    val contentHash: String,
    val encoding: String,
    val normalizeVersion: Int,
    val totalUnits: Int
)

data class TxtLanCatalog(
    val version: Int,
    val books: List<TxtLanManifest>
)

data class TxtLanDownloadResult(
    val mode: String,
    val path: Path,
    val size: Long
)

class TxtLanException(message: String) : RuntimeException(message)

class TxtLanClient(
    baseUrl: String,
    var token: String? = null,
    private val connectTimeout: Int = 10000,
    private val readTimeout: Int = 10000
) {
    private val baseUrl = baseUrl.trimEnd('/')

    fun pair(code: String): String {
        val response = request(
            "POST",
            "/lan/pair",
            body = """{"code":${gsonQuote(code)}}""",
            useToken = false
        )
        val obj = parseObject(response) ?: throw TxtLanException("invalid pair response")
        val value = obj.get("token")?.takeIf { it.isJsonPrimitive }?.asString
            ?: throw TxtLanException("missing token")
        token = value
        return value
    }

    fun catalog(since: Int? = null): TxtLanCatalog {
        val path = if (since == null) "/lan/catalog" else "/lan/catalog?since=$since"
        val obj = parseObject(request("GET", path))
            ?: throw TxtLanException("invalid catalog response")
        val books = mutableListOf<TxtLanManifest>()
        val array = obj.getAsJsonArray("books") ?: JsonArray()
        for (element in array) {
            if (element.isJsonObject) {
                parseManifest(element.asJsonObject)?.let { books.add(it) }
            }
        }
        return TxtLanCatalog(
            version = obj.get("version")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0,
            books = books
        )
    }

    fun download(
        transferId: String,
        destination: Path,
        manifest: TxtLanManifest? = null
    ): TxtLanDownloadResult {
        val expected = manifest ?: catalog().books.firstOrNull {
            it.transferId == transferId
        } ?: throw TxtLanException("transfer not found")
        if (expected.size < 0) throw TxtLanException("invalid manifest size")
        destination.parent?.let { Files.createDirectories(it) }
        val part = destination.resolveSibling(destination.fileName.toString() + ".part")
        var partSize = if (Files.exists(part)) Files.size(part) else 0L
        if (partSize > expected.size) {
            Files.deleteIfExists(part)
            partSize = 0L
        }
        if (partSize == expected.size) {
            verifyPart(part, expected)
            moveAtomic(part, destination)
            return TxtLanDownloadResult("verified", destination, expected.size)
        }
        val headers = mutableMapOf<String, String>()
        var mode = "full"
        if (partSize > 0) {
            headers["Range"] = "bytes=$partSize-"
            headers["If-Range"] = "\"${expected.fileHash}\""
            mode = "resumed"
        }
        val connection = openConnection(
            "GET",
            "/lan/books/${java.net.URLEncoder.encode(transferId, "UTF-8")}",
            headers
        )
        try {
            val status = connection.responseCode
            val etag = connection.getHeaderField("ETag")?.trim('"')
            if (status == 206) {
                if (mode != "resumed") throw TxtLanException("unexpected partial response")
                val contentRange = connection.getHeaderField("Content-Range") ?: ""
                if (!contentRange.startsWith("bytes $partSize-")) {
                    throw TxtLanException("unexpected range start")
                }
                if (etag != null && etag != expected.fileHash) {
                    throw TxtLanException("etag mismatch")
                }
            } else if (status == 200) {
                mode = "full"
                if (etag != null && etag != expected.fileHash) {
                    throw TxtLanException("etag mismatch")
                }
            } else {
                val message = readError(connection)
                throw TxtLanException("HTTP $status: $message")
            }
            val append = status == 206
            connection.inputStream.use { input ->
                FileOutputStream(part.toFile(), append).use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }
        try {
            verifyPart(part, expected)
        } catch (error: Exception) {
            Files.deleteIfExists(part)
            throw error
        }
        moveAtomic(part, destination)
        return TxtLanDownloadResult(mode, destination, expected.size)
    }

    private fun verifyPart(part: Path, manifest: TxtLanManifest) {
        if (!Files.exists(part)) throw TxtLanException("downloaded file missing")
        val data = Files.readAllBytes(part)
        if (data.size.toLong() != manifest.size) throw TxtLanException("size mismatch")
        if (sha256Hex(data) != manifest.fileHash) throw TxtLanException("file hash mismatch")
        val charset = runCatching { Charset.forName(manifest.encoding) }.getOrNull()
            ?: throw TxtLanException("unknown encoding")
        val raw = TxtLocation.strictDecode(data, charset)
            ?: throw TxtLanException("strict decode failed")
        if (manifest.contentHash.isNotEmpty() &&
            TxtLocation.contentHashV1(raw) != manifest.contentHash
        ) {
            throw TxtLanException("content hash mismatch")
        }
        if (raw.length != manifest.totalUnits) {
            throw TxtLanException("total units mismatch")
        }
    }

    private fun moveAtomic(source: Path, target: Path) {
        try {
            Files.move(
                source,
                target,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun request(
        method: String,
        path: String,
        body: String? = null,
        useToken: Boolean = true,
        headers: Map<String, String> = emptyMap()
    ): String {
        val connection = openConnection(method, path, headers, useToken)
        try {
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (status !in 200..299) {
                throw TxtLanException("HTTP $status: ${errorCode(text)}")
            }
            return text
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(
        method: String,
        path: String,
        headers: Map<String, String> = emptyMap(),
        useToken: Boolean = true
    ): HttpURLConnection {
        val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = connectTimeout
        connection.readTimeout = readTimeout
        if (useToken) {
            val value = token ?: throw TxtLanException("missing token")
            connection.setRequestProperty("Authorization", "Bearer $value")
        }
        headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        return connection
    }

    private fun readError(connection: HttpURLConnection): String {
        return runCatching {
            connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull() ?: ""
    }

    private fun errorCode(body: String): String {
        return parseObject(body)?.get("code")?.takeIf { it.isJsonPrimitive }?.asString
            ?: "ERROR"
    }

    private fun parseObject(text: String): JsonObject? {
        return runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
    }

    private fun parseManifest(obj: JsonObject): TxtLanManifest? {
        return runCatching {
            fun str(name: String): String? {
                val el = obj.get(name) ?: return null
                if (!el.isJsonPrimitive || !el.asJsonPrimitive.isString) return null
                return el.asString
            }
            fun long(name: String): Long? {
                val el = obj.get(name) ?: return null
                if (!el.isJsonPrimitive || !el.asJsonPrimitive.isNumber) return null
                return el.asLong
            }
            TxtLanManifest(
                transferId = str("transferId") ?: return null,
                bookUuid = str("bookUuid") ?: "",
                name = str("name") ?: "",
                size = long("size") ?: return null,
                fileHash = str("fileHash") ?: return null,
                contentHash = str("contentHash") ?: return null,
                encoding = str("encoding") ?: "utf-8",
                normalizeVersion = long("normalizeVersion")?.toInt() ?: 1,
                totalUnits = long("totalUnits")?.toInt() ?: 0
            )
        }.getOrNull()
    }

    private fun gsonQuote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) }
}

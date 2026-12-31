package yuedu.app

import com.google.gson.Gson
import com.google.gson.JsonParser
import yuedu.LibraryRepository
import yuedu.Rules
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

// LAN transfer: a one-time session started from the bookshelf. The sender hosts an HTTPS server
// with an ephemeral self-signed certificate; its fingerprint and session id travel in the QR text.
// The receiver must present the session id, the sender's user must approve, and a downloaded file
// is only imported after size + raw digest + canonical edition are verified.

internal const val LAN_DISCOVERY_PORT = 41988
private val lanGson = Gson()

data class LanItem(val edition: String, val title: String, val units: Int, val bytes: Long, val rawSha: String)

class LanException(message: String) : Exception(message)

data class LanUri(val host: String, val port: Int, val sid: String, val fp: String, val expiresAt: Long) {
    fun text(): String = "yuedu-lan://v1?h=$host&p=$port&s=$sid&f=$fp&e=${expiresAt / 1000}"
    companion object {
        private val sidRe = Regex("[0-9a-f]{16}")
        private val fpRe = Regex("[0-9a-f]{64}")
        fun parse(raw: String): LanUri? {
            val t = raw.trim()
            if (!t.startsWith("yuedu-lan://v1?")) return null
            val map = t.substringAfter("?").split("&").mapNotNull { kv ->
                val i = kv.indexOf('=')
                if (i <= 0) null else kv.substring(0, i) to kv.substring(i + 1)
            }.toMap()
            val host = map["h"]?.trim().orEmpty()
            val port = map["p"]?.trim()?.toIntOrNull() ?: return null
            val sid = map["s"]?.trim()?.lowercase().orEmpty()
            val fp = map["f"]?.trim()?.lowercase().orEmpty()
            val e = map["e"]?.trim()?.toLongOrNull() ?: return null
            if (host.isEmpty() || port !in 1..65535 || !sidRe.matches(sid) || !fpRe.matches(fp) || e <= 0) return null
            return LanUri(host, port, sid, fp, e * 1000)
        }
    }
}

internal fun lanHex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
internal fun lanSha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

private fun lanSha256File(f: File): String {
    val d = MessageDigest.getInstance("SHA-256")
    FileInputStream(f).use { inp ->
        val buf = ByteArray(65536)
        while (true) {
            val n = inp.read(buf)
            if (n < 0) break
            if (n > 0) d.update(buf, 0, n)
        }
    }
    return lanHex(d.digest())
}

private fun randomHex(bytes: Int): String {
    val b = ByteArray(bytes)
    SecureRandom().nextBytes(b)
    return lanHex(b)
}

// Minimal DER writer for a self-signed P-256 certificate (no extensions): issuer/subject CN=Yuedu LAN.
private fun derTag(tag: Int, content: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(tag)
    val n = content.size
    when {
        n < 0x80 -> out.write(n)
        n < 0x100 -> { out.write(0x81); out.write(n) }
        else -> { out.write(0x82); out.write(n ushr 8); out.write(n and 0xff) }
    }
    out.write(content)
    return out.toByteArray()
}

private fun derCat(vararg parts: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    for (p in parts) out.write(p)
    return out.toByteArray()
}

private fun derSeq(vararg parts: ByteArray): ByteArray = derTag(0x30, derCat(*parts))
private fun derSet(vararg parts: ByteArray): ByteArray = derTag(0x31, derCat(*parts))
private fun derOid(vararg bytes: Int): ByteArray = derTag(0x06, ByteArray(bytes.size) { bytes[it].toByte() })

private fun derInt(raw: ByteArray): ByteArray {
    var b = raw.dropWhile { it == 0.toByte() }.toByteArray()
    if (b.isEmpty()) b = byteArrayOf(0)
    if (b[0].toInt() and 0x80 != 0) b = byteArrayOf(0) + b
    return derTag(0x02, b)
}

private fun derUtc(ms: Long): ByteArray {
    val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    c.timeInMillis = ms
    val s = String.format(
        Locale.US, "%02d%02d%02d%02d%02d%02dZ",
        c.get(Calendar.YEAR) % 100, c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
        c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND)
    )
    return derTag(0x17, s.toByteArray(Charsets.US_ASCII))
}

private class LanTls(val context: SSLContext, val fingerprint: String)

private fun makeServerTls(): LanTls {
    val kpg = KeyPairGenerator.getInstance("EC")
    kpg.initialize(ECGenParameterSpec("secp256r1"))
    val kp = kpg.generateKeyPair()
    val name = derSeq(derSet(derSeq(derOid(0x55, 0x04, 0x03), derTag(0x0C, "Yuedu LAN".toByteArray(Charsets.UTF_8)))))
    val alg = derSeq(derOid(0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x04, 0x03, 0x02))
    val now = System.currentTimeMillis()
    val validity = derSeq(derUtc(now - 86_400_000L), derUtc(now + 365L * 86_400_000L))
    val serial = derInt(byteArrayOf(1) + ByteArray(8) { SecureRandom().nextInt(256).toByte() })
    val tbs = derSeq(
        derTag(0xA0, derInt(byteArrayOf(2))),
        serial, alg, name, validity, name, kp.public.encoded
    )
    val signer = Signature.getInstance("SHA256withECDSA")
    signer.initSign(kp.private)
    signer.update(tbs)
    val sig = signer.sign()
    val certDer = derSeq(tbs, alg, derTag(0x03, byteArrayOf(0) + sig))
    val cert = CertificateFactory.getInstance("X.509")
        .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
    val pass = charArrayOf('y', 'u', 'e', 'd', 'u')
    val ks = KeyStore.getInstance("PKCS12")
    ks.load(null, null)
    ks.setKeyEntry("yuedu-lan", kp.private, pass, arrayOf(cert))
    val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
    kmf.init(ks, pass)
    val ctx = SSLContext.getInstance("TLS")
    ctx.init(kmf.keyManagers, null, null)
    return LanTls(ctx, lanHex(lanSha256(certDer)))
}

private fun pinnedFactory(fp: String): SSLSocketFactory {
    val expected = fp.lowercase()
    val tm = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val c = chain.firstOrNull() ?: throw CertificateException("无证书")
            if (lanHex(lanSha256(c.encoded)) != expected) throw CertificateException("证书指纹不一致")
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    val ctx = SSLContext.getInstance("TLS")
    ctx.init(null, arrayOf<TrustManager>(tm), SecureRandom())
    return ctx.socketFactory
}

private fun lanLocalAddress(): String {
    val out = ArrayList<String>()
    runCatching {
        for (ni in NetworkInterface.getNetworkInterfaces()) {
            if (!ni.isUp || ni.isLoopback) continue
            for (a in ni.inetAddresses) {
                if (a is Inet4Address && a.isSiteLocalAddress) a.hostAddress?.let { out.add(it) }
            }
        }
    }
    return out.firstOrNull() ?: runCatching { InetAddress.getLocalHost().hostAddress }.getOrNull() ?: "127.0.0.1"
}

private fun lanReadLine(inp: InputStream): String? {
    val sb = StringBuilder()
    while (true) {
        val c = inp.read()
        if (c < 0) return if (sb.isEmpty()) null else sb.toString()
        if (c == '\n'.code) return sb.toString().trimEnd('\r')
        sb.append(c.toChar())
        if (sb.length > 8192) return null
    }
}

class LanHost(
    private val repo: LibraryRepository,
    private val name: String,
    private val onChanged: () -> Unit,
    private val ttlMs: Long = 180_000L,
    private val announce: Boolean = true
) {
    @Volatile var port: Int = 0; private set
    @Volatile var sid: String = ""; private set
    @Volatile var fp: String = ""; private set
    @Volatile var uri: String = ""; private set
    @Volatile var expiresAt: Long = 0; private set
    @Volatile var phase: String = "waiting"; private set // waiting | request | connected | expired | closed
    @Volatile var peerIp: String = ""; private set
    @Volatile var lastSent: String = ""; private set
    @Volatile var items: List<LanItem> = emptyList(); private set
    @Volatile private var approved = false
    @Volatile private var denied = false
    @Volatile private var closed = false
    private var generation = 0
    private var server: SSLServerSocket? = null
    private val sockets = CopyOnWriteArrayList<Socket>()
    private var disco: DatagramSocket? = null

    val shortFp: String get() = fp.take(8).uppercase().chunked(4).joinToString("-")

    fun start() {
        val tls = makeServerTls()
        val srv = tls.context.serverSocketFactory.createServerSocket(0, 8, InetAddress.getByName("0.0.0.0")) as SSLServerSocket
        srv.needClientAuth = false
        server = srv
        port = srv.localPort
        fp = tls.fingerprint
        sid = randomHex(8)
        approved = false; denied = false; closed = false
        phase = "waiting"; peerIp = ""; lastSent = ""
        expiresAt = System.currentTimeMillis() + ttlMs
        uri = LanUri(lanLocalAddress(), port, sid, fp, expiresAt).text()
        items = repo.shelf().mapNotNull { row ->
            val p = row.path ?: return@mapNotNull null
            val f = File(p)
            if (!f.isFile || f.length() <= 0) return@mapNotNull null
            LanItem(row.editionId, row.title, row.units, f.length(), lanSha256File(f))
        }
        val gen = ++generation
        thread(isDaemon = true, name = "yuedu-lan-accept") {
            while (gen == generation && !closed && !srv.isClosed) {
                try {
                    val s = srv.accept()
                    sockets.add(s)
                    thread(isDaemon = true, name = "yuedu-lan-conn") { handle(s, gen) }
                } catch (e: Exception) {
                    if (closed || gen != generation) break
                }
            }
        }
        thread(isDaemon = true, name = "yuedu-lan-keepalive") {
            val d = if (announce) runCatching { DatagramSocket().apply { broadcast = true } }.getOrNull() else null
            if (d != null && disco == null) disco = d
            var lastAnnounce = 0L
            while (gen == generation && !closed) {
                try {
                    val now = System.currentTimeMillis()
                    if ((phase == "waiting" || phase == "request" || phase == "connected") && now > expiresAt) {
                        phase = "expired"; stopServer(); onChanged()
                    }
                    if (d != null && now - lastAnnounce > 800 && (phase == "waiting" || phase == "request") && now <= expiresAt) {
                        lastAnnounce = now
                        val pkt = ("{\"app\":\"yuedu-lan\",\"v\":1,\"port\":$port,\"sid\":\"$sid\",\"fp\":\"$fp\"," +
                            "\"e\":${expiresAt / 1000},\"name\":${lanGson.toJson(name)}}").toByteArray(Charsets.UTF_8)
                        for (addr in listOf("255.255.255.255", "127.0.0.1")) runCatching {
                            d.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(addr), LAN_DISCOVERY_PORT))
                        }
                    }
                    Thread.sleep(200)
                } catch (e: Exception) {
                    if (closed || gen != generation) break
                }
            }
            if (d != null && disco === d) runCatching { d.close() }
        }
        onChanged()
    }

    fun approve() {
        if (phase != "request") return
        approved = true; denied = false; phase = "connected"
        expiresAt = System.currentTimeMillis() + 15 * 60_000L
        onChanged()
    }

    fun deny() {
        denied = true; peerIp = ""; phase = "waiting"
        expiresAt = System.currentTimeMillis() + ttlMs
        onChanged()
    }

    fun close() {
        if (closed) return
        closed = true; phase = "closed"
        stopServer()
        onChanged()
    }

    private fun stopServer() {
        generation++
        runCatching { server?.close() }
        server = null
        runCatching { sockets.forEach { it.close() } }
        sockets.clear()
    }

    private fun handle(raw: Socket, gen: Int) {
        try {
            val s = raw as SSLSocket
            s.soTimeout = 15_000
            s.startHandshake()
            val inp = BufferedInputStream(s.getInputStream())
            val line = lanReadLine(inp) ?: return
            val parts = line.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].substringBefore('?')
            val headers = HashMap<String, String>()
            while (true) {
                val h = lanReadLine(inp) ?: break
                if (h.isEmpty()) break
                val i = h.indexOf(':')
                if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            }
            val out = s.getOutputStream()
            fun json(code: Int, body: String) {
                val b = body.toByteArray(Charsets.UTF_8)
                out.write(("HTTP/1.1 $code OK\r\nContent-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: ${b.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                out.write(b)
                out.flush()
            }
            if (sid.isEmpty() || headers["x-lan-session"] != sid) { json(403, "{\"status\":\"auth\"}"); return }
            if (System.currentTimeMillis() > expiresAt) { json(410, "{\"status\":\"expired\"}"); return }
            val clientIp = s.inetAddress?.hostAddress ?: ""
            when {
                method == "GET" && path == "/v1/lan/hello" -> {
                    if (phase == "waiting") { peerIp = clientIp; phase = "request"; onChanged() }
                    json(200, "{\"name\":${lanGson.toJson(name)}}")
                }
                method == "GET" && path == "/v1/lan/shelf" -> {
                    if (denied) { json(403, "{\"status\":\"denied\"}"); return }
                    if (!approved) { json(403, "{\"status\":\"pending\"}"); return }
                    peerIp = clientIp
                    json(200, lanGson.toJson(mapOf("items" to items)))
                }
                method == "GET" && path.startsWith("/v1/lan/file/") -> {
                    if (!approved) { json(403, "{\"status\":\"pending\"}"); return }
                    val ed = path.removePrefix("/v1/lan/file/")
                    val item = items.firstOrNull { it.edition == ed }
                    val file = item?.let { repo.localPath(it.edition)?.let { p -> File(p) } }
                    if (item == null || file == null || !file.isFile || file.length() != item.bytes) {
                        json(404, "{\"status\":\"missing\"}"); return
                    }
                    lastSent = item.title
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n" +
                        "Content-Length: ${item.bytes}\r\nX-Lan-Sha256: ${item.rawSha}\r\n" +
                        "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                    FileInputStream(file).use { fin ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = fin.read(buf)
                            if (n < 0) break
                            if (n > 0) out.write(buf, 0, n)
                        }
                    }
                    out.flush()
                    onChanged()
                }
                else -> json(404, "{\"status\":\"notfound\"}")
            }
        } catch (e: Exception) {
            // Aborted transfer or bad client: connection is dropped, nothing is stored.
        } finally {
            sockets.remove(raw)
            runCatching { raw.close() }
        }
    }
}

class LanClient(val uri: LanUri) {
    private val factory = pinnedFactory(uri.fp)

    private fun open(path: String, readTimeout: Int = 15_000): HttpsURLConnection {
        val c = URL("https://${uri.host}:${uri.port}$path").openConnection() as HttpsURLConnection
        c.sslSocketFactory = factory
        c.hostnameVerifier = HostnameVerifier { _, _ -> true }
        c.connectTimeout = 4000
        c.readTimeout = readTimeout
        c.instanceFollowRedirects = false
        c.setRequestProperty("X-Lan-Session", uri.sid)
        return c
    }

    fun hello(): String {
        val c = open("/v1/lan/hello")
        try {
            val code = c.responseCode
            val text = (if (code == 200) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code != 200) throw LanException("连接失败（HTTP $code）")
            return runCatching { JsonParser.parseString(text).asJsonObject.get("name")?.asString }.getOrNull().orEmpty()
        } finally { c.disconnect() }
    }

    // Returns (items, "ok") or (empty, "pending" | "denied" | "auth" | "expired" | "http<code>").
    fun shelf(): Pair<List<LanItem>, String> {
        val c = open("/v1/lan/shelf")
        try {
            val code = c.responseCode
            val text = (if (code == 200) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code == 200) {
                val arr = JsonParser.parseString(text).asJsonObject.getAsJsonArray("items")
                return arr.map { lanGson.fromJson(it, LanItem::class.java) } to "ok"
            }
            val st = runCatching { JsonParser.parseString(text).asJsonObject.get("status")?.asString }.getOrNull().orEmpty()
            return emptyList<LanItem>() to when (code) {
                403 -> st.ifEmpty { "pending" }
                410 -> "expired"
                else -> "http$code"
            }
        } finally { c.disconnect() }
    }

    fun download(edition: String, dest: File, progress: (Long, Long) -> Unit = { _, _ -> }): Pair<Long, String> {
        val c = open("/v1/lan/file/$edition", 30_000)
        try {
            val code = c.responseCode
            if (code != 200) throw LanException("下载失败（HTTP $code）")
            val total = c.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            c.inputStream.use { inp ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        if (n > 0) { out.write(buf, 0, n); digest.update(buf, 0, n); done += n; progress(done, total) }
                    }
                }
            }
            return done to lanHex(digest.digest())
        } finally { c.disconnect() }
    }
}

data class LanFound(
    val host: String, val name: String, val port: Int, val sid: String, val fp: String,
    val expiresAt: Long, val seenAt: Long
) {
    val shortFp: String get() = fp.take(8).uppercase().chunked(4).joinToString("-")
    fun uri(): String = LanUri(host, port, sid, fp, expiresAt).text()
}

class LanDiscovery(private val onChanged: () -> Unit) {
    @Volatile var found: List<LanFound> = emptyList(); private set
    private var socket: DatagramSocket? = null
    @Volatile private var running = false

    fun start() {
        if (running) return
        val s = runCatching { DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(LAN_DISCOVERY_PORT)) } }.getOrNull() ?: return
        running = true
        socket = s
        thread(isDaemon = true, name = "yuedu-lan-discover") {
            val buf = ByteArray(2048)
            while (running) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    val text = String(p.data, p.offset, p.length, Charsets.UTF_8)
                    val o = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: continue
                    if (o.get("app")?.asString != "yuedu-lan" || o.get("v")?.asInt != 1) continue
                    val port = o.get("port")?.asInt ?: continue
                    val sid = o.get("sid")?.asString ?: continue
                    val fp = o.get("fp")?.asString ?: continue
                    val e = o.get("e")?.asLong ?: continue
                    val name = o.get("name")?.asString.orEmpty()
                    val host = p.address?.hostAddress ?: continue
                    val now = System.currentTimeMillis()
                    if (e * 1000 < now) continue
                    val item = LanFound(host, name, port, sid, fp, e * 1000, now)
                    found = found.filter { !(it.host == host && it.port == port) && now - it.seenAt < 6000 } + item
                    onChanged()
                } catch (e: Exception) {
                    if (!running) break
                }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
        if (found.isNotEmpty()) { found = emptyList(); onChanged() }
    }
}

class LanReceiver(private val onChanged: () -> Unit) {
    @Volatile var phase: String = "idle"; private set // idle | connecting | connected | error
    @Volatile var message: String = ""; private set
    @Volatile var hostName: String = ""; private set
    @Volatile var hostFp: String = ""; private set
    @Volatile var items: List<LanItem> = emptyList(); private set
    @Volatile var pulling: Boolean = false; private set
    @Volatile var pullTitle: String = ""; private set
    @Volatile var pullPercent: Int = -1; private set
    @Volatile var lastResult: String = ""; private set
    private val discovery = LanDiscovery(onChanged)
    val found: List<LanFound> get() = discovery.found
    @Volatile private var client: LanClient? = null
    @Volatile private var connectGen = 0

    fun startDiscovery() = discovery.start()
    fun stopDiscovery() = discovery.stop()

    fun connect(raw: String) {
        val u = LanUri.parse(raw)
        if (u == null) { connectGen++; phase = "error"; message = "配对码无效"; onChanged(); return }
        if (u.expiresAt < System.currentTimeMillis()) {
            connectGen++; phase = "error"; message = "配对码已过期，请让对方重新打开「发送」"; onChanged(); return
        }
        val myGen = ++connectGen
        client = null
        phase = "connecting"; message = "正在连接 ${u.host}，等待对方确认…"; hostName = ""; hostFp = u.fp; items = emptyList(); lastResult = ""
        onChanged()
        thread(isDaemon = true, name = "yuedu-lan-connect") {
            try {
                val c = LanClient(u)
                val nm = c.hello()
                var list: List<LanItem>? = null
                while (myGen == connectGen) {
                    val (items, st) = c.shelf()
                    if (st == "ok") { list = items; break }
                    if (st == "denied") throw LanException("对方拒绝了连接")
                    if (st == "expired") throw LanException("配对码已过期")
                    if (st == "auth") throw LanException("配对码已失效")
                    if (st.startsWith("http")) throw LanException("连接失败（HTTP ${st.removePrefix("http")}）")
                    if (System.currentTimeMillis() > u.expiresAt + 5000) throw LanException("对方未确认，配对码已过期")
                    Thread.sleep(400)
                }
                if (myGen != connectGen) return@thread
                client = c
                hostName = nm
                hostFp = u.fp
                items = list ?: emptyList()
                phase = "connected"
                message = ""
                onChanged()
            } catch (e: Exception) {
                if (myGen == connectGen) { phase = "error"; message = e.message ?: "连接失败"; onChanged() }
            }
        }
    }

    fun disconnect() {
        connectGen++
        client = null
        phase = "idle"; message = ""; hostName = ""; hostFp = ""; items = emptyList(); lastResult = ""
        onChanged()
    }

    fun close() {
        connectGen++
        client = null
        discovery.stop()
    }

    fun pull(item: LanItem, repo: LibraryRepository, rules: Rules, onConfirm: (String, String) -> Boolean, onDone: (String) -> Unit) {
        val c = client ?: return
        if (pulling) return
        pulling = true; pullTitle = item.title; pullPercent = 0; lastResult = ""
        onChanged()
        thread(isDaemon = true, name = "yuedu-lan-pull") {
            var temp: File? = null
            var result = ""
            try {
                val dir = File(repo.root, "tmp").apply { mkdirs() }
                val f = File(dir, "lan-" + UUID.randomUUID() + ".part")
                temp = f
                val (len, sha) = c.download(item.edition, f) { done, total ->
                    val p = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                    if (p != pullPercent) { pullPercent = p; onChanged() }
                }
                if (len != item.bytes) throw LanException("大小不一致，未导入")
                if (!sha.equals(item.rawSha, true)) throw LanException("原文摘要不一致，未导入")
                val res = repo.importTxt(f, title = item.title, encoding = null, rules = rules, confirm = { s, e -> onConfirm(s, e) })
                if (res.edition != item.edition || res.bytes != item.bytes) {
                    if (!res.reused) runCatching { repo.removeFromShelf(res.bookId) }
                    throw LanException("版本摘要不一致，未导入")
                }
                result = if(res.repaired) "已修复：《${item.title}》" else if (res.reused) "已在书架：《${item.title}》" else "已接收：《${item.title}》（${res.units} 单位）"
            } catch (e: Exception) {
                result = "接收失败：${e.message ?: "传输中断"}"
            } finally {
                runCatching { temp?.delete() }
                pulling = false; pullPercent = -1; lastResult = result
                onChanged()
                onDone(result)
            }
        }
    }
}

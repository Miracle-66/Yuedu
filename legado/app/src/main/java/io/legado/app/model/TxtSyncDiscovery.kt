package io.legado.app.model

import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object TxtSyncDiscovery {
    const val PORT = 8787
    const val TOKEN = "yuedu-local"
    private const val HEALTH_PATH = "/v1/health"

    fun discover(preferredUrls: List<String> = emptyList()): String? {
        val candidates = LinkedHashSet<String>()
        preferredUrls.forEach { raw ->
            val url = raw.trim().trimEnd('/')
            if (url.startsWith("http://") || url.startsWith("https://")) {
                candidates.add(url)
            }
        }
        val prefixes = localSubnetPrefixes()
        for (prefix in prefixes) {
            for (i in 1..254) {
                candidates.add("http://$prefix$i:$PORT")
            }
        }
        if (candidates.isEmpty()) return null
        val executor = Executors.newFixedThreadPool(32)
        try {
            val completion = ExecutorCompletionService<String?>(executor)
            var pending = 0
            for (url in candidates) {
                completion.submit(Callable {
                    if (isYueduSyncService(url)) url else null
                })
                pending++
            }
            val deadline = System.currentTimeMillis() + 6000
            while (pending > 0) {
                val remainingMs = deadline - System.currentTimeMillis()
                if (remainingMs <= 0) break
                val future = completion.poll(remainingMs, TimeUnit.MILLISECONDS) ?: break
                pending--
                val found = runCatching { future.get() }.getOrNull()
                if (found != null) return found
            }
            return null
        } finally {
            executor.shutdownNow()
        }
    }

    private fun localSubnetPrefixes(): List<String> {
        val prefixes = LinkedHashSet<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addresses = nif.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is Inet4Address && !address.isLoopbackAddress &&
                        address.isSiteLocalAddress
                    ) {
                        val parts = address.hostAddress?.split(".")
                        if (parts != null && parts.size == 4) {
                            prefixes.add("${parts[0]}.${parts[1]}.${parts[2]}.")
                        }
                    }
                }
            }
        }
        return prefixes.sortedBy { if (it.startsWith("192.168.")) 0 else 1 }
    }

    private fun isYueduSyncService(baseUrl: String): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(baseUrl.trimEnd('/') + HEALTH_PATH)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 500
                readTimeout = 500
                useCaches = false
            }
            if (connection.responseCode != 200) return false
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            body.contains("yuedu-sync")
        } catch (_: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }
}

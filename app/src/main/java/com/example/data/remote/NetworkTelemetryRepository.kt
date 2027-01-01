package com.example.data.remote

import com.example.data.model.PublicIpInfo
import com.example.data.model.VpnGateServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * Performs real network lookups:
 * - Live public IP & geolocation via ipwho.is (fallback ipify)
 * - Live public volunteer VPN server directory from VPNGate API
 * - Real TCP/HTTPS latency ping measurement
 * - Real HTTP download speed test via Cloudflare speed endpoint
 */
class NetworkTelemetryRepository {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun fetchPublicIp(): PublicIpInfo = withContext(Dispatchers.IO) {
        // Primary: ipwho.is (HTTPS, free, returns IP + city + country + ISP)
        val primaryResult = runCatching {
            val request = Request.Builder()
                .url("https://ipwho.is/")
                .addHeader("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                if (!json.optBoolean("success", true)) {
                    error(json.optString("message", "Lookup failed"))
                }
                val conn = json.optJSONObject("connection")
                PublicIpInfo(
                    ip = json.optString("ip"),
                    city = json.optString("city"),
                    country = json.optString("country"),
                    countryCode = json.optString("country_code"),
                    isp = conn?.optString("isp").orEmpty().ifBlank {
                        conn?.optString("org").orEmpty()
                    },
                    isLoading = false
                )
            }
        }
        if (primaryResult.isSuccess && primaryResult.getOrNull()?.ip?.isNotBlank() == true) {
            return@withContext primaryResult.getOrThrow()
        }

        // Fallback: ipify (IP only)
        val fallbackResult = runCatching {
            val request = Request.Builder()
                .url("https://api.ipify.org?format=json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val json = JSONObject(response.body?.string().orEmpty())
                PublicIpInfo(
                    ip = json.optString("ip"),
                    isLoading = false
                )
            }
        }
        fallbackResult.getOrElse {
            PublicIpInfo(
                isLoading = false,
                error = "تعذّر جلب عنوان IP"
            )
        }
    }

    /**
     * Fetches the live public VPNGate server list (CSV with Base64 .ovpn configs).
     */
    suspend fun fetchVpnGateServers(favoriteIps: Set<String>): Result<List<VpnGateServer>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("https://www.vpngate.net/api/iphone/")
                    .addHeader("User-Agent", "MANOVPN-Android/1.0")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    val rawCsv = response.body?.string().orEmpty()
                    parseVpnGateCsv(rawCsv, favoriteIps)
                }
            }
        }

    private fun parseVpnGateCsv(rawCsv: String, favoriteIps: Set<String>): List<VpnGateServer> {
        val result = mutableListOf<VpnGateServer>()
        val lines = rawCsv.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("*") && !it.startsWith("#") }

        for (line in lines) {
            val cols = line.split(",")
            if (cols.size < 15) continue
            val hostName = cols[0].trim()
            val ip = cols[1].trim()
            if (ip.isBlank() || !ip.contains(".")) continue

            val score = cols[2].trim().toIntOrNull() ?: 0
            val ping = cols[3].trim().toIntOrNull() ?: 999
            val speedBps = cols[4].trim().toLongOrNull() ?: 0L
            val countryLong = cols[5].trim()
            val countryShort = cols[6].trim().uppercase()
            val sessions = cols[7].trim().toIntOrNull() ?: 0
            val uptimeMs = cols[8].trim().toLongOrNull() ?: 0L
            val logType = cols[11].trim()
            val operator = cols[12].trim()
            val ovpnBase64 = cols[14].trim()

            if (ovpnBase64.length < 100) continue

            result.add(
                VpnGateServer(
                    hostName = hostName,
                    ip = ip,
                    score = score,
                    apiPingMs = ping,
                    speedMbps = speedBps / 1_000_000.0,
                    countryLong = countryLong,
                    countryShort = countryShort,
                    numVpnSessions = sessions,
                    uptimeHours = uptimeMs / 3_600_000L,
                    logType = logType,
                    operator = operator,
                    ovpnBase64 = ovpnBase64,
                    isFavorite = favoriteIps.contains(ip)
                )
            )
        }

        // Keep top 60 sorted by quality score for responsive scrolling and real pings
        return result.sortedByDescending { it.score }.take(60)
    }

    /**
     * Measures real HTTPS HEAD/GET round-trip latency to a DoH endpoint in milliseconds.
     */
    suspend fun measureDohLatency(dohUrl: String): Int? = withContext(Dispatchers.IO) {
        runCatching {
            val startNs = System.nanoTime()
            val request = Request.Builder()
                .url(dohUrl)
                .head()
                .build()
            client.newCall(request).execute().use {
                // Any HTTP response (even 400/405) proves full TCP + TLS + HTTP RTT
                ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            }
        }.getOrNull()
    }

    /**
     * Measures real TCP connection latency to a server IP (port 443 fallback 1194/80).
     */
    suspend fun measureTcpPing(ip: String, port: Int = 443, timeoutMs: Int = 2500): Int? =
        withContext(Dispatchers.IO) {
            runCatching {
                val startNs = System.nanoTime()
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(ip, port), timeoutMs)
                }
                ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            }.getOrNull()
        }

    /**
     * Measures real HTTP download throughput using a 2 MB Cloudflare speed-test payload.
     */
    suspend fun measureDownloadMbps(bytesToFetch: Long = 2_000_000L): Double? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("https://speed.cloudflare.com/__down?bytes=$bytesToFetch")
                    .build()
                val startNs = System.nanoTime()
                var totalRead = 0L
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val stream = response.body?.byteStream() ?: return@use null
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = stream.read(buf)
                        if (read == -1) break
                        totalRead += read
                    }
                    val elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0
                    if (elapsedSec <= 0.01 || totalRead <= 0L) null
                    else (totalRead * 8.0 / 1_000_000.0) / elapsedSec
                }
            }.getOrNull()
        }

    /**
     * Measures real DNS resolution time through the OS/active VPN tunnel.
     */
    suspend fun measureSystemDnsLatencyMs(hostname: String = "example.com"): Int? =
        withContext(Dispatchers.IO) {
            runCatching {
                val startNs = System.nanoTime()
                java.net.InetAddress.getAllByName("$hostname")
                ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            }.getOrNull()
        }
}

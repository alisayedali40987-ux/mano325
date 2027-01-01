package com.example.data.remote

import android.os.Build
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

data class WarpCredentials(
    val deviceId: String,
    val privateKey: String,
    val publicKey: String,
    val peerPublicKey: String,
    val addressV4: String,
    val addressV6: String,
    val defaultEndpoint: String
) {
    fun buildWireGuardConfig(
        endpoint: String,
        dnsServers: String = "1.1.1.1, 1.0.0.1",
        excludedApps: Set<String> = emptySet(),
        keepaliveSeconds: Int = 25
    ): String {
        val v4 = if (addressV4.contains("/")) addressV4 else "$addressV4/32"
        val v6 = if (addressV6.isNotBlank()) {
            if (addressV6.contains("/")) addressV6 else "$addressV6/128"
        } else ""
        val addressLine = if (v6.isNotBlank()) "$v4, $v6" else v4
        val safeEndpoint = endpoint.ifBlank { defaultEndpoint.ifBlank { "engage.cloudflareclient.com:2408" } }

        return buildString {
            appendLine("[Interface]")
            appendLine("PrivateKey = $privateKey")
            appendLine("Address = $addressLine")
            appendLine("DNS = $dnsServers")
            appendLine("MTU = 1280")
            if (excludedApps.isNotEmpty()) {
                appendLine("ExcludedApplications = ${excludedApps.joinToString(", ")}")
            }
            appendLine()
            appendLine("[Peer]")
            appendLine("PublicKey = $peerPublicKey")
            appendLine("AllowedIPs = 0.0.0.0/0, ::/0")
            appendLine("Endpoint = $safeEndpoint")
            appendLine("PersistentKeepalive = ${keepaliveSeconds.coerceIn(15, 120)}")
        }
    }
}

/**
 * Registers a real Curve25519 WireGuard keypair with Cloudflare WARP's public registration API
 * so MANOVPN can establish a full-device encrypted WireGuard tunnel (0.0.0.0/0) that genuinely
 * changes the device's public IP with zero manual configuration.
 */
class WarpRegistrationRepository {

    companion object {
        private const val REG_URL = "https://api.cloudflareclient.com/v0a2158/reg"
        private const val CF_CLIENT_VERSION = "a-6.10-2158"
        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun registerNewDevice(): Result<WarpCredentials> = withContext(Dispatchers.IO) {
        runCatching {
            // Generate genuine Curve25519 WireGuard keypair using wireguard-android crypto
            val keyPair = KeyPair()
            val privateKeyB64 = keyPair.privateKey.toBase64()
            val publicKeyB64 = keyPair.publicKey.toBase64()

            val installId = UUID.randomUUID().toString().replace("-", "").take(22)
            val pseudoFcm = "$installId:APA91b" +
                UUID.randomUUID().toString().replace("-", "") +
                UUID.randomUUID().toString().replace("-", "")

            val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }

            val payload = JSONObject().apply {
                put("key", publicKeyB64)
                put("install_id", installId)
                put("fcm_token", pseudoFcm)
                put("tos", isoFormat.format(Date()))
                put("model", "Android ${Build.MODEL}")
                put("serial_number", installId)
                put("locale", Locale.getDefault().toString())
            }

            val request = Request.Builder()
                .url(REG_URL)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .addHeader("CF-Client-Version", CF_CLIENT_VERSION)
                .addHeader("User-Agent", "okhttp/4.10.0")
                .addHeader("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val msg = when (response.code) {
                        429 -> "تم تجاوز حد التسجيل مؤقتاً، حاول بعد دقيقة."
                        else -> "تعذّر تفعيل اتصال تغيير IP (خطأ ${response.code})."
                    }
                    error(msg)
                }

                val json = JSONObject(rawBody)
                val deviceId = json.optString("id")
                val config = json.optJSONObject("config")
                    ?: error("استجابة الخادم غير مكتملة.")
                val peers = config.optJSONArray("peers")
                    ?: error("لم يتم استلام بيانات خادم WireGuard.")
                val firstPeer = peers.optJSONObject(0)
                    ?: error("لم يتم استلام بيانات خادم WireGuard.")
                val peerPublicKey = firstPeer.optString("public_key")
                val endpointObj = firstPeer.optJSONObject("endpoint")
                val endpointHost = endpointObj?.optString("host").orEmpty()
                    .ifBlank { "engage.cloudflareclient.com:2408" }

                val iface = config.optJSONObject("interface")
                val addresses = iface?.optJSONObject("addresses")
                val addressV4 = addresses?.optString("v4").orEmpty().ifBlank { "172.16.0.2" }
                val addressV6 = addresses?.optString("v6").orEmpty()

                if (peerPublicKey.isBlank()) {
                    error("مفتاح الخادم مفقود.")
                }

                WarpCredentials(
                    deviceId = deviceId,
                    privateKey = privateKeyB64,
                    publicKey = publicKeyB64,
                    peerPublicKey = peerPublicKey,
                    addressV4 = addressV4,
                    addressV6 = addressV6,
                    defaultEndpoint = endpointHost
                )
            }
        }
    }
}

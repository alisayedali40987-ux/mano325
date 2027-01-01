package com.example.data.model

enum class TunnelMode {
    WARP_FULL,
    DOH_ENCRYPTED,
    WIREGUARD_FULL
}

sealed class VpnConnectionState {
    data object Disconnected : VpnConnectionState()
    data class Connecting(
        val serverName: String,
        val mode: TunnelMode
    ) : VpnConnectionState()
    data class Connected(
        val serverName: String,
        val protocolLabel: String,
        val mode: TunnelMode,
        val connectedAtMillis: Long,
        val serverIp: String,
        val countryFlag: String
    ) : VpnConnectionState()
    data object Disconnecting : VpnConnectionState()
    data class Error(val message: String) : VpnConnectionState()
}

data class WarpEndpoint(
    val id: String,
    val nameAr: String,
    val subtitleAr: String,
    val hostPort: String,
    val hostIp: String,
    val flagEmoji: String,
    val pingMs: Int? = null
)

object BuiltInWarpEndpoints {
    val all: List<WarpEndpoint> = listOf(
        WarpEndpoint(
            id = "warp_auto",
            nameAr = "خادم WARP التلقائي",
            subtitleAr = "منفذ 2408 · أسرع توجيه عالمي",
            hostPort = "engage.cloudflareclient.com:2408",
            hostIp = "162.159.192.1",
            flagEmoji = "⚡"
        ),
        WarpEndpoint(
            id = "warp_192_2408",
            nameAr = "نقطة Cloud-A (ألعاب)",
            subtitleAr = "162.159.192.1:2408 · بنج منخفض",
            hostPort = "162.159.192.1:2408",
            hostIp = "162.159.192.1",
            flagEmoji = "🎮"
        ),
        WarpEndpoint(
            id = "warp_193_500",
            nameAr = "نقطة Cloud-B (تجاوز الحظر)",
            subtitleAr = "162.159.193.1:500 · منفذ بديل",
            hostPort = "162.159.193.1:500",
            hostIp = "162.159.193.1",
            flagEmoji = "🌐"
        ),
        WarpEndpoint(
            id = "warp_195_1701",
            nameAr = "نقطة Cloud-C (مستقر)",
            subtitleAr = "162.159.195.1:1701 · منفذ 1701",
            hostPort = "162.159.195.1:1701",
            hostIp = "162.159.195.1",
            flagEmoji = "🛡️"
        ),
        WarpEndpoint(
            id = "warp_188_2408",
            nameAr = "نقطة Edge-1 (أوروبا/عام)",
            subtitleAr = "188.114.96.1:2408 · مسار بديل",
            hostPort = "188.114.96.1:2408",
            hostIp = "188.114.96.1",
            flagEmoji = "🇪🇺"
        ),
        WarpEndpoint(
            id = "warp_188_4500",
            nameAr = "نقطة Edge-2 (منفذ 4500)",
            subtitleAr = "188.114.97.1:4500 · متوافق مع الواي فاي",
            hostPort = "188.114.97.1:4500",
            hostIp = "188.114.97.1",
            flagEmoji = "🚀"
        )
    )

    fun byId(id: String): WarpEndpoint = all.firstOrNull { it.id == id } ?: all.first()
}

data class DohServer(
    val id: String,
    val nameAr: String,
    val provider: String,
    val regionAr: String,
    val countryFlag: String,
    val dohUrl: String,
    val ipAddress: String,
    val blocksAds: Boolean,
    val privacyNoteAr: String,
    val pingMs: Int? = null
)

object BuiltInDohServers {
    val all: List<DohServer> = listOf(
        DohServer(
            id = "cloudflare",
            nameAr = "كلاود فلير السريع",
            provider = "Cloudflare",
            regionAr = "عالمي · Anycast",
            countryFlag = "🌐",
            dohUrl = "https://1.1.1.1/dns-query",
            ipAddress = "1.1.1.1",
            blocksAds = false,
            privacyNoteAr = "أعلى سرعة استجابة بدون تسجيل"
        ),
        DohServer(
            id = "adguard",
            nameAr = "أد جارد (مانع إعلانات)",
            provider = "AdGuard",
            regionAr = "أوروبا · قبرص",
            countryFlag = "🛡️",
            dohUrl = "https://dns.adguard-dns.com/dns-query",
            ipAddress = "94.140.14.14",
            blocksAds = true,
            privacyNoteAr = "حجب الإعلانات والمتعقبات تلقائياً"
        ),
        DohServer(
            id = "quad9",
            nameAr = "كواد 9 (حماية أمنية)",
            provider = "Quad9",
            regionAr = "سويسرا · زيوريخ",
            countryFlag = "🇨🇭",
            dohUrl = "https://dns.quad9.net/dns-query",
            ipAddress = "9.9.9.9",
            blocksAds = false,
            privacyNoteAr = "حظر المواقع الضارة والتصيد"
        ),
        DohServer(
            id = "google",
            nameAr = "جوجل العام",
            provider = "Google",
            regionAr = "الولايات المتحدة",
            countryFlag = "🇺🇸",
            dohUrl = "https://dns.google/dns-query",
            ipAddress = "8.8.8.8",
            blocksAds = false,
            privacyNoteAr = "استقرار عالٍ وانتشار عالمي"
        ),
        DohServer(
            id = "mullvad",
            nameAr = "مولفاد للخصوصية",
            provider = "Mullvad",
            regionAr = "السويد · ستوكهولم",
            countryFlag = "🇸🇪",
            dohUrl = "https://adblock.dns.mullvad.net/dns-query",
            ipAddress = "194.242.2.3",
            blocksAds = true,
            privacyNoteAr = "خصوصية مشددة مع حجب المتعقبات"
        ),
        DohServer(
            id = "controld",
            nameAr = "كنترول دي",
            provider = "Control D",
            regionAr = "كندا · تورونتو",
            countryFlag = "🇨🇦",
            dohUrl = "https://freedns.controld.com/p2",
            ipAddress = "76.76.2.2",
            blocksAds = true,
            privacyNoteAr = "تصفية الإعلانات وبرمجيات التتبع"
        ),
        DohServer(
            id = "cleanbrowsing",
            nameAr = "كلين براوزنج الآمن",
            provider = "CleanBrowsing",
            regionAr = "الولايات المتحدة",
            countryFlag = "🇺🇸",
            dohUrl = "https://doh.cleanbrowsing.org/doh/security-filter/",
            ipAddress = "185.228.168.9",
            blocksAds = false,
            privacyNoteAr = "فلترة البرمجيات الخبيثة والتصيد"
        )
    )

    fun byId(id: String): DohServer = all.firstOrNull { it.id == id } ?: all.first()
}

data class VpnGateServer(
    val hostName: String,
    val ip: String,
    val score: Int,
    val apiPingMs: Int,
    val measuredPingMs: Int? = null,
    val speedMbps: Double,
    val countryLong: String,
    val countryShort: String,
    val numVpnSessions: Int,
    val uptimeHours: Long,
    val logType: String,
    val operator: String,
    val ovpnBase64: String,
    val isFavorite: Boolean = false
) {
    val flagEmoji: String
        get() = countryCodeToEmoji(countryShort)

    val displayPing: Int
        get() = measuredPingMs ?: apiPingMs
}

data class PublicIpInfo(
    val ip: String = "",
    val city: String = "",
    val country: String = "",
    val countryCode: String = "",
    val isp: String = "",
    val isLoading: Boolean = false,
    val error: String? = null
) {
    val flagEmoji: String
        get() = if (countryCode.length == 2) countryCodeToEmoji(countryCode) else "🌐"
}

data class VpnRuntimeStats(
    val queriesEncrypted: Long = 0L,
    val trackersBlocked: Long = 0L,
    val rxBytesPerSec: Long = 0L,
    val txBytesPerSec: Long = 0L,
    val totalRxBytes: Long = 0L,
    val totalTxBytes: Long = 0L,
    val durationSeconds: Long = 0L,
    val speedHistoryRx: List<Long> = emptyList()
)

data class SpeedTestResult(
    val isRunning: Boolean = false,
    val statusLabel: String = "",
    val dnsLatencyMs: Int? = null,
    val httpLatencyMs: Int? = null,
    val downloadMbps: Double? = null,
    val testedAtMillis: Long? = null,
    val error: String? = null
)

data class InstalledAppItem(
    val packageName: String,
    val appName: String,
    val isExcluded: Boolean
)

fun countryCodeToEmoji(countryCode: String): String {
    if (countryCode.length != 2) return "🌐"
    val upper = countryCode.uppercase()
    val first = Character.codePointAt(upper, 0) - 0x41 + 0x1F1E6
    val second = Character.codePointAt(upper, 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

fun formatBytesSpeed(bytesPerSec: Long): String {
    return when {
        bytesPerSec >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / 1_048_576.0)
        bytesPerSec >= 1_024L -> String.format(java.util.Locale.US, "%.0f KB/s", bytesPerSec / 1_024.0)
        else -> "$bytesPerSec B/s"
    }
}

fun formatBytesTotal(bytes: Long): String {
    return when {
        bytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
        bytes >= 1_024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1_024.0)
        else -> "$bytes B"
    }
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) {
        String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}

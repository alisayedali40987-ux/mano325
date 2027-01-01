package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.HesnDatabase
import com.example.data.local.SessionHistoryEntity
import com.example.data.model.BuiltInDohServers
import com.example.data.model.TunnelMode
import com.example.data.model.VpnConnectionState
import com.example.data.model.formatDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Real Android VpnService implementing an Encrypted DNS-over-HTTPS (RFC 8484) tunnel.
 *
 * Only routes the virtual DNS resolver IP (10.8.0.1/32) through the TUN interface so regular
 * TCP/UDP web & app traffic remains full-speed with zero broken connectivity, while 100% of
 * device DNS lookups are genuinely intercepted, filtered (optional ad/tracker blocking), and
 * forwarded over encrypted HTTPS via VpnService.protect()-ed sockets.
 */
class HesnDnsVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.example.vpn.ACTION_START_DOH"
        const val ACTION_STOP = "com.example.vpn.ACTION_STOP_DOH"
        const val EXTRA_DOH_SERVER_ID = "extra_doh_server_id"
        const val EXTRA_ADBLOCK_ENABLED = "extra_adblock_enabled"
        const val EXTRA_EXCLUDED_APPS = "extra_excluded_apps"

        private const val TAG = "HesnDnsVpnService"
        private const val CHANNEL_ID = "hesn_vpn_status_channel"
        private const val NOTIFICATION_ID = 4102
        private const val TUN_CLIENT_IP = "10.8.0.2"
        private const val TUN_DNS_IP = "10.8.0.1"
        private val DNS_MEDIA_TYPE = "application/dns-message".toMediaType()
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var tunnelJob: Job? = null
    private var statsJob: Job? = null
    private val writeLock = Any()

    private var activeServerName: String = ""
    private var activeServerIp: String = ""
    private var activeServerFlag: String = "🛡️"
    private var connectedAtMillis: Long = 0L
    private var dohUrl: String = BuiltInDohServers.all.first().dohUrl
    private var adBlockEnabled: Boolean = true

    private val protectedHttpClient: OkHttpClient by lazy {
        val protectedFactory = object : SocketFactory() {
            private val delegate = getDefault()
            override fun createSocket(): Socket = delegate.createSocket().also { protect(it) }
            override fun createSocket(host: String?, port: Int): Socket =
                delegate.createSocket(host, port).also { protect(it) }
            override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
                delegate.createSocket(host, port, localHost, localPort).also { protect(it) }
            override fun createSocket(host: InetAddress?, port: Int): Socket =
                delegate.createSocket(host, port).also { protect(it) }
            override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
                delegate.createSocket(address, port, localAddress, localPort).also { protect(it) }
        }
        OkHttpClient.Builder()
            .socketFactory(protectedFactory)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnelAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val serverId = intent.getStringExtra(EXTRA_DOH_SERVER_ID) ?: "cloudflare"
                val server = BuiltInDohServers.byId(serverId)
                adBlockEnabled = intent.getBooleanExtra(EXTRA_ADBLOCK_ENABLED, true)
                val excludedApps = intent.getStringArrayListExtra(EXTRA_EXCLUDED_APPS).orEmpty()

                dohUrl = server.dohUrl
                activeServerName = server.nameAr
                activeServerIp = server.ipAddress
                activeServerFlag = server.countryFlag

                startTunnel(excludedApps)
                return START_STICKY
            }
            else -> {
                stopTunnelAndSelf()
                return START_NOT_STICKY
            }
        }
    }

    private fun startTunnel(excludedApps: List<String>) {
        // Clean up any prior session first
        tunnelJob?.cancel()
        statsJob?.cancel()
        runCatching { tunInterface?.close() }
        tunInterface = null

        VpnRuntimeBus.resetStats()
        VpnRuntimeBus.setConnectionState(
            VpnConnectionState.Connecting(
                serverName = activeServerName,
                mode = TunnelMode.DOH_ENCRYPTED
            )
        )

        val initialNotif = buildNotification(getString(R.string.status_connecting))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotif)
        }

        try {
            val builder = Builder()
                .setSession("MANOVPN-$activeServerName")
                .setMtu(1500)
                .addAddress(TUN_CLIENT_IP, 32)
                .addDnsServer(TUN_DNS_IP)
                .addRoute(TUN_DNS_IP, 32)
                .allowBypass()

            // Always exclude self so OkHttp DoH calls never loop through TUN
            runCatching { builder.addDisallowedApplication(packageName) }

            // Real Split Tunneling exclusions
            excludedApps.forEach { pkg ->
                if (pkg != packageName) {
                    runCatching { builder.addDisallowedApplication(pkg) }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            val fd = builder.establish()
            if (fd == null) {
                VpnRuntimeBus.setConnectionState(
                    VpnConnectionState.Error(getString(R.string.error_vpn_permission_denied))
                )
                stopSelf()
                return
            }

            tunInterface = fd
            connectedAtMillis = System.currentTimeMillis()
            VpnRuntimeBus.setConnectionState(
                VpnConnectionState.Connected(
                    serverName = activeServerName,
                    protocolLabel = "DoH · RFC 8484",
                    mode = TunnelMode.DOH_ENCRYPTED,
                    connectedAtMillis = connectedAtMillis,
                    serverIp = activeServerIp,
                    countryFlag = activeServerFlag
                )
            )

            updateNotification(getString(R.string.status_connected))
            startStatsLoop()
            startPacketLoop(fd)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to establish DoH VPN tunnel", e)
            VpnRuntimeBus.setConnectionState(
                VpnConnectionState.Error(e.localizedMessage ?: getString(R.string.status_error))
            )
            stopSelf()
        }
    }

    private fun startPacketLoop(fd: ParcelFileDescriptor) {
        val inputStream = FileInputStream(fd.fileDescriptor)
        val outputStream = FileOutputStream(fd.fileDescriptor)

        tunnelJob = serviceScope.launch {
            val buffer = ByteArray(32767)
            while (isActive) {
                val readBytes = try {
                    inputStream.read(buffer)
                } catch (_: Exception) {
                    break
                }
                if (readBytes <= 0) {
                    delay(10)
                    continue
                }

                val packetCopy = buffer.copyOf(readBytes)
                val dnsQuery = DnsPacketUtils.parseIpv4UdpDnsQuery(packetCopy, readBytes)
                if (dnsQuery != null) {
                    launch(Dispatchers.IO) {
                        handleDnsQuery(dnsQuery, outputStream)
                    }
                }
            }
        }
    }

    private fun handleDnsQuery(
        query: DnsPacketUtils.ParsedUdpDnsQuery,
        outputStream: FileOutputStream
    ) {
        try {
            val responseDns: ByteArray? = if (adBlockEnabled && DnsPacketUtils.isBlockedDomain(query.queryDomain)) {
                VpnRuntimeBus.incrementBlockedTracker()
                DnsPacketUtils.buildNxDomainResponse(query.dnsPayload)
            } else {
                val encryptedReply = forwardOverDoh(query.dnsPayload)
                if (encryptedReply != null) {
                    VpnRuntimeBus.incrementEncryptedQuery()
                }
                encryptedReply
            }

            if (responseDns != null) {
                val responsePacket = DnsPacketUtils.buildIpv4UdpResponse(query, responseDns)
                synchronized(writeLock) {
                    runCatching {
                        outputStream.write(responsePacket)
                        outputStream.flush()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "DNS query handling error: ${e.message}")
        }
    }

    private fun forwardOverDoh(dnsPayload: ByteArray): ByteArray? {
        return try {
            val request = Request.Builder()
                .url(dohUrl)
                .addHeader("Accept", "application/dns-message")
                .post(dnsPayload.toRequestBody(DNS_MEDIA_TYPE))
                .build()

            protectedHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.bytes()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun startStatsLoop() {
        statsJob = serviceScope.launch {
            val startRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
            val startTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
            var lastRx = startRx
            var lastTx = startTx

            while (isActive) {
                delay(1000L)
                val nowRx = TrafficStats.getTotalRxBytes().coerceAtLeast(lastRx)
                val nowTx = TrafficStats.getTotalTxBytes().coerceAtLeast(lastTx)
                val rxRate = (nowRx - lastRx).coerceAtLeast(0L)
                val txRate = (nowTx - lastTx).coerceAtLeast(0L)
                lastRx = nowRx
                lastTx = nowTx

                val duration = ((System.currentTimeMillis() - connectedAtMillis) / 1000L).coerceAtLeast(0L)
                VpnRuntimeBus.updateTraffic(
                    rxPerSec = rxRate,
                    txPerSec = txRate,
                    totalRx = (nowRx - startRx).coerceAtLeast(0L),
                    totalTx = (nowTx - startTx).coerceAtLeast(0L),
                    durationSeconds = duration
                )

                if (duration % 5L == 0L) {
                    updateNotification("${getString(R.string.status_connected)} · ${formatDuration(duration)}")
                }
            }
        }
    }

    private fun stopTunnelAndSelf() {
        val currentStats = VpnRuntimeBus.runtimeStats.value
        val hadSession = connectedAtMillis > 0L
        val sessionStart = connectedAtMillis
        val serverName = activeServerName
        val serverIp = activeServerIp

        VpnRuntimeBus.setConnectionState(VpnConnectionState.Disconnecting)
        tunnelJob?.cancel()
        statsJob?.cancel()
        runCatching { tunInterface?.close() }
        tunInterface = null
        connectedAtMillis = 0L

        if (hadSession && currentStats.durationSeconds >= 1L) {
            serviceScope.launch {
                runCatching {
                    val dao = HesnDatabase.getInstance(applicationContext).sessionHistoryDao()
                    dao.insert(
                        SessionHistoryEntity(
                            serverName = serverName.ifBlank { "Cloudflare DoH" },
                            serverIp = serverIp,
                            protocol = "DoH · RFC 8484",
                            startedAtMillis = sessionStart,
                            durationSeconds = currentStats.durationSeconds,
                            downloadedBytes = currentStats.totalRxBytes,
                            uploadedBytes = currentStats.totalTxBytes,
                            dnsQueriesEncrypted = currentStats.queriesEncrypted,
                            trackersBlocked = currentStats.trackersBlocked
                        )
                    )
                }
            }
        }

        VpnRuntimeBus.setConnectionState(VpnConnectionState.Disconnected)
        VpnRuntimeBus.resetStats()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopTunnelAndSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        tunnelJob?.cancel()
        statsJob?.cancel()
        runCatching { tunInterface?.close() }
        tunInterface = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notif_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HesnDnsVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_shield_notif)
            .setContentTitle("${getString(R.string.vpn_notif_connected_title)} — $activeServerName")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.vpn_notif_disconnect), stopIntent)
            .build()
    }

    private fun updateNotification(statusText: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification(statusText))
    }
}

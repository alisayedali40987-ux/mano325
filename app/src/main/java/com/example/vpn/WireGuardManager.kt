package com.example.vpn

import android.content.Context
import android.util.Log
import com.example.data.local.HesnDatabase
import com.example.data.local.SessionHistoryEntity
import com.example.data.model.TunnelMode
import com.example.data.model.VpnConnectionState
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

/**
 * Real full-device WireGuard VPN manager powered by the official com.wireguard.android:tunnel GoBackend.
 */
object WireGuardManager {
    private const val TAG = "WireGuardManager"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var backend: GoBackend? = null
    private var activeTunnel: Tunnel? = null
    private var statsJob: Job? = null
    private var activeName: String = ""
    private var activeEndpoint: String = ""
    private var connectedAtMillis: Long = 0L

    private fun getBackend(context: Context): GoBackend {
        return backend ?: synchronized(this) {
            backend ?: GoBackend(context.applicationContext).also { backend = it }
        }
    }

    fun isValidConfigText(rawConfig: String): Boolean {
        val trimmed = rawConfig.trim()
        if (!trimmed.contains("[Interface]", ignoreCase = true) ||
            !trimmed.contains("[Peer]", ignoreCase = true)
        ) {
            return false
        }
        return runCatching {
            Config.parse(ByteArrayInputStream(trimmed.toByteArray(Charsets.UTF_8)))
            true
        }.getOrDefault(false)
    }

    fun extractEndpointHost(rawConfig: String): String {
        return rawConfig.lineSequence()
            .firstOrNull { it.trim().startsWith("Endpoint", ignoreCase = true) }
            ?.substringAfter("=", "")
            ?.trim()
            ?: ""
    }

    suspend fun connect(
        context: Context,
        profileName: String,
        rawConfig: String,
        excludedApps: Set<String>,
        mode: TunnelMode = TunnelMode.WIREGUARD_FULL,
        protocolLabel: String = "WireGuard · Full Tunnel",
        countryFlag: String = "⚡"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sanitizedName = sanitizeTunnelName(profileName)
            VpnRuntimeBus.resetStats()
            VpnRuntimeBus.setConnectionState(
                VpnConnectionState.Connecting(
                    serverName = profileName,
                    mode = mode
                )
            )

            // Inject excluded apps if user configured Split Tunneling
            val configTextWithExclusions = injectExcludedApps(rawConfig, excludedApps)
            val parsedConfig = Config.parse(
                ByteArrayInputStream(configTextWithExclusions.toByteArray(Charsets.UTF_8))
            )

            val tunnel = object : Tunnel {
                override fun getName(): String = sanitizedName
                override fun onStateChange(newState: Tunnel.State) {
                    Log.d(TAG, "WireGuard tunnel '$sanitizedName' state -> $newState")
                }
            }

            val wgBackend = getBackend(context)
            wgBackend.setState(tunnel, Tunnel.State.UP, parsedConfig)

            activeTunnel = tunnel
            activeName = profileName
            activeEndpoint = extractEndpointHost(rawConfig)
            connectedAtMillis = System.currentTimeMillis()

            VpnRuntimeBus.setConnectionState(
                VpnConnectionState.Connected(
                    serverName = profileName,
                    protocolLabel = protocolLabel,
                    mode = mode,
                    connectedAtMillis = connectedAtMillis,
                    serverIp = activeEndpoint.ifBlank { "WireGuard Peer" },
                    countryFlag = countryFlag
                )
            )

            startStatsPolling(wgBackend, tunnel)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "WireGuard connect error", e)
            VpnRuntimeBus.setConnectionState(
                VpnConnectionState.Error(e.localizedMessage ?: "تعذّر تشغيل نفق WireGuard")
            )
            Result.failure(e)
        }
    }

    suspend fun disconnect(context: Context) = withContext(Dispatchers.IO) {
        val tunnel = activeTunnel ?: return@withContext
        val currentStats = VpnRuntimeBus.runtimeStats.value
        val sessionStart = connectedAtMillis
        val nameSnapshot = activeName
        val endpointSnapshot = activeEndpoint

        VpnRuntimeBus.setConnectionState(VpnConnectionState.Disconnecting)
        statsJob?.cancel()
        runCatching {
            getBackend(context).setState(tunnel, Tunnel.State.DOWN, null)
        }
        activeTunnel = null
        connectedAtMillis = 0L

        if (sessionStart > 0L && currentStats.durationSeconds >= 1L) {
            runCatching {
                HesnDatabase.getInstance(context.applicationContext)
                    .sessionHistoryDao()
                    .insert(
                        SessionHistoryEntity(
                            serverName = nameSnapshot.ifBlank { "WireGuard" },
                            serverIp = endpointSnapshot,
                            protocol = "WireGuard · Full Tunnel",
                            startedAtMillis = sessionStart,
                            durationSeconds = currentStats.durationSeconds,
                            downloadedBytes = currentStats.totalRxBytes,
                            uploadedBytes = currentStats.totalTxBytes,
                            dnsQueriesEncrypted = 0L,
                            trackersBlocked = 0L
                        )
                    )
            }
        }

        VpnRuntimeBus.setConnectionState(VpnConnectionState.Disconnected)
        VpnRuntimeBus.resetStats()
    }

    fun isTunnelActive(): Boolean = activeTunnel != null

    private fun startStatsPolling(wgBackend: GoBackend, tunnel: Tunnel) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var lastRx = 0L
            var lastTx = 0L
            while (isActive && activeTunnel == tunnel) {
                delay(1000L)
                val stats = runCatching { wgBackend.getStatistics(tunnel) }.getOrNull() ?: continue
                val totalRx = stats.totalRx()
                val totalTx = stats.totalTx()
                val rxRate = (totalRx - lastRx).coerceAtLeast(0L)
                val txRate = (totalTx - lastTx).coerceAtLeast(0L)
                lastRx = totalRx
                lastTx = totalTx
                val duration = ((System.currentTimeMillis() - connectedAtMillis) / 1000L).coerceAtLeast(0L)
                VpnRuntimeBus.updateTraffic(
                    rxPerSec = rxRate,
                    txPerSec = txRate,
                    totalRx = totalRx,
                    totalTx = totalTx,
                    durationSeconds = duration
                )
            }
        }
    }

    private fun sanitizeTunnelName(raw: String): String {
        val clean = raw.replace(Regex("[^a-zA-Z0-9_-]"), "")
        return clean.ifBlank { "HesnWG" }.take(15)
    }

    private fun injectExcludedApps(rawConfig: String, excludedApps: Set<String>): String {
        if (excludedApps.isEmpty()) return rawConfig
        // Respect existing ExcludedApplications if user explicitly wrote it
        if (rawConfig.contains("ExcludedApplications", ignoreCase = true)) return rawConfig
        val exclusionLine = "ExcludedApplications = ${excludedApps.joinToString(", ")}"
        val lines = rawConfig.lines().toMutableList()
        val interfaceIdx = lines.indexOfFirst { it.trim().equals("[Interface]", ignoreCase = true) }
        if (interfaceIdx >= 0) {
            lines.add(interfaceIdx + 1, exclusionLine)
            return lines.joinToString("\n")
        }
        return rawConfig
    }
}

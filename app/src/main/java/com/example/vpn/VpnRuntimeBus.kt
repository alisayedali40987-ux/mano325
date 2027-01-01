package com.example.vpn

import com.example.data.model.VpnConnectionState
import com.example.data.model.VpnRuntimeStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-process reactive state bus bridging HesnDnsVpnService, WireGuardManager, and UI ViewModels.
 */
object VpnRuntimeBus {
    private val _connectionState = MutableStateFlow<VpnConnectionState>(VpnConnectionState.Disconnected)
    val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    private val _runtimeStats = MutableStateFlow(VpnRuntimeStats())
    val runtimeStats: StateFlow<VpnRuntimeStats> = _runtimeStats.asStateFlow()

    fun setConnectionState(state: VpnConnectionState) {
        _connectionState.value = state
    }

    fun resetStats() {
        _runtimeStats.value = VpnRuntimeStats()
    }

    fun incrementEncryptedQuery() {
        _runtimeStats.update { it.copy(queriesEncrypted = it.queriesEncrypted + 1) }
    }

    fun incrementBlockedTracker() {
        _runtimeStats.update {
            it.copy(
                queriesEncrypted = it.queriesEncrypted + 1,
                trackersBlocked = it.trackersBlocked + 1
            )
        }
    }

    fun updateTraffic(
        rxPerSec: Long,
        txPerSec: Long,
        totalRx: Long,
        totalTx: Long,
        durationSeconds: Long
    ) {
        _runtimeStats.update { current ->
            val nextHistory = (current.speedHistoryRx + rxPerSec).takeLast(24)
            current.copy(
                rxBytesPerSec = rxPerSec.coerceAtLeast(0L),
                txBytesPerSec = txPerSec.coerceAtLeast(0L),
                totalRxBytes = totalRx.coerceAtLeast(0L),
                totalTxBytes = totalTx.coerceAtLeast(0L),
                durationSeconds = durationSeconds.coerceAtLeast(0L),
                speedHistoryRx = nextHistory
            )
        }
    }
}

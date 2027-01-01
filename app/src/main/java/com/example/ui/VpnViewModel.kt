package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.VpnService
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.local.FavoriteRelayEntity
import com.example.data.local.HesnDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.local.SessionHistoryEntity
import com.example.data.local.UserPreferences
import com.example.data.local.WireGuardProfileEntity
import com.example.data.model.BuiltInDohServers
import com.example.data.model.BuiltInWarpEndpoints
import com.example.data.model.DohServer
import com.example.data.model.InstalledAppItem
import com.example.data.model.PublicIpInfo
import com.example.data.model.SpeedTestResult
import com.example.data.model.TunnelMode
import com.example.data.model.VpnConnectionState
import com.example.data.model.VpnGateServer
import com.example.data.model.VpnRuntimeStats
import com.example.data.model.WarpEndpoint
import com.example.data.remote.NetworkTelemetryRepository
import com.example.data.remote.WarpRegistrationRepository
import com.example.vpn.HesnDnsVpnService
import com.example.vpn.VpnRuntimeBus
import com.example.vpn.WireGuardManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class VpnViewModel(application: Application) : AndroidViewModel(application) {

    private val database = HesnDatabase.getInstance(application)
    private val wgDao = database.wireGuardProfileDao()
    private val historyDao = database.sessionHistoryDao()
    private val favoriteDao = database.favoriteRelayDao()
    private val prefsRepo = PreferencesRepository(application)
    private val networkRepo = NetworkTelemetryRepository()
    private val warpRepo = WarpRegistrationRepository()

    val connectionState: StateFlow<VpnConnectionState> = VpnRuntimeBus.connectionState
    val runtimeStats: StateFlow<VpnRuntimeStats> = VpnRuntimeBus.runtimeStats

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    val wireGuardProfiles: StateFlow<List<WireGuardProfileEntity>> = wgDao.getAllProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sessionHistory: StateFlow<List<SessionHistoryEntity>> = historyDao.getRecentSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteIps: StateFlow<List<String>> = favoriteDao.getFavoriteIps()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _warpEndpoints = MutableStateFlow(BuiltInWarpEndpoints.all)
    val warpEndpoints: StateFlow<List<WarpEndpoint>> = _warpEndpoints.asStateFlow()

    private val _isPingingWarp = MutableStateFlow(false)
    val isPingingWarp: StateFlow<Boolean> = _isPingingWarp.asStateFlow()

    private val _dohServers = MutableStateFlow(BuiltInDohServers.all)
    val dohServers: StateFlow<List<DohServer>> = _dohServers.asStateFlow()

    private val _isPingingDoh = MutableStateFlow(false)
    val isPingingDoh: StateFlow<Boolean> = _isPingingDoh.asStateFlow()

    private val _relayServers = MutableStateFlow<List<VpnGateServer>>(emptyList())
    val relayServers: StateFlow<List<VpnGateServer>> = _relayServers.asStateFlow()

    private val _isLoadingRelays = MutableStateFlow(false)
    val isLoadingRelays: StateFlow<Boolean> = _isLoadingRelays.asStateFlow()

    private val _relaysError = MutableStateFlow<String?>(null)
    val relaysError: StateFlow<String?> = _relaysError.asStateFlow()

    private val _publicIp = MutableStateFlow(PublicIpInfo(isLoading = true))
    val publicIp: StateFlow<PublicIpInfo> = _publicIp.asStateFlow()

    private val _originalIp = MutableStateFlow("")
    val originalIp: StateFlow<String> = _originalIp.asStateFlow()

    private val _speedTest = MutableStateFlow(SpeedTestResult())
    val speedTest: StateFlow<SpeedTestResult> = _speedTest.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        refreshPublicIp()
        // Data-saver friendly: only ping lightweight endpoint list lazily,
        // and never auto-download the multi-MB VPNGate CSV until user opens that tab.
    }

    fun ensureRelaysLoaded() {
        if (_relayServers.value.isEmpty() && !_isLoadingRelays.value) {
            fetchRelayServers()
        }
    }

    fun prepareVpnPermissionIntent(): Intent? {
        return VpnService.prepare(getApplication())
    }

    fun onToggleConnection() {
        when (connectionState.value) {
            is VpnConnectionState.Connected,
            is VpnConnectionState.Connecting -> disconnectActiveVpn()
            else -> connectSelectedVpn()
        }
    }

    fun connectSelectedVpn() {
        val prefs = preferences.value
        // Save real original IP right before bringing up a full tunnel
        if (connectionState.value !is VpnConnectionState.Connected && _publicIp.value.ip.isNotBlank()) {
            _originalIp.value = _publicIp.value.ip
        }

        viewModelScope.launch {
            when (prefs.selectedTunnelMode) {
                TunnelMode.WARP_FULL -> connectWarpInternal(prefs)
                TunnelMode.WIREGUARD_FULL -> {
                    val profile = wireGuardProfiles.value.firstOrNull { it.id == prefs.selectedWireGuardProfileId }
                        ?: wgDao.getById(prefs.selectedWireGuardProfileId)
                    if (profile != null) {
                        val result = WireGuardManager.connect(
                            context = getApplication(),
                            profileName = profile.name,
                            rawConfig = profile.rawConfig,
                            excludedApps = prefs.excludedApps,
                            mode = TunnelMode.WIREGUARD_FULL,
                            protocolLabel = "WireGuard · Full Tunnel",
                            countryFlag = "🔑"
                        )
                        if (result.isSuccess) {
                            refreshIpAfterHandshake()
                        } else {
                            _events.tryEmit(result.exceptionOrNull()?.localizedMessage ?: "تعذّر تشغيل WireGuard")
                        }
                    } else {
                        prefsRepo.setTunnelMode(TunnelMode.WARP_FULL)
                        connectWarpInternal(prefs)
                    }
                }
                TunnelMode.DOH_ENCRYPTED -> {
                    val chosenDoh = if (prefs.autoSelectFastest) {
                        _dohServers.value.filter { it.pingMs != null }.minByOrNull { it.pingMs ?: Int.MAX_VALUE }
                            ?: BuiltInDohServers.byId(prefs.selectedDohServerId)
                    } else {
                        BuiltInDohServers.byId(prefs.selectedDohServerId)
                    }
                    startDohService(chosenDoh.id, prefs.adBlockEnabled, prefs.excludedApps)
                }
            }
        }
    }

    private suspend fun connectWarpInternal(prefs: UserPreferences) {
        val endpoint = if (prefs.autoSelectFastest) {
            _warpEndpoints.value.filter { it.pingMs != null && it.pingMs > 0 }
                .minByOrNull { it.pingMs ?: Int.MAX_VALUE }
                ?: BuiltInWarpEndpoints.byId(prefs.selectedWarpEndpointId)
        } else {
            BuiltInWarpEndpoints.byId(prefs.selectedWarpEndpointId)
        }

        VpnRuntimeBus.setConnectionState(
            VpnConnectionState.Connecting(
                serverName = endpoint.nameAr,
                mode = TunnelMode.WARP_FULL
            )
        )

        val credentials = prefs.cachedWarpCredentials ?: run {
            val regResult = warpRepo.registerNewDevice()
            val newCreds = regResult.getOrNull()
            if (newCreds == null) {
                val errMsg = regResult.exceptionOrNull()?.localizedMessage
                    ?: "تعذّر تسجيل اتصال WARP لتغيير IP."
                VpnRuntimeBus.setConnectionState(VpnConnectionState.Error(errMsg))
                _events.tryEmit(errMsg)
                return
            }
            prefsRepo.saveWarpCredentials(newCreds)
            newCreds
        }

        val dnsServers = if (prefs.adBlockEnabled || prefs.dataSaverEnabled) {
            // AdGuard DNS blocks heavy video/banner ads & trackers to save mobile data
            "94.140.14.14, 94.140.15.15"
        } else {
            "1.1.1.1, 1.0.0.1"
        }

        val wgConfig = credentials.buildWireGuardConfig(
            endpoint = endpoint.hostPort,
            dnsServers = dnsServers,
            excludedApps = prefs.excludedApps,
            keepaliveSeconds = if (prefs.dataSaverEnabled) 60 else 25
        )

        val connectResult = WireGuardManager.connect(
            context = getApplication(),
            profileName = endpoint.nameAr,
            rawConfig = wgConfig,
            excludedApps = prefs.excludedApps,
            mode = TunnelMode.WARP_FULL,
            protocolLabel = "WireGuard · تغيير IP كامل",
            countryFlag = endpoint.flagEmoji
        )

        if (connectResult.isSuccess) {
            _events.tryEmit("تم تغيير الاتصال عبر ${endpoint.nameAr} — جارٍ تحديث IP...")
            refreshIpAfterHandshake()
        } else {
            _events.tryEmit(connectResult.exceptionOrNull()?.localizedMessage ?: "تعذّر الاتصال بخادم WARP")
        }
    }

    private fun refreshIpAfterHandshake() {
        viewModelScope.launch {
            delay(2200L)
            refreshPublicIp()
        }
    }

    private fun startDohService(
        serverId: String,
        adBlockEnabled: Boolean,
        excludedApps: Set<String>
    ) {
        val context = getApplication<Application>()
        val intent = Intent(context, HesnDnsVpnService::class.java).apply {
            action = HesnDnsVpnService.ACTION_START
            putExtra(HesnDnsVpnService.EXTRA_DOH_SERVER_ID, serverId)
            putExtra(HesnDnsVpnService.EXTRA_ADBLOCK_ENABLED, adBlockEnabled)
            putStringArrayListExtra(HesnDnsVpnService.EXTRA_EXCLUDED_APPS, ArrayList(excludedApps))
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun disconnectActiveVpn() {
        val context = getApplication<Application>()
        viewModelScope.launch {
            if (WireGuardManager.isTunnelActive()) {
                WireGuardManager.disconnect(context)
                delay(1000L)
                refreshPublicIp()
            } else {
                val stopIntent = Intent(context, HesnDnsVpnService::class.java).apply {
                    action = HesnDnsVpnService.ACTION_STOP
                }
                context.startService(stopIntent)
            }
        }
    }

    fun onVpnPermissionDenied() {
        val msg = getApplication<Application>().getString(R.string.error_vpn_permission_denied)
        VpnRuntimeBus.setConnectionState(VpnConnectionState.Error(msg))
        _events.tryEmit(msg)
    }

    fun selectWarpEndpoint(endpointId: String, reconnectIfActive: Boolean = true) {
        viewModelScope.launch {
            prefsRepo.selectWarpEndpoint(endpointId)
            if (reconnectIfActive && connectionState.value is VpnConnectionState.Connected) {
                if (WireGuardManager.isTunnelActive()) {
                    WireGuardManager.disconnect(getApplication())
                    delay(400L)
                } else {
                    val stopIntent = Intent(getApplication(), HesnDnsVpnService::class.java).apply {
                        action = HesnDnsVpnService.ACTION_STOP
                    }
                    getApplication<Application>().startService(stopIntent)
                    delay(400L)
                }
                connectWarpInternal(preferences.value.copy(selectedWarpEndpointId = endpointId, selectedTunnelMode = TunnelMode.WARP_FULL))
            }
        }
    }

    fun renewWarpIdentity() {
        viewModelScope.launch {
            if (WireGuardManager.isTunnelActive()) {
                WireGuardManager.disconnect(getApplication())
            }
            prefsRepo.clearWarpCredentials()
            val reg = warpRepo.registerNewDevice()
            reg.onSuccess { creds ->
                prefsRepo.saveWarpCredentials(creds)
                _events.tryEmit("تم تجديد مفتاح WARP وعنوان الاتصال بنجاح")
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "تعذّر تجديد المفتاح حالياً")
            }
        }
    }

    fun selectDohServer(serverId: String, reconnectIfActive: Boolean = true) {
        viewModelScope.launch {
            prefsRepo.selectDohServer(serverId)
            if (reconnectIfActive && connectionState.value is VpnConnectionState.Connected) {
                if (WireGuardManager.isTunnelActive()) {
                    WireGuardManager.disconnect(getApplication())
                }
                val prefs = preferences.value
                startDohService(serverId, prefs.adBlockEnabled, prefs.excludedApps)
            }
        }
    }

    fun selectWireGuardProfile(profileId: Int) {
        viewModelScope.launch {
            prefsRepo.selectWireGuardProfile(profileId)
        }
    }

    fun addWireGuardProfile(name: String, rawConfig: String): Boolean {
        val cleanName = name.trim().ifBlank { "WireGuard Server" }
        if (!WireGuardManager.isValidConfigText(rawConfig)) {
            _events.tryEmit(getApplication<Application>().getString(R.string.error_invalid_wg_config))
            return false
        }
        viewModelScope.launch {
            val endpoint = WireGuardManager.extractEndpointHost(rawConfig)
            val newId = wgDao.insert(
                WireGuardProfileEntity(
                    name = cleanName,
                    endpointHost = endpoint,
                    rawConfig = rawConfig.trim()
                )
            ).toInt()
            prefsRepo.selectWireGuardProfile(newId)
            _events.tryEmit(getApplication<Application>().getString(R.string.msg_profile_saved))
        }
        return true
    }

    fun deleteWireGuardProfile(profileId: Int) {
        viewModelScope.launch {
            wgDao.deleteById(profileId)
            if (preferences.value.selectedWireGuardProfileId == profileId) {
                prefsRepo.selectWarpEndpoint(preferences.value.selectedWarpEndpointId)
            }
        }
    }

    fun pingAllWarpEndpoints() {
        if (_isPingingWarp.value) return
        viewModelScope.launch {
            _isPingingWarp.value = true
            val current = _warpEndpoints.value
            val updated = current.map { ep ->
                async(Dispatchers.IO) {
                    val port = ep.hostPort.substringAfter(":", "443").toIntOrNull() ?: 443
                    // Measure real RTT via HTTPS/TCP reachability on Cloudflare edge
                    val ms = networkRepo.measureTcpPing(ep.hostIp, 443, 1800)
                        ?: networkRepo.measureTcpPing(ep.hostIp, port, 1800)
                    ep.copy(pingMs = ms ?: -1)
                }
            }.awaitAll()
            _warpEndpoints.value = updated
            _isPingingWarp.value = false
        }
    }

    fun pingAllDohServers() {
        if (_isPingingDoh.value) return
        viewModelScope.launch {
            _isPingingDoh.value = true
            val current = _dohServers.value
            val updated = current.map { server ->
                async(Dispatchers.IO) {
                    val ms = networkRepo.measureDohLatency(server.dohUrl)
                    server.copy(pingMs = ms)
                }
            }.awaitAll()
            _dohServers.value = updated
            _isPingingDoh.value = false
        }
    }

    fun fetchRelayServers() {
        if (_isLoadingRelays.value) return
        viewModelScope.launch {
            _isLoadingRelays.value = true
            _relaysError.value = null
            val favs = favoriteIps.value.toSet()
            val result = networkRepo.fetchVpnGateServers(favs)
            result.onSuccess { servers ->
                _relayServers.value = servers
            }.onFailure {
                _relaysError.value = getApplication<Application>().getString(R.string.error_network_fetch)
            }
            _isLoadingRelays.value = false
        }
    }

    fun pingRelayServer(ip: String) {
        viewModelScope.launch {
            val ms = networkRepo.measureTcpPing(ip, 443)
                ?: networkRepo.measureTcpPing(ip, 1194)
            _relayServers.update { list ->
                list.map { item ->
                    if (item.ip == ip) item.copy(measuredPingMs = ms ?: -1) else item
                }
            }
        }
    }

    fun toggleFavoriteRelay(server: VpnGateServer) {
        viewModelScope.launch {
            val isCurrentlyFav = server.isFavorite || favoriteIps.value.contains(server.ip)
            if (isCurrentlyFav) {
                favoriteDao.removeFavorite(server.ip)
            } else {
                favoriteDao.addFavorite(FavoriteRelayEntity(ip = server.ip, hostName = server.hostName))
            }
            _relayServers.update { list ->
                list.map { item ->
                    if (item.ip == server.ip) item.copy(isFavorite = !isCurrentlyFav) else item
                }
            }
        }
    }

    fun createOvpnShareIntent(server: VpnGateServer): Intent? {
        return runCatching {
            val context = getApplication<Application>()
            val decodedBytes = Base64.decode(server.ovpnBase64, Base64.DEFAULT)
            val configDir = File(context.cacheDir, "vpn_configs").apply { mkdirs() }
            val safeName = "manovpn_${server.countryShort.lowercase()}_${server.ip.replace(".", "_")}.ovpn"
            val ovpnFile = File(configDir, safeName)
            ovpnFile.writeBytes(decodedBytes)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                ovpnFile
            )
            _events.tryEmit(context.getString(R.string.msg_ovpn_exported))
            Intent(Intent.ACTION_SEND).apply {
                type = "application/x-openvpn-profile"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "MANOVPN - ${server.countryLong} (${server.ip})")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.onFailure {
            _events.tryEmit("تعذّر تجهيز ملف .ovpn")
        }.getOrNull()
    }

    fun refreshPublicIp(showMessage: Boolean = false) {
        viewModelScope.launch {
            _publicIp.update { it.copy(isLoading = true, error = null) }
            val info = networkRepo.fetchPublicIp()
            _publicIp.value = info
            if (connectionState.value !is VpnConnectionState.Connected && info.ip.isNotBlank() && _originalIp.value.isBlank()) {
                _originalIp.value = info.ip
            }
            if (showMessage && info.ip.isNotBlank()) {
                _events.tryEmit(getApplication<Application>().getString(R.string.msg_ip_refreshed))
            }
        }
    }

    fun runSpeedTest() {
        if (_speedTest.value.isRunning) return
        viewModelScope.launch {
            _speedTest.value = SpeedTestResult(isRunning = true, statusLabel = "قياس استجابة DNS...")
            val dnsMs = networkRepo.measureSystemDnsLatencyMs("cloudflare.com")

            _speedTest.update { it.copy(dnsLatencyMs = dnsMs, statusLabel = "قياس استجابة الخادم المشفر...") }
            val selectedDoh = BuiltInDohServers.byId(preferences.value.selectedDohServerId)
            val httpMs = networkRepo.measureDohLatency(selectedDoh.dohUrl)

            _speedTest.update { it.copy(httpLatencyMs = httpMs, statusLabel = "قياس سرعة التنزيل الفعلية...") }
            val testBytes = if (preferences.value.dataSaverEnabled) 512_000L else 2_000_000L
            val mbps = networkRepo.measureDownloadMbps(testBytes)

            _speedTest.value = SpeedTestResult(
                isRunning = false,
                statusLabel = "",
                dnsLatencyMs = dnsMs,
                httpLatencyMs = httpMs,
                downloadMbps = mbps,
                testedAtMillis = System.currentTimeMillis(),
                error = if (mbps == null && httpMs == null) "تعذّر إكمال الفحص. تحقق من الاتصال." else null
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            historyDao.clearAll()
        }
    }

    fun setAdBlockEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAdBlockEnabled(enabled) }
    }

    fun setDataSaverEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDataSaverEnabled(enabled) }
    }

    fun setAutoSelectFastest(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoSelectFastest(enabled) }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            _isLoadingApps.value = true
            val context = getApplication<Application>()
            val excluded = preferences.value.excludedApps
            val apps = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val resolveInfos = pm.queryIntentActivities(launcherIntent, 0)
                resolveInfos
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == context.packageName) return@mapNotNull null
                        val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
                        InstalledAppItem(
                            packageName = pkg,
                            appName = label,
                            isExcluded = excluded.contains(pkg)
                        )
                    }
                    .distinctBy { it.packageName }
                    .sortedBy { it.appName.lowercase() }
            }
            _installedApps.value = apps
            _isLoadingApps.value = false
        }
    }

    fun toggleExcludedApp(packageName: String) {
        viewModelScope.launch {
            prefsRepo.toggleExcludedApp(packageName)
            _installedApps.update { list ->
                list.map { app ->
                    if (app.packageName == packageName) app.copy(isExcluded = !app.isExcluded) else app
                }
            }
        }
    }
}

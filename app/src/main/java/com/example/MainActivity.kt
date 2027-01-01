package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.VpnConnectionState
import com.example.ui.VpnViewModel
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ServersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplitTunnelScreen
import com.example.ui.theme.HesnVpnTheme
import kotlinx.coroutines.flow.collectLatest

private object Routes {
    const val HOME = "home"
    const val SERVERS = "servers"
    const val DIAGNOSTICS = "diagnostics"
    const val SETTINGS = "settings"
    const val SPLIT_TUNNEL = "split_tunnel"
}

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val mainTabs = listOf(
    NavTab(Routes.HOME, R.string.nav_home, Icons.Rounded.Shield, Icons.Outlined.Shield),
    NavTab(Routes.SERVERS, R.string.nav_servers, Icons.Rounded.Dns, Icons.Outlined.Dns),
    NavTab(Routes.DIAGNOSTICS, R.string.nav_diagnostics, Icons.Rounded.Speed, Icons.Outlined.Speed),
    NavTab(Routes.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HesnVpnApp()
        }
    }
}

@Composable
private fun HesnVpnApp(viewModel: VpnViewModel = viewModel()) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val runtimeStats by viewModel.runtimeStats.collectAsStateWithLifecycle()
    val warpEndpoints by viewModel.warpEndpoints.collectAsStateWithLifecycle()
    val isPingingWarp by viewModel.isPingingWarp.collectAsStateWithLifecycle()
    val dohServers by viewModel.dohServers.collectAsStateWithLifecycle()
    val isPingingDoh by viewModel.isPingingDoh.collectAsStateWithLifecycle()
    val wireGuardProfiles by viewModel.wireGuardProfiles.collectAsStateWithLifecycle()
    val relayServers by viewModel.relayServers.collectAsStateWithLifecycle()
    val isLoadingRelays by viewModel.isLoadingRelays.collectAsStateWithLifecycle()
    val relaysError by viewModel.relaysError.collectAsStateWithLifecycle()
    val publicIp by viewModel.publicIp.collectAsStateWithLifecycle()
    val originalIp by viewModel.originalIp.collectAsStateWithLifecycle()
    val speedTest by viewModel.speedTest.collectAsStateWithLifecycle()
    val history by viewModel.sessionHistory.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val isLoadingApps by viewModel.isLoadingApps.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Real Android VPN permission dialog launcher
    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.connectSelectedVpn()
        } else {
            viewModel.onVpnPermissionDenied()
        }
    }

    // Android 13+ notification permission launcher (for foreground VPN status notification)
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val prepareIntent = viewModel.prepareVpnPermissionIntent()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.connectSelectedVpn()
        }
    }

    val handlePowerToggle: () -> Unit = {
        val isActive = connectionState is VpnConnectionState.Connected ||
            connectionState is VpnConnectionState.Connecting
        if (isActive) {
            viewModel.disconnectActiveVpn()
        } else {
            val needsNotifPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (needsNotifPermission) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                val prepareIntent = viewModel.prepareVpnPermissionIntent()
                if (prepareIntent != null) {
                    vpnPermissionLauncher.launch(prepareIntent)
                } else {
                    viewModel.connectSelectedVpn()
                }
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: Routes.HOME
    val showBottomOrRailNav = currentRoute != Routes.SPLIT_TUNNEL

    HesnVpnTheme(themeMode = preferences.themeMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (showBottomOrRailNav && !useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets.navigationBars,
                            tonalElevation = 0.dp
                        ) {
                            mainTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (!selected) {
                                            navController.navigate(tab.route) {
                                                popUpTo(Routes.HOME) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes), maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (showBottomOrRailNav && useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            mainTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        if (!selected) {
                                            navController.navigate(tab.route) {
                                                popUpTo(Routes.HOME) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    modifier = Modifier.testTag("nav_rail_${tab.route}")
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = Routes.HOME
                        ) {
                            composable(Routes.HOME) {
                                HomeScreen(
                                    connectionState = connectionState,
                                    runtimeStats = runtimeStats,
                                    preferences = preferences,
                                    warpEndpoints = warpEndpoints,
                                    dohServers = dohServers,
                                    wireGuardProfiles = wireGuardProfiles,
                                    publicIp = publicIp,
                                    originalIp = originalIp,
                                    onPowerClick = handlePowerToggle,
                                    onOpenServers = {
                                        navController.navigate(Routes.SERVERS) {
                                            popUpTo(Routes.HOME) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    onRefreshIp = { viewModel.refreshPublicIp(showMessage = true) },
                                    onOpenDiagnostics = {
                                        navController.navigate(Routes.DIAGNOSTICS) {
                                            popUpTo(Routes.HOME) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                )
                            }
                            composable(Routes.SERVERS) {
                                ServersScreen(
                                    preferences = preferences,
                                    warpEndpoints = warpEndpoints,
                                    isPingingWarp = isPingingWarp,
                                    dohServers = dohServers,
                                    isPingingDoh = isPingingDoh,
                                    wireGuardProfiles = wireGuardProfiles,
                                    relayServers = relayServers,
                                    isLoadingRelays = isLoadingRelays,
                                    relaysError = relaysError,
                                    onSelectWarpEndpoint = { viewModel.selectWarpEndpoint(it) },
                                    onPingAllWarp = { viewModel.pingAllWarpEndpoints() },
                                    onRenewWarpKey = { viewModel.renewWarpIdentity() },
                                    onSelectDoh = { viewModel.selectDohServer(it) },
                                    onPingAllDoh = { viewModel.pingAllDohServers() },
                                    onSelectWireGuard = { viewModel.selectWireGuardProfile(it) },
                                    onAddWireGuard = { name, config ->
                                        viewModel.addWireGuardProfile(name, config)
                                    },
                                    onDeleteWireGuard = { viewModel.deleteWireGuardProfile(it) },
                                    onRefreshRelays = { viewModel.fetchRelayServers() },
                                    onEnsureRelaysLoaded = { viewModel.ensureRelaysLoaded() },
                                    onPingRelay = { viewModel.pingRelayServer(it) },
                                    onToggleFavoriteRelay = { viewModel.toggleFavoriteRelay(it) },
                                    onCreateOvpnShareIntent = { viewModel.createOvpnShareIntent(it) },
                                    onNavigateToHome = {
                                        navController.navigate(Routes.HOME) {
                                            popUpTo(Routes.HOME) { inclusive = false }
                                            launchSingleTop = true
                                        }
                                    }
                                )
                            }
                            composable(Routes.DIAGNOSTICS) {
                                DiagnosticsScreen(
                                    connectionState = connectionState,
                                    publicIp = publicIp,
                                    speedTest = speedTest,
                                    history = history,
                                    onRefreshIp = { viewModel.refreshPublicIp(showMessage = true) },
                                    onRunSpeedTest = { viewModel.runSpeedTest() },
                                    onClearHistory = { viewModel.clearHistory() }
                                )
                            }
                            composable(Routes.SETTINGS) {
                                SettingsScreen(
                                    preferences = preferences,
                                    onToggleDataSaver = { viewModel.setDataSaverEnabled(it) },
                                    onToggleAdBlock = { viewModel.setAdBlockEnabled(it) },
                                    onToggleAutoFastest = { viewModel.setAutoSelectFastest(it) },
                                    onThemeChange = { viewModel.setThemeMode(it) },
                                    onOpenSplitTunnel = {
                                        navController.navigate(Routes.SPLIT_TUNNEL)
                                    },
                                    onOpenSystemVpnSettings = {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                                        }
                                    }
                                )
                            }
                            composable(Routes.SPLIT_TUNNEL) {
                                SplitTunnelScreen(
                                    apps = installedApps,
                                    isLoading = isLoadingApps,
                                    onLoadApps = { viewModel.loadInstalledApps() },
                                    onToggleApp = { viewModel.toggleExcludedApp(it) },
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

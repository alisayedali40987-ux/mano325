package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.UserPreferences
import com.example.data.local.WireGuardProfileEntity
import com.example.data.model.BuiltInDohServers
import com.example.data.model.BuiltInWarpEndpoints
import com.example.data.model.DohServer
import com.example.data.model.PublicIpInfo
import com.example.data.model.TunnelMode
import com.example.data.model.VpnConnectionState
import com.example.data.model.VpnRuntimeStats
import com.example.data.model.WarpEndpoint
import com.example.data.model.formatBytesSpeed
import com.example.data.model.formatBytesTotal
import com.example.data.model.formatDuration
import com.example.ui.components.GlassCard
import com.example.ui.components.LiveSparkline
import com.example.ui.components.PingBadge
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun HomeScreen(
    connectionState: VpnConnectionState,
    runtimeStats: VpnRuntimeStats,
    preferences: UserPreferences,
    warpEndpoints: List<WarpEndpoint>,
    dohServers: List<DohServer>,
    wireGuardProfiles: List<WireGuardProfileEntity>,
    publicIp: PublicIpInfo,
    originalIp: String,
    onPowerClick: () -> Unit,
    onOpenServers: () -> Unit,
    onRefreshIp: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedWarp = warpEndpoints.firstOrNull { it.id == preferences.selectedWarpEndpointId }
        ?: BuiltInWarpEndpoints.byId(preferences.selectedWarpEndpointId)
    val selectedDoh = dohServers.firstOrNull { it.id == preferences.selectedDohServerId }
        ?: BuiltInDohServers.byId(preferences.selectedDohServerId)
    val selectedWg = wireGuardProfiles.firstOrNull { it.id == preferences.selectedWireGuardProfileId }

    val activeMode = when {
        preferences.selectedTunnelMode == TunnelMode.WIREGUARD_FULL && selectedWg != null -> TunnelMode.WIREGUARD_FULL
        preferences.selectedTunnelMode == TunnelMode.DOH_ENCRYPTED -> TunnelMode.DOH_ENCRYPTED
        else -> TunnelMode.WARP_FULL
    }

    val isConnected = connectionState is VpnConnectionState.Connected
    val isConnecting = connectionState is VpnConnectionState.Connecting || connectionState is VpnConnectionState.Disconnecting
    val isError = connectionState is VpnConnectionState.Error
    val ipDidChange = isConnected &&
        originalIp.isNotBlank() &&
        publicIp.ip.isNotBlank() &&
        originalIp != publicIp.ip

    val accentColor by animateColorAsState(
        targetValue = when {
            isConnected -> MaterialTheme.colorScheme.primary
            isConnecting -> AmberWarning
            isError -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.secondary
        },
        animationSpec = tween(350),
        label = "vpn_accent_color"
    )

    val statusText = when (connectionState) {
        is VpnConnectionState.Connected -> stringResource(R.string.status_connected)
        is VpnConnectionState.Connecting -> stringResource(R.string.status_connecting)
        is VpnConnectionState.Disconnecting -> stringResource(R.string.status_disconnecting)
        is VpnConnectionState.Error -> connectionState.message
        VpnConnectionState.Disconnected -> stringResource(R.string.status_disconnected)
    }

    val previewHero = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_network_grid_hero_1798813306684)
    } else {
        null
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Subtle world network map art blending smoothly into obsidian bg
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
        ) {
            AsyncImage(
                model = R.drawable.img_network_grid_hero_1798813306684,
                contentDescription = stringResource(R.string.cd_network_hero),
                placeholder = previewHero,
                error = previewHero,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.32f)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.background.copy(alpha = 0.25f),
                                MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                                MaterialTheme.colorScheme.background
                            )
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header row: Brand + Live IP Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accentColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = buildString {
                                append(
                                    when (activeMode) {
                                        TunnelMode.WARP_FULL -> "WARP · Full Tunnel"
                                        TunnelMode.WIREGUARD_FULL -> "WireGuard Full"
                                        TunnelMode.DOH_ENCRYPTED -> "DoH Shield"
                                    }
                                )
                                if (preferences.dataSaverEnabled) append(" · موفّر نت")
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            color = accentColor
                        )
                    }
                }

                // Live IP chip with refresh button
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    border = BorderStroke(
                        1.dp,
                        if (ipDidChange) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onRefreshIp() }
                        .testTag("home_ip_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (publicIp.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = accentColor
                            )
                        } else {
                            Text(text = publicIp.flagEmoji, fontSize = 14.sp)
                        }
                        Text(
                            text = publicIp.ip.ifBlank { "IP..." },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            color = if (ipDidChange) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.action_refresh),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Animated Central VPN Power Shield Button
            VpnPowerOrb(
                isConnected = isConnected,
                isConnecting = isConnecting,
                accentColor = accentColor,
                onClick = onPowerClick
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Status Badge & Timer
            Surface(
                shape = RoundedCornerShape(50),
                color = accentColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isError) MaterialTheme.colorScheme.error else accentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Live Before -> After IP Change Banner
            AnimatedVisibility(visible = ipDidChange) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = originalIp,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = publicIp.ip,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (isConnected) formatDuration(runtimeStats.durationSeconds) else "00:00",
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    letterSpacing = 2.sp
                ),
                color = if (isConnected) MaterialTheme.colorScheme.onBackground
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Selected Server Selector Card
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onOpenServers() }
                    .testTag("home_server_selector_card"),
                borderColor = if (isConnected) accentColor.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = when (activeMode) {
                                    TunnelMode.WARP_FULL -> selectedWarp.flagEmoji
                                    TunnelMode.WIREGUARD_FULL -> "🔑"
                                    TunnelMode.DOH_ENCRYPTED -> selectedDoh.countryFlag
                                },
                                fontSize = 24.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.label_selected_server),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = when (activeMode) {
                                TunnelMode.WARP_FULL -> selectedWarp.nameAr
                                TunnelMode.WIREGUARD_FULL -> selectedWg!!.name
                                TunnelMode.DOH_ENCRYPTED -> selectedDoh.nameAr
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when (activeMode) {
                                TunnelMode.WARP_FULL -> selectedWarp.subtitleAr
                                TunnelMode.WIREGUARD_FULL -> "WireGuard · ${selectedWg!!.endpointHost.ifBlank { "Peer" }}"
                                TunnelMode.DOH_ENCRYPTED -> "${selectedDoh.regionAr} · ${selectedDoh.ipAddress}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    when (activeMode) {
                        TunnelMode.WARP_FULL -> {
                            PingBadge(pingMs = selectedWarp.pingMs)
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        TunnelMode.DOH_ENCRYPTED -> {
                            PingBadge(pingMs = selectedDoh.pingMs)
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        TunnelMode.WIREGUARD_FULL -> Unit
                    }

                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Live Traffic Speed & Waveform Card
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpeedMetricBlock(
                            icon = Icons.Rounded.ArrowDownward,
                            label = stringResource(R.string.label_download),
                            value = formatBytesSpeed(runtimeStats.rxBytesPerSec),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        SpeedMetricBlock(
                            icon = Icons.Rounded.ArrowUpward,
                            label = stringResource(R.string.label_upload),
                            value = formatBytesSpeed(runtimeStats.txBytesPerSec),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        IconButton(
                            onClick = onOpenDiagnostics,
                            modifier = Modifier.testTag("home_speed_test_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = stringResource(R.string.run_speed_test),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LiveSparkline(
                        samples = runtimeStats.speedHistoryRx,
                        lineColor = accentColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Dynamic stats row: Total data for WireGuard/WARP, DNS queries/blocked for DoH
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (activeMode == TunnelMode.DOH_ENCRYPTED) {
                    MiniStatCard(
                        icon = Icons.Rounded.Lock,
                        label = stringResource(R.string.label_dns_queries),
                        value = runtimeStats.queriesEncrypted.toString(),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        icon = Icons.Rounded.Block,
                        label = stringResource(R.string.label_trackers_blocked),
                        value = runtimeStats.trackersBlocked.toString(),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    MiniStatCard(
                        icon = Icons.Rounded.ArrowDownward,
                        label = "إجمالي التنزيل",
                        value = formatBytesTotal(runtimeStats.totalRxBytes),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        icon = Icons.Rounded.ArrowUpward,
                        label = "إجمالي الرفع",
                        value = formatBytesTotal(runtimeStats.totalTxBytes),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Clear Mode Explanation Note
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (activeMode == TunnelMode.DOH_ENCRYPTED) Icons.Rounded.Info else Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = when (activeMode) {
                            TunnelMode.WARP_FULL -> "وضع تغيير IP الكامل (WireGuard WARP): يشفّر كل حركة الجهاز بما فيها الألعاب وUDP ويغيّر عنوان IP تلقائياً."
                            TunnelMode.WIREGUARD_FULL -> stringResource(R.string.mode_wireguard_subtitle)
                            TunnelMode.DOH_ENCRYPTED -> stringResource(R.string.doh_honesty_note)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun VpnPowerOrb(
    isConnected: Boolean,
    isConnecting: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "orb_scale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orb_pulse")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isConnecting) 1100 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_progress"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(204.dp)
            .scale(pressScale)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = this.center
            val baseRadius = size.minDimension * 0.34f
            val maxExtra = size.minDimension * 0.16f

            if (isConnected || isConnecting) {
                val r1 = baseRadius + pulseProgress * maxExtra
                val a1 = (1f - pulseProgress) * 0.45f
                drawCircle(
                    color = accentColor.copy(alpha = a1),
                    radius = r1,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )

                val p2 = (pulseProgress + 0.5f) % 1f
                val r2 = baseRadius + p2 * maxExtra
                val a2 = (1f - p2) * 0.35f
                drawCircle(
                    color = accentColor.copy(alpha = a2),
                    radius = r2,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            drawCircle(
                color = accentColor.copy(alpha = 0.2f),
                radius = baseRadius + 10.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isConnected) 0.26f else 0.12f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.49f
                ),
                radius = size.minDimension * 0.49f,
                center = center
            )
        }

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = if (isConnected) 2.5.dp else 1.5.dp,
                color = accentColor.copy(alpha = if (isConnected) 0.95f else 0.45f)
            ),
            shadowElevation = if (isConnected) 14.dp else 6.dp,
            modifier = Modifier
                .size(132.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                )
                .testTag("vpn_power_button")
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = if (isConnected) 0.22f else 0.08f),
                                MaterialTheme.colorScheme.surface
                            )
                        )
                    )
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(38.dp),
                            color = accentColor,
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = stringResource(R.string.cd_vpn_power_button),
                            tint = accentColor,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                    Text(
                        text = when {
                            isConnected -> stringResource(R.string.action_disconnect)
                            isConnecting -> "..."
                            else -> stringResource(R.string.action_connect)
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = accentColor
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedMetricBlock(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = tint.copy(alpha = 0.14f),
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MiniStatCard(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    GlassCard(modifier = modifier) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = tint.copy(alpha = 0.14f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

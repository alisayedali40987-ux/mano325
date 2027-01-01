package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.UserPreferences
import com.example.ui.components.GlassCard

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    onToggleDataSaver: (Boolean) -> Unit,
    onToggleAdBlock: (Boolean) -> Unit,
    onToggleAutoFastest: (Boolean) -> Unit,
    onThemeChange: (String) -> Unit,
    onOpenSplitTunnel: () -> Unit,
    onOpenSystemVpnSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 720.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
        }

        // Data Saver Mode (enabled by default)
        item {
            SettingToggleCard(
                icon = Icons.Rounded.DataSaverOn,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "وضع توفير البيانات (مُفعّل لتقليل الاستهلاك)",
                subtitle = "يمنع تحميل الخوادم الثقيلة تلقائياً، يحجب الإعلانات المستهلكة للنت، ويقلّل فحص السرعة إلى 500KB مع إطالة فاصل الإبقاء إلى 60 ثانية.",
                checked = preferences.dataSaverEnabled,
                onCheckedChange = onToggleDataSaver,
                testTag = "setting_data_saver_switch"
            )
        }

        // Ad & Tracker Blocking
        item {
            SettingToggleCard(
                icon = Icons.Rounded.Block,
                iconTint = MaterialTheme.colorScheme.primary,
                title = stringResource(R.string.setting_adblock_title),
                subtitle = stringResource(R.string.setting_adblock_desc),
                checked = preferences.adBlockEnabled,
                onCheckedChange = onToggleAdBlock,
                testTag = "setting_adblock_switch"
            )
        }

        // Auto-select Fastest DoH
        item {
            SettingToggleCard(
                icon = Icons.Rounded.Bolt,
                iconTint = MaterialTheme.colorScheme.secondary,
                title = stringResource(R.string.setting_auto_connect_title),
                subtitle = stringResource(R.string.setting_auto_connect_desc),
                checked = preferences.autoSelectFastest,
                onCheckedChange = onToggleAutoFastest,
                testTag = "setting_autofastest_switch"
            )
        }

        // Split Tunneling Navigation Row
        item {
            SettingActionCard(
                icon = Icons.Rounded.Apps,
                iconTint = MaterialTheme.colorScheme.secondary,
                title = stringResource(R.string.setting_split_tunnel_title),
                subtitle = if (preferences.excludedApps.isEmpty()) {
                    stringResource(R.string.setting_split_tunnel_desc)
                } else {
                    "${preferences.excludedApps.size} تطبيق مستثنى حالياً"
                },
                onClick = onOpenSplitTunnel,
                testTag = "setting_split_tunnel_row"
            )
        }

        // System Kill Switch / Always-On VPN
        item {
            SettingActionCard(
                icon = Icons.Rounded.Shield,
                iconTint = MaterialTheme.colorScheme.primary,
                title = stringResource(R.string.setting_kill_switch_title),
                subtitle = stringResource(R.string.setting_kill_switch_desc),
                onClick = onOpenSystemVpnSettings,
                testTag = "setting_kill_switch_row"
            )
        }

        // App Theme Selector
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.setting_theme_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val modes = listOf(
                            "dark" to stringResource(R.string.theme_dark),
                            "light" to stringResource(R.string.theme_light),
                            "system" to stringResource(R.string.theme_system)
                        )
                        modes.forEach { (key, label) ->
                            val active = preferences.themeMode == key
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (active) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onThemeChange(key) }
                                    .testTag("theme_option_$key")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Security & Architecture Info Card
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "الخصوصية والمعايير المستخدمة",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Text(
                        text = "• نفق WireGuard / WARP كامل لتشفير جميع حزم الجهاز وتغيير عنوان IP الفعلي بضغطة واحدة.\n• نفق DNS مشفر (RFC 8484 DoH) كخيار خفيف جداً مع حجب الإعلانات والمتعقبات.\n• وضع توفير البيانات يمنع التحميل التلقائي لقوائم الخوادم الكبيرة ويحفظ باقتك.\n• جميع ملفات الإعدادات وسجل الاتصالات محفوظة محلياً على جهازك فقط.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SettingsEthernet,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "الإصدار 1.0 · Android VpnService + WireGuard",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = iconTint.copy(alpha = 0.14f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

@Composable
private fun SettingActionCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable { onClick() }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = iconTint.copy(alpha = 0.14f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

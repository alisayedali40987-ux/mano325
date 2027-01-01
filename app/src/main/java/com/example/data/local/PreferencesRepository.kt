package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.TunnelMode
import com.example.data.remote.WarpCredentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "hesn_vpn_prefs")

data class UserPreferences(
    val selectedWarpEndpointId: String = "warp_auto",
    val selectedDohServerId: String = "cloudflare",
    val selectedTunnelMode: TunnelMode = TunnelMode.WARP_FULL,
    val selectedWireGuardProfileId: Int = -1,
    val adBlockEnabled: Boolean = true,
    val dataSaverEnabled: Boolean = true,
    val autoSelectFastest: Boolean = false,
    val themeMode: String = "dark",
    val excludedApps: Set<String> = emptySet(),
    val cachedWarpCredentials: WarpCredentials? = null
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val SELECTED_WARP_ENDPOINT_ID = stringPreferencesKey("selected_warp_endpoint_id")
        val SELECTED_DOH_ID = stringPreferencesKey("selected_doh_id")
        val SELECTED_MODE = stringPreferencesKey("selected_mode")
        val SELECTED_WG_ID = intPreferencesKey("selected_wg_id")
        val ADBLOCK_ENABLED = booleanPreferencesKey("adblock_enabled")
        val DATA_SAVER_ENABLED = booleanPreferencesKey("data_saver_enabled")
        val AUTO_FASTEST = booleanPreferencesKey("auto_fastest")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val EXCLUDED_APPS = stringSetPreferencesKey("excluded_apps")
        val WARP_CREDENTIALS_JSON = stringPreferencesKey("warp_credentials_json")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val modeName = prefs[Keys.SELECTED_MODE] ?: TunnelMode.WARP_FULL.name
        val mode = runCatching { TunnelMode.valueOf(modeName) }.getOrDefault(TunnelMode.WARP_FULL)
        val warpCreds = prefs[Keys.WARP_CREDENTIALS_JSON]?.let { decodeWarpCredentials(it) }
        UserPreferences(
            selectedWarpEndpointId = prefs[Keys.SELECTED_WARP_ENDPOINT_ID] ?: "warp_auto",
            selectedDohServerId = prefs[Keys.SELECTED_DOH_ID] ?: "cloudflare",
            selectedTunnelMode = mode,
            selectedWireGuardProfileId = prefs[Keys.SELECTED_WG_ID] ?: -1,
            adBlockEnabled = prefs[Keys.ADBLOCK_ENABLED] ?: true,
            dataSaverEnabled = prefs[Keys.DATA_SAVER_ENABLED] ?: true,
            autoSelectFastest = prefs[Keys.AUTO_FASTEST] ?: false,
            themeMode = prefs[Keys.THEME_MODE] ?: "dark",
            excludedApps = prefs[Keys.EXCLUDED_APPS] ?: emptySet(),
            cachedWarpCredentials = warpCreds
        )
    }

    suspend fun selectWarpEndpoint(endpointId: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SELECTED_WARP_ENDPOINT_ID] = endpointId
            prefs[Keys.SELECTED_MODE] = TunnelMode.WARP_FULL.name
        }
    }

    suspend fun saveWarpCredentials(creds: WarpCredentials) {
        val json = JSONObject().apply {
            put("deviceId", creds.deviceId)
            put("privateKey", creds.privateKey)
            put("publicKey", creds.publicKey)
            put("peerPublicKey", creds.peerPublicKey)
            put("addressV4", creds.addressV4)
            put("addressV6", creds.addressV6)
            put("defaultEndpoint", creds.defaultEndpoint)
        }.toString()
        context.dataStore.edit { it[Keys.WARP_CREDENTIALS_JSON] = json }
    }

    suspend fun clearWarpCredentials() {
        context.dataStore.edit { it.remove(Keys.WARP_CREDENTIALS_JSON) }
    }

    suspend fun selectDohServer(serverId: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SELECTED_DOH_ID] = serverId
            prefs[Keys.SELECTED_MODE] = TunnelMode.DOH_ENCRYPTED.name
        }
    }

    suspend fun selectWireGuardProfile(profileId: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SELECTED_WG_ID] = profileId
            prefs[Keys.SELECTED_MODE] = TunnelMode.WIREGUARD_FULL.name
        }
    }

    suspend fun setTunnelMode(mode: TunnelMode) {
        context.dataStore.edit { it[Keys.SELECTED_MODE] = mode.name }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ADBLOCK_ENABLED] = enabled }
    }

    suspend fun setDataSaverEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DATA_SAVER_ENABLED] = enabled }
    }

    suspend fun setAutoSelectFastest(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_FASTEST] = enabled }
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun toggleExcludedApp(packageName: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_APPS]?.toMutableSet() ?: mutableSetOf()
            if (current.contains(packageName)) {
                current.remove(packageName)
            } else {
                current.add(packageName)
            }
            prefs[Keys.EXCLUDED_APPS] = current
        }
    }

    private fun decodeWarpCredentials(raw: String): WarpCredentials? {
        return runCatching {
            val json = JSONObject(raw)
            val priv = json.optString("privateKey")
            val peer = json.optString("peerPublicKey")
            if (priv.isBlank() || peer.isBlank()) return@runCatching null
            WarpCredentials(
                deviceId = json.optString("deviceId"),
                privateKey = priv,
                publicKey = json.optString("publicKey"),
                peerPublicKey = peer,
                addressV4 = json.optString("addressV4"),
                addressV6 = json.optString("addressV6"),
                defaultEndpoint = json.optString("defaultEndpoint")
            )
        }.getOrNull()
    }
}

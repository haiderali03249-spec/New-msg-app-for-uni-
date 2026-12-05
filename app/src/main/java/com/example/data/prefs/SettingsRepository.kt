package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.meshDataStore: DataStore<Preferences> by preferencesDataStore(name = "campus_mesh_prefs")

enum class ThemeMode { SYSTEM, DARK, LIGHT }
enum class AccentTheme { SAPPHIRE, CYAN, AMETHYST, EMERALD }
enum class DeviceVisibility { EVERYONE, CONTACTS_ONLY, HIDDEN }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val glassIntensity: Float = 0.72f,
    val accentTheme: AccentTheme = AccentTheme.SAPPHIRE,
    val reducedMotion: Boolean = false,
    val languageCode: String = "en",
    val relayEnabled: Boolean = true,
    val discoveryEnabled: Boolean = true,
    val autoDiscovery: Boolean = true,
    val deviceVisibility: DeviceVisibility = DeviceVisibility.EVERYONE,
    val batterySaverMode: Boolean = false,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val showMessagePreviews: Boolean = true,
    val quietMode: Boolean = false,
    val emergencyOptInBroadcast: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val ownerBackendUrl: String = ""
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val GLASS_INTENSITY = floatPreferencesKey("glass_intensity")
        val ACCENT_THEME = stringPreferencesKey("accent_theme")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val RELAY_ENABLED = booleanPreferencesKey("relay_enabled")
        val DISCOVERY_ENABLED = booleanPreferencesKey("discovery_enabled")
        val AUTO_DISCOVERY = booleanPreferencesKey("auto_discovery")
        val DEVICE_VISIBILITY = stringPreferencesKey("device_visibility")
        val BATTERY_SAVER = booleanPreferencesKey("battery_saver")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
        val SHOW_PREVIEWS = booleanPreferencesKey("show_previews")
        val QUIET_MODE = booleanPreferencesKey("quiet_mode")
        val EMERGENCY_OPT_IN = booleanPreferencesKey("emergency_opt_in")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val OWNER_BACKEND_URL = stringPreferencesKey("owner_backend_url")
    }

    val settingsFlow: Flow<AppSettings> = context.meshDataStore.data.map { prefs ->
        AppSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            glassIntensity = prefs[Keys.GLASS_INTENSITY] ?: 0.72f,
            accentTheme = prefs[Keys.ACCENT_THEME]?.let { runCatching { AccentTheme.valueOf(it) }.getOrNull() } ?: AccentTheme.SAPPHIRE,
            reducedMotion = prefs[Keys.REDUCED_MOTION] ?: false,
            languageCode = prefs[Keys.LANGUAGE_CODE] ?: "en",
            relayEnabled = prefs[Keys.RELAY_ENABLED] ?: true,
            discoveryEnabled = prefs[Keys.DISCOVERY_ENABLED] ?: true,
            autoDiscovery = prefs[Keys.AUTO_DISCOVERY] ?: true,
            deviceVisibility = prefs[Keys.DEVICE_VISIBILITY]?.let { runCatching { DeviceVisibility.valueOf(it) }.getOrNull() } ?: DeviceVisibility.EVERYONE,
            batterySaverMode = prefs[Keys.BATTERY_SAVER] ?: false,
            soundEnabled = prefs[Keys.SOUND_ENABLED] ?: true,
            vibrationEnabled = prefs[Keys.VIBRATION_ENABLED] ?: true,
            showMessagePreviews = prefs[Keys.SHOW_PREVIEWS] ?: true,
            quietMode = prefs[Keys.QUIET_MODE] ?: false,
            emergencyOptInBroadcast = prefs[Keys.EMERGENCY_OPT_IN] ?: true,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            ownerBackendUrl = prefs[Keys.OWNER_BACKEND_URL] ?: ""
        )
    }

    suspend fun updateThemeMode(mode: ThemeMode) = context.meshDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun updateGlassIntensity(value: Float) = context.meshDataStore.edit { it[Keys.GLASS_INTENSITY] = value.coerceIn(0.2f, 1f) }
    suspend fun updateAccentTheme(accent: AccentTheme) = context.meshDataStore.edit { it[Keys.ACCENT_THEME] = accent.name }
    suspend fun updateReducedMotion(enabled: Boolean) = context.meshDataStore.edit { it[Keys.REDUCED_MOTION] = enabled }
    suspend fun updateLanguage(code: String) = context.meshDataStore.edit { it[Keys.LANGUAGE_CODE] = code }
    suspend fun updateRelayEnabled(enabled: Boolean) = context.meshDataStore.edit { it[Keys.RELAY_ENABLED] = enabled }
    suspend fun updateDiscoveryEnabled(enabled: Boolean) = context.meshDataStore.edit { it[Keys.DISCOVERY_ENABLED] = enabled }
    suspend fun updateAutoDiscovery(enabled: Boolean) = context.meshDataStore.edit { it[Keys.AUTO_DISCOVERY] = enabled }
    suspend fun updateDeviceVisibility(vis: DeviceVisibility) = context.meshDataStore.edit { it[Keys.DEVICE_VISIBILITY] = vis.name }
    suspend fun updateBatterySaver(enabled: Boolean) = context.meshDataStore.edit { it[Keys.BATTERY_SAVER] = enabled }
    suspend fun updateSoundEnabled(enabled: Boolean) = context.meshDataStore.edit { it[Keys.SOUND_ENABLED] = enabled }
    suspend fun updateVibrationEnabled(enabled: Boolean) = context.meshDataStore.edit { it[Keys.VIBRATION_ENABLED] = enabled }
    suspend fun updateShowMessagePreviews(enabled: Boolean) = context.meshDataStore.edit { it[Keys.SHOW_PREVIEWS] = enabled }
    suspend fun updateQuietMode(enabled: Boolean) = context.meshDataStore.edit { it[Keys.QUIET_MODE] = enabled }
    suspend fun updateEmergencyOptIn(enabled: Boolean) = context.meshDataStore.edit { it[Keys.EMERGENCY_OPT_IN] = enabled }
    suspend fun setOnboardingCompleted(done: Boolean) = context.meshDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = done }
    suspend fun updateOwnerBackendUrl(url: String) = context.meshDataStore.edit { it[Keys.OWNER_BACKEND_URL] = url.trim() }
}

package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class DeviceRole(val label: String, val shortLabel: String, val description: String) {
    SENDER(
        label = "Send Only",
        shortLabel = "Send Only",
        description = "Shares this phone's alerts to the other device. Won't receive notifications or show the incoming feed here.",
    ),
    VIEWER(
        label = "View Only",
        shortLabel = "View Only",
        description = "Receives and displays alerts from the linked phone. Never sends this phone's notifications or texts.",
    ),
    BOTH(
        label = "Both Ways",
        shortLabel = "Both",
        description = "Both phones can send and receive alerts and text messages.",
    );

    companion object {
        fun fromRaw(raw: String?): DeviceRole =
            entries.firstOrNull { it.name == raw } ?: BOTH
    }
}

private val Context.pulseLinkDataStore by preferencesDataStore(name = "pulselink_prefs")

class AppPreferences(context: Context) {
    private val dataStore = context.applicationContext.pulseLinkDataStore

    val themeMode: Flow<ThemeMode> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_THEME_MODE]
        ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.DARK
    }

    val deviceRole: Flow<DeviceRole> = dataStore.data.map { prefs ->
        DeviceRole.fromRaw(prefs[KEY_DEVICE_ROLE])
    }

    val localAlertsEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_LOCAL_ALERTS] ?: true
    }

    val autoForwardNotifications: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_AUTO_FORWARD_NOTIFS] ?: false
    }

    val autoForwardSms: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_AUTO_FORWARD_SMS] ?: false
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setDeviceRole(role: DeviceRole) {
        dataStore.edit { it[KEY_DEVICE_ROLE] = role.name }
    }

    suspend fun setLocalAlertsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_LOCAL_ALERTS] = enabled }
    }

    suspend fun setAutoForwardNotifications(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_FORWARD_NOTIFS] = enabled }
    }

    suspend fun setAutoForwardSms(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_FORWARD_SMS] = enabled }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DEVICE_ROLE = stringPreferencesKey("device_role")
        private val KEY_LOCAL_ALERTS = booleanPreferencesKey("local_alerts_enabled")
        private val KEY_AUTO_FORWARD_NOTIFS = booleanPreferencesKey("auto_forward_notifications")
        private val KEY_AUTO_FORWARD_SMS = booleanPreferencesKey("auto_forward_sms")
    }
}

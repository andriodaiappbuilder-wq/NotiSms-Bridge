package com.example.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Synchronous lightweight preferences cache used by background components
 * (NotificationListenerService & SmsRelayReceiver) to read active pairing metadata
 * and forwarding toggles immediately without blocking.
 */
data class RelayConfig(
    val pairingId: String,
    val memberUids: List<String>,
    val deviceName: String,
    val autoForwardNotifications: Boolean,
    val autoForwardSms: Boolean,
)

class RelayConfigStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(): RelayConfig {
        val rawMembers = prefs.getString(KEY_MEMBER_UIDS, "").orEmpty()
        val members = rawMembers.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return RelayConfig(
            pairingId = prefs.getString(KEY_PAIRING_ID, "").orEmpty(),
            memberUids = members,
            deviceName = prefs.getString(KEY_DEVICE_NAME, "Android Phone").orEmpty()
                .ifBlank { "Android Phone" },
            autoForwardNotifications = prefs.getBoolean(KEY_AUTO_NOTIFS, false),
            autoForwardSms = prefs.getBoolean(KEY_AUTO_SMS, false),
        )
    }

    fun updateActivePairing(pairing: DevicePairing?, deviceName: String) {
        val editor = prefs.edit()
        if (pairing != null && pairing.parsedStatus == PairingStatus.ACTIVE && pairing.memberUids.size == 2) {
            editor.putString(KEY_PAIRING_ID, pairing.id)
            editor.putString(KEY_MEMBER_UIDS, pairing.memberUids.joinToString(","))
        } else {
            editor.remove(KEY_PAIRING_ID)
            editor.remove(KEY_MEMBER_UIDS)
        }
        editor.putString(KEY_DEVICE_NAME, deviceName.ifBlank { "Android Phone" })
        editor.apply()
    }

    fun clearPairing() {
        prefs.edit()
            .remove(KEY_PAIRING_ID)
            .remove(KEY_MEMBER_UIDS)
            .apply()
    }

    fun setAutoForwardNotifications(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_NOTIFS, enabled).apply()
    }

    fun setAutoForwardSms(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SMS, enabled).apply()
    }

    companion object {
        private const val PREFS_NAME = "pulselink_relay_config"
        private const val KEY_PAIRING_ID = "active_pairing_id"
        private const val KEY_MEMBER_UIDS = "active_member_uids"
        private const val KEY_DEVICE_NAME = "active_device_name"
        private const val KEY_AUTO_NOTIFS = "auto_forward_notifications"
        private const val KEY_AUTO_SMS = "auto_forward_sms"
    }
}

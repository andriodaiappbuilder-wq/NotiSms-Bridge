package com.example.relay

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.data.MessageCategory
import com.example.data.PulseLinkRepository
import com.example.data.RelayConfigStore
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class PulseNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentFingerprints = ConcurrentHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        // Never forward PulseLink's own notifications (prevents feedback loop)
        if (sbn.packageName == packageName) return
        // Skip persistent foreground/ongoing system notifications and group summary headers
        if (sbn.isOngoing) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val config = RelayConfigStore(applicationContext).read()
        if (!config.autoForwardNotifications) return
        if (config.pairingId.isBlank() || config.memberUids.size != 2) return

        val uid = Firebase.auth.currentUser?.uid ?: return
        if (uid !in config.memberUids) return

        val extras = notification.extras ?: return
        val rawTitle = sequenceOf(
            extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE),
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_TITLE_BIG),
        ).firstOrNull { !it.isNullOrBlank() }?.toString()?.trim().orEmpty()

        val rawBody = buildBodyText(extras)
        if (rawTitle.isBlank() && rawBody.isBlank()) return

        val appLabel = resolveAppLabel(sbn.packageName)
        val finalTitle = rawTitle.ifBlank { appLabel }
        val finalBody = rawBody.ifBlank { rawTitle }

        // Deduplicate rapid notification updates (within 5 seconds)
        val fingerprint = "${sbn.packageName}|$finalTitle|$finalBody"
        val now = System.currentTimeMillis()
        val lastSeen = recentFingerprints[fingerprint]
        if (lastSeen != null && (now - lastSeen) < DEDUP_WINDOW_MS) {
            return
        }
        recentFingerprints[fingerprint] = now
        if (recentFingerprints.size > 120) {
            val cutoff = now - (DEDUP_WINDOW_MS * 4)
            recentFingerprints.entries.removeIf { it.value < cutoff }
        }

        val category = if (notification.category == Notification.CATEGORY_MESSAGE) {
            MessageCategory.TEXT
        } else {
            MessageCategory.NOTIFICATION
        }

        scope.launch {
            val repository = PulseLinkRepository(applicationContext)
            val result = repository.sendRelayedMessage(
                pairingId = config.pairingId,
                memberUids = config.memberUids,
                senderDeviceName = config.deviceName,
                category = category,
                title = finalTitle,
                body = finalBody,
                sourceApp = appLabel,
            )
            result.onFailure { error ->
                Log.w(TAG, "Failed to relay notification from $appLabel: ${error.message}")
            }
        }
    }

    private fun buildBodyText(extras: android.os.Bundle): String {
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        if (!bigText.isNullOrBlank()) return bigText

        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
        if (!lines.isNullOrEmpty()) return lines.joinToString("\n")

        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        if (!text.isNullOrBlank()) return text

        return extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, 0)
            }
            packageManager.getApplicationLabel(info).toString().ifBlank { pkg }
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PulseNotifListener"
        private const val DEDUP_WINDOW_MS = 5_000L
    }
}

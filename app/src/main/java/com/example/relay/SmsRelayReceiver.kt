package com.example.relay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.data.MessageCategory
import com.example.data.PulseLinkRepository
import com.example.data.RelayConfigStore
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SmsRelayReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val config = RelayConfigStore(context.applicationContext).read()
        if (!config.autoForwardSms) return
        if (config.pairingId.isBlank() || config.memberUids.size != 2) return

        val uid = Firebase.auth.currentUser?.uid ?: return
        if (uid !in config.memberUids) return

        val parts = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse incoming SMS intent: ${e.message}")
            return
        }
        if (parts.isNullOrEmpty()) return

        // Group multipart SMS segments by originating phone number
        val grouped = linkedMapOf<String, StringBuilder>()
        for (sms in parts) {
            val sender = sms.displayOriginatingAddress?.trim().orEmpty().ifBlank { "Unknown sender" }
            val body = sms.displayMessageBody.orEmpty()
            grouped.getOrPut(sender) { StringBuilder() }.append(body)
        }
        if (grouped.isEmpty()) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                val repository = PulseLinkRepository(appContext)
                for ((sender, bodyBuilder) in grouped) {
                    val body = bodyBuilder.toString().trim()
                    if (body.isEmpty()) continue
                    val result = repository.sendRelayedMessage(
                        pairingId = config.pairingId,
                        memberUids = config.memberUids,
                        senderDeviceName = config.deviceName,
                        category = MessageCategory.TEXT,
                        title = "SMS · $sender",
                        body = body,
                        sourceApp = "Messages",
                    )
                    result.onFailure { error ->
                        Log.w(TAG, "Failed to relay SMS from $sender: ${error.message}")
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "SmsRelayReceiver"
    }
}

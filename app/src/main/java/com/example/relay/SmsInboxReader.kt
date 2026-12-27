package com.example.relay

import android.content.Context
import android.provider.Telephony
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RecentSmsMessage(
    val address: String,
    val body: String,
    val dateMillis: Long,
)

object SmsInboxReader {
    suspend fun readLatestInbox(context: Context, limit: Int = 20): Result<List<RecentSmsMessage>> =
        withContext(Dispatchers.IO) {
            if (!RelayPermissionUtils.hasSmsPermissions(context)) {
                return@withContext Result.failure(SecurityException("SMS permission is not granted."))
            }
            val results = mutableListOf<RecentSmsMessage>()
            try {
                val projection = arrayOf(
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                )
                context.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${Telephony.Sms.DATE} DESC",
                )?.use { cursor ->
                    val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                    val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                    val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                    while (cursor.moveToNext() && results.size < limit) {
                        val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                        val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                        val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                        if (body.isNotBlank()) {
                            results.add(
                                RecentSmsMessage(
                                    address = address.ifBlank { "Unknown sender" },
                                    body = body.trim(),
                                    dateMillis = date,
                                )
                            )
                        }
                    }
                }
                Result.success(results)
            } catch (e: SecurityException) {
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}

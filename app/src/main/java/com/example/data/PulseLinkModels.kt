package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class PairingStatus(val value: String) {
    OPEN("OPEN"),
    ACTIVE("ACTIVE"),
    REVOKED("REVOKED");

    companion object {
        fun fromRaw(raw: String?): PairingStatus =
            entries.firstOrNull { it.value == raw } ?: OPEN
    }
}

enum class MessageCategory(val value: String, val label: String) {
    NOTIFICATION("NOTIFICATION", "Notification"),
    TEXT("TEXT", "Text"),
    URGENT("URGENT", "Urgent"),
    LINK("LINK", "Link");

    companion object {
        fun fromRaw(raw: String?): MessageCategory =
            entries.firstOrNull { it.value == raw } ?: TEXT
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val deviceName: String = "",
    val shareAlertsEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class DevicePairing(
    @DocumentId val id: String = "",
    val hostUid: String = "",
    val hostDisplayName: String = "",
    val hostDeviceName: String = "",
    val partnerUid: String? = null,
    val partnerDisplayName: String? = null,
    val partnerDeviceName: String? = null,
    val memberUids: List<String> = emptyList(),
    val status: String = PairingStatus.OPEN.value,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedStatus: PairingStatus
        get() = PairingStatus.fromRaw(status)

    fun partnerLabelFor(myUid: String): String {
        return if (hostUid == myUid) {
            partnerDeviceName ?: partnerDisplayName ?: "Waiting for phone…"
        } else {
            hostDeviceName.ifBlank { hostDisplayName.ifBlank { "Linked Phone" } }
        }
    }

    fun partnerUserNameFor(myUid: String): String {
        return if (hostUid == myUid) {
            partnerDisplayName ?: "Pending partner"
        } else {
            hostDisplayName.ifBlank { "Host" }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class SharedMessage(
    @DocumentId val id: String = "",
    val pairingId: String = "",
    val senderUid: String = "",
    val senderDeviceName: String = "",
    val memberUids: List<String> = emptyList(),
    val category: String = MessageCategory.TEXT.value,
    val title: String = "",
    val body: String = "",
    val sourceApp: String? = null,
    val acknowledged: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val parsedCategory: MessageCategory
        get() = MessageCategory.fromRaw(category)
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

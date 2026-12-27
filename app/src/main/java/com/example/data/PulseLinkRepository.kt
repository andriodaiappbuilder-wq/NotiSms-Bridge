package com.example.data

import android.content.Context
import android.os.Build
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class PulseLinkRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google first.")

    private fun defaultDeviceName(): String {
        val raw = Build.MODEL?.trim().orEmpty()
        return raw.ifBlank { "Android Phone" }.take(MAX_DEVICE_NAME_LEN)
    }

    fun observeProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == userId) {
                        handleFirestoreError(fsError ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(
        displayName: String,
        email: String?,
    ): Result<UserProfile> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                val profile = existing.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: UserProfile(
                    id = uid,
                    userId = uid,
                    displayName = sanitizeDisplayName(displayName),
                    email = email?.take(120).orEmpty(),
                    deviceName = defaultDeviceName(),
                    shareAlertsEnabled = true,
                )
                return Result.success(profile)
            }
            val safeName = sanitizeDisplayName(displayName)
            val safeDevice = defaultDeviceName()
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "displayName" to safeName,
                "deviceName" to safeDevice,
                "shareAlertsEnabled" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (!email.isNullOrBlank()) {
                payload["email"] = email.trim().take(120)
            }
            docRef.set(payload).await()
            Result.success(
                UserProfile(
                    id = uid,
                    userId = uid,
                    displayName = safeName,
                    email = email?.trim()?.take(120).orEmpty(),
                    deviceName = safeDevice,
                    shareAlertsEnabled = true,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        deviceName: String,
        shareAlertsEnabled: Boolean,
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val trimmedDevice = deviceName.trim().take(MAX_DEVICE_NAME_LEN)
            require(trimmedDevice.isNotEmpty()) { "Device name cannot be empty." }
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "deviceName" to trimmedDevice,
                    "shareAlertsEnabled" to shareAlertsEnabled,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observePairings(userId: String): Flow<List<DevicePairing>> = flow {
        val path = "pairings"
        emitAll(
            db.collection("pairings")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DevicePairing::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == userId) {
                        handleFirestoreError(fsError ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createPairingCode(
        hostDisplayName: String,
        hostDeviceName: String,
    ): Result<String> {
        var docPath = "pairings"
        return try {
            val uid = requireUserId()
            val safeName = sanitizeDisplayName(hostDisplayName)
            val safeDevice = hostDeviceName.trim().ifBlank { defaultDeviceName() }.take(MAX_DEVICE_NAME_LEN)

            var chosenCode = generatePairingCode()
            var attempts = 0
            while (attempts < 4) {
                val docRef = db.collection("pairings").document(chosenCode)
                docPath = docRef.path
                val existing = docRef.get().await()
                if (!existing.exists()) break
                chosenCode = generatePairingCode()
                attempts++
            }

            val docRef = db.collection("pairings").document(chosenCode)
            docPath = docRef.path
            val payload = mapOf(
                "hostUid" to uid,
                "hostDisplayName" to safeName,
                "hostDeviceName" to safeDevice,
                "memberUids" to listOf(uid),
                "status" to PairingStatus.OPEN.value,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(chosenCode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinPairingByCode(
        rawCode: String,
        partnerDisplayName: String,
        partnerDeviceName: String,
    ): Result<String> {
        val code = rawCode.trim().uppercase()
        var docPath = "pairings/$code"
        return try {
            val uid = requireUserId()
            require(PAIRING_CODE_REGEX.matches(code)) {
                "Enter a 6-character code using letters and numbers."
            }
            val docRef = db.collection("pairings").document(code)
            docPath = docRef.path
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                return Result.failure(IllegalArgumentException("No link found for code $code."))
            }
            val pairing = snapshot.toObject(
                DevicePairing::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.failure(IllegalStateException("Could not read pairing details."))

            when {
                pairing.hostUid == uid ->
                    return Result.failure(IllegalArgumentException("You created this code. Enter it on the second phone using its own Google account."))
                pairing.parsedStatus == PairingStatus.REVOKED ->
                    return Result.failure(IllegalStateException("This link code has been disconnected."))
                pairing.parsedStatus == PairingStatus.ACTIVE && uid !in pairing.memberUids ->
                    return Result.failure(IllegalStateException("This code is already linked to another phone."))
                uid in pairing.memberUids && pairing.parsedStatus == PairingStatus.ACTIVE ->
                    return Result.success(code)
            }

            val safeName = sanitizeDisplayName(partnerDisplayName)
            val safeDevice = partnerDeviceName.trim().ifBlank { defaultDeviceName() }.take(MAX_DEVICE_NAME_LEN)
            docRef.update(
                mapOf(
                    "partnerUid" to uid,
                    "partnerDisplayName" to safeName,
                    "partnerDeviceName" to safeDevice,
                    "memberUids" to listOf(pairing.hostUid, uid),
                    "status" to PairingStatus.ACTIVE.value,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun revokePairing(pairingId: String): Result<Unit> {
        var docPath = "pairings/$pairingId"
        return try {
            requireUserId()
            require(PAIRING_CODE_REGEX.matches(pairingId)) { "Invalid pairing code." }
            val docRef = db.collection("pairings").document(pairingId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "status" to PairingStatus.REVOKED.value,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteOpenPairing(pairingId: String): Result<Unit> {
        var docPath = "pairings/$pairingId"
        return try {
            requireUserId()
            require(PAIRING_CODE_REGEX.matches(pairingId)) { "Invalid pairing code." }
            db.collection("pairings").document(pairingId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observeMessages(pairingId: String, userId: String): Flow<List<SharedMessage>> = flow {
        val path = "pairings/$pairingId/messages"
        emitAll(
            db.collection("pairings")
                .document(pairingId)
                .collection("messages")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SharedMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == userId) {
                        handleFirestoreError(fsError ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun sendMessage(
        pairing: DevicePairing,
        senderDeviceName: String,
        category: MessageCategory,
        title: String,
        body: String,
        sourceApp: String?,
    ): Result<Unit> {
        if (pairing.parsedStatus != PairingStatus.ACTIVE) {
            return Result.failure(IllegalArgumentException("Link a second phone before sending alerts."))
        }
        return sendRelayedMessage(
            pairingId = pairing.id,
            memberUids = pairing.memberUids,
            senderDeviceName = senderDeviceName,
            category = category,
            title = title,
            body = body,
            sourceApp = sourceApp,
        )
    }

    suspend fun sendRelayedMessage(
        pairingId: String,
        memberUids: List<String>,
        senderDeviceName: String,
        category: MessageCategory,
        title: String,
        body: String,
        sourceApp: String?,
    ): Result<Unit> {
        var docPath = "pairings/$pairingId/messages"
        return try {
            val uid = requireUserId()
            require(PAIRING_CODE_REGEX.matches(pairingId)) {
                "Invalid active link code."
            }
            require(memberUids.size == 2 && uid in memberUids) {
                "You are not an active member of this device link."
            }
            val cleanTitle = title.trim().take(MAX_TITLE_LEN)
            val cleanBody = body.trim().take(MAX_BODY_LEN)
            require(cleanTitle.isNotEmpty()) { "Add a title or sender name." }
            require(cleanBody.isNotEmpty()) { "Message text cannot be empty." }

            val cleanDevice = senderDeviceName.trim().ifBlank { defaultDeviceName() }.take(MAX_DEVICE_NAME_LEN)
            val cleanSource = sourceApp?.trim()?.take(MAX_SOURCE_APP_LEN)?.ifBlank { null }

            val docRef = db.collection("pairings")
                .document(pairingId)
                .collection("messages")
                .document()
            docPath = docRef.path

            val payload = mutableMapOf<String, Any>(
                "pairingId" to pairingId,
                "senderUid" to uid,
                "senderDeviceName" to cleanDevice,
                "memberUids" to memberUids,
                "category" to category.value,
                "title" to cleanTitle,
                "body" to cleanBody,
                "acknowledged" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (cleanSource != null) {
                payload["sourceApp"] = cleanSource
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleAcknowledge(
        pairingId: String,
        messageId: String,
        acknowledged: Boolean,
    ): Result<Unit> {
        var docPath = "pairings/$pairingId/messages/$messageId"
        return try {
            requireUserId()
            require(messageId.isNotBlank()) { "Message ID cannot be blank." }
            val docRef = db.collection("pairings")
                .document(pairingId)
                .collection("messages")
                .document(messageId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "acknowledged" to acknowledged,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(pairingId: String, messageId: String): Result<Unit> {
        var docPath = "pairings/$pairingId/messages/$messageId"
        return try {
            requireUserId()
            require(messageId.isNotBlank()) { "Message ID cannot be blank." }
            db.collection("pairings")
                .document(pairingId)
                .collection("messages")
                .document(messageId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun sanitizeDisplayName(raw: String): String =
        raw.trim().ifBlank { "NotiSms Bridge User" }.take(60)

    private fun generatePairingCode(): String {
        val random = SecureRandom()
        return buildString(6) {
            repeat(6) {
                append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)])
            }
        }
    }

    companion object {
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val PAIRING_CODE_REGEX = Regex("^[A-Z0-9]{6}$")
        const val MAX_DEVICE_NAME_LEN = 40
        const val MAX_TITLE_LEN = 120
        const val MAX_BODY_LEN = 2000
        const val MAX_SOURCE_APP_LEN = 60
    }
}

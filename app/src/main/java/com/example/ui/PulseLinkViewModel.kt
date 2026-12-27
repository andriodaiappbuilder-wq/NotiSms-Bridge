package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppPreferences
import com.example.data.DevicePairing
import com.example.data.DeviceRole
import com.example.data.MessageCategory
import com.example.data.PairingStatus
import com.example.data.PulseLinkRepository
import com.example.data.RelayConfigStore
import com.example.data.SharedMessage
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.friendlyFirestoreMessage
import com.example.relay.SmsInboxReader
import com.example.ui.theme.ThemeMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class PulseLinkViewModel(
    private val repository: PulseLinkRepository,
    private val preferences: AppPreferences,
    private val relayConfigStore: RelayConfigStore,
    private val currentUserId: String,
    private val initialDisplayName: String,
    private val initialEmail: String?,
) : ViewModel() {

    private val _selectedCategory = MutableStateFlow<MessageCategory?>(null)
    val selectedCategory: StateFlow<MessageCategory?> = _selectedCategory.asStateFlow()

    private val _busyAction = MutableStateFlow(false)
    val busyAction: StateFlow<Boolean> = _busyAction.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    private val _incomingPartnerAlert = MutableSharedFlow<SharedMessage>(extraBufferCapacity = 8)
    val incomingPartnerAlert: SharedFlow<SharedMessage> = _incomingPartnerAlert.asSharedFlow()

    private val _knownMessageIds = mutableSetOf<String>()
    private var initialMessagesLoaded = false

    val themeMode: StateFlow<ThemeMode> = preferences.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ThemeMode.DARK)

    val deviceRole: StateFlow<DeviceRole> = preferences.deviceRole
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DeviceRole.BOTH)

    val localAlertsEnabled: StateFlow<Boolean> = preferences.localAlertsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), true)

    val autoForwardNotifications: StateFlow<Boolean> = preferences.autoForwardNotifications
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    val autoForwardSms: StateFlow<Boolean> = preferences.autoForwardSms
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    val profileState: StateFlow<UiState<UserProfile?>> = repository.observeProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing profile", fsError ?: error)
            emit(UiState.Error(friendlyFirestoreMessage(error, "Could not load your profile.")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val pairingsState: StateFlow<UiState<List<DevicePairing>>> = repository.observePairings(currentUserId)
        .map<List<DevicePairing>, UiState<List<DevicePairing>>> { list ->
            UiState.Success(list.filter { it.parsedStatus != PairingStatus.REVOKED })
        }
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing pairings", fsError ?: error)
            emit(UiState.Error(friendlyFirestoreMessage(error, "Could not load linked phones.")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val activePairing: StateFlow<DevicePairing?> = pairingsState
        .map { state ->
            val list = (state as? UiState.Success)?.data.orEmpty()
            list.firstOrNull { it.parsedStatus == PairingStatus.ACTIVE }
                ?: list.firstOrNull { it.parsedStatus == PairingStatus.OPEN }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val messagesState: StateFlow<UiState<List<SharedMessage>>> = activePairing
        .flatMapLatest { pairing ->
            if (pairing == null || pairing.parsedStatus != PairingStatus.ACTIVE) {
                initialMessagesLoaded = false
                _knownMessageIds.clear()
                flowOf<UiState<List<SharedMessage>>>(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(pairing.id, currentUserId)
                    .onEach { list ->
                        if (!initialMessagesLoaded) {
                            _knownMessageIds.addAll(list.map { it.id })
                            initialMessagesLoaded = true
                        } else {
                            val newFromPartner = list.filter {
                                it.id.isNotBlank() &&
                                    it.id !in _knownMessageIds &&
                                    it.senderUid != currentUserId
                            }
                            _knownMessageIds.addAll(list.map { it.id })
                            newFromPartner.forEach { _incomingPartnerAlert.tryEmit(it) }
                        }
                    }
                    .map<List<SharedMessage>, UiState<List<SharedMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val fsError = unwrapFirestoreError(error)
                        if (fsError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing messages", fsError ?: error)
                        emit(UiState.Error(friendlyFirestoreMessage(error, "Could not sync alerts.")))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    init {
        viewModelScope.launch {
            val result = repository.ensureUserProfile(initialDisplayName, initialEmail)
            result.onFailure { error ->
                _feedback.value = friendlyFirestoreMessage(error, "Couldn't initialize profile.")
            }
        }
        // Keep synchronous SharedPreferences cache aligned for background listeners
        viewModelScope.launch {
            combine(activePairing, profileState) { pairing, profileUi ->
                val profile = (profileUi as? UiState.Success)?.data
                val device = profile?.deviceName?.ifBlank { android.os.Build.MODEL ?: "Android Phone" }
                    ?: (android.os.Build.MODEL ?: "Android Phone")
                pairing to device
            }.collect { (pairing, device) ->
                relayConfigStore.updateActivePairing(pairing, device)
            }
        }
        viewModelScope.launch {
            preferences.autoForwardNotifications.collect { enabled ->
                relayConfigStore.setAutoForwardNotifications(enabled)
            }
        }
        viewModelScope.launch {
            preferences.autoForwardSms.collect { enabled ->
                relayConfigStore.setAutoForwardSms(enabled)
            }
        }
    }

    fun selectCategory(category: MessageCategory?) {
        _selectedCategory.value = category
    }

    fun clearFeedback() {
        _feedback.value = null
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setDeviceRole(role: DeviceRole) {
        viewModelScope.launch {
            preferences.setDeviceRole(role)
            when (role) {
                DeviceRole.VIEWER -> {
                    // Viewer-only phone never sends its own notifications/SMS
                    relayConfigStore.setAutoForwardNotifications(false)
                    relayConfigStore.setAutoForwardSms(false)
                    preferences.setAutoForwardNotifications(false)
                    preferences.setAutoForwardSms(false)
                    preferences.setLocalAlertsEnabled(true)
                    repository.updateProfile(currentDeviceName(), true)
                    _feedback.value = "Set to View Only — this phone won't send its alerts."
                }
                DeviceRole.SENDER -> {
                    // Sender-only phone won't pop up or receive partner alerts
                    preferences.setLocalAlertsEnabled(false)
                    repository.updateProfile(currentDeviceName(), false)
                    _feedback.value = "Set to Send Only — partner notifications hidden here."
                }
                DeviceRole.BOTH -> {
                    preferences.setLocalAlertsEnabled(true)
                    repository.updateProfile(currentDeviceName(), true)
                    _feedback.value = "Set to Both Ways — two-way sharing enabled."
                }
            }
        }
    }

    fun setLocalAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setLocalAlertsEnabled(enabled)
            val currentDevice = currentDeviceName()
            repository.updateProfile(currentDevice, enabled)
        }
    }

    fun setAutoForwardNotifications(enabled: Boolean) {
        relayConfigStore.setAutoForwardNotifications(enabled)
        viewModelScope.launch {
            preferences.setAutoForwardNotifications(enabled)
        }
    }

    fun setAutoForwardSms(enabled: Boolean) {
        relayConfigStore.setAutoForwardSms(enabled)
        viewModelScope.launch {
            preferences.setAutoForwardSms(enabled)
        }
    }

    fun syncRecentSms(context: Context) {
        val pairing = activePairing.value
        if (pairing == null || pairing.parsedStatus != PairingStatus.ACTIVE) {
            _feedback.value = "Link a second phone first before syncing texts."
            return
        }
        viewModelScope.launch {
            _busyAction.value = true
            val readResult = SmsInboxReader.readLatestInbox(context, limit = 20)
            readResult.onSuccess { messages ->
                if (messages.isEmpty()) {
                    _feedback.value = "No recent SMS messages found in inbox."
                } else {
                    val existingKeys = ((messagesState.value as? UiState.Success)?.data.orEmpty())
                        .map { "${it.title}|${it.body}" }
                        .toSet()
                    var sentCount = 0
                    val deviceName = currentDeviceName()
                    for (sms in messages.reversed()) {
                        val title = "SMS · ${sms.address}"
                        val key = "$title|${sms.body}"
                        if (key in existingKeys) continue
                        val sendRes = repository.sendRelayedMessage(
                            pairingId = pairing.id,
                            memberUids = pairing.memberUids,
                            senderDeviceName = deviceName,
                            category = MessageCategory.TEXT,
                            title = title,
                            body = sms.body,
                            sourceApp = "Messages",
                        )
                        if (sendRes.isSuccess) sentCount++
                    }
                    _feedback.value = if (sentCount > 0) {
                        "Synced $sentCount recent text${if (sentCount == 1) "" else "s"}."
                    } else {
                        "Recent texts are already synced."
                    }
                }
            }.onFailure { error ->
                _feedback.value = error.localizedMessage ?: "Could not read SMS inbox."
            }
            _busyAction.value = false
        }
    }

    fun updateDeviceName(newName: String, onDone: () -> Unit = {}) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            _feedback.value = "Device name cannot be empty."
            return
        }
        viewModelScope.launch {
            _busyAction.value = true
            val alertsEnabled = localAlertsEnabled.value
            val result = repository.updateProfile(trimmed, alertsEnabled)
            _busyAction.value = false
            result.onSuccess {
                _feedback.value = "Device name updated."
                onDone()
            }.onFailure { error ->
                _feedback.value = friendlyFirestoreMessage(error, "Could not update device name.")
            }
        }
    }

    fun createPairingCode() {
        viewModelScope.launch {
            _busyAction.value = true
            val existing = activePairing.value
            if (existing != null && existing.parsedStatus == PairingStatus.OPEN && existing.hostUid == currentUserId) {
                repository.deleteOpenPairing(existing.id)
            }
            val result = repository.createPairingCode(
                hostDisplayName = currentDisplayName(),
                hostDeviceName = currentDeviceName(),
            )
            _busyAction.value = false
            result.onSuccess { code ->
                _feedback.value = "Link code $code ready. Enter it on your other phone."
            }.onFailure { error ->
                _feedback.value = friendlyFirestoreMessage(error, "Couldn't create link code.")
            }
        }
    }

    fun joinByCode(code: String, onJoined: () -> Unit = {}) {
        val clean = code.trim().uppercase()
        if (!PulseLinkRepository.PAIRING_CODE_REGEX.matches(clean)) {
            _feedback.value = "Enter a 6-character code (letters & numbers)."
            return
        }
        viewModelScope.launch {
            _busyAction.value = true
            val result = repository.joinPairingByCode(
                rawCode = clean,
                partnerDisplayName = currentDisplayName(),
                partnerDeviceName = currentDeviceName(),
            )
            _busyAction.value = false
            result.onSuccess { joinedCode ->
                _feedback.value = "Linked with code $joinedCode!"
                onJoined()
            }.onFailure { error ->
                val message = when (error) {
                    is IllegalArgumentException, is IllegalStateException -> error.message
                    else -> null
                } ?: friendlyFirestoreMessage(error, "Could not link using that code.")
                _feedback.value = message
            }
        }
    }

    fun disconnectPairing(pairing: DevicePairing) {
        viewModelScope.launch {
            _busyAction.value = true
            val result = if (pairing.parsedStatus == PairingStatus.OPEN && pairing.hostUid == currentUserId) {
                repository.deleteOpenPairing(pairing.id)
            } else {
                repository.revokePairing(pairing.id)
            }
            _busyAction.value = false
            result.onSuccess {
                _feedback.value = "Device link disconnected."
            }.onFailure { error ->
                _feedback.value = friendlyFirestoreMessage(error, "Could not disconnect device.")
            }
        }
    }

    fun sendAlert(
        category: MessageCategory,
        title: String,
        body: String,
        sourceApp: String?,
        onSuccess: () -> Unit = {},
    ) {
        val pairing = activePairing.value
        if (pairing == null || pairing.parsedStatus != PairingStatus.ACTIVE) {
            _feedback.value = "Link a second phone on the Link tab first."
            return
        }
        if (title.trim().isEmpty()) {
            _feedback.value = "Enter a short title or sender."
            return
        }
        if (body.trim().isEmpty()) {
            _feedback.value = "Enter a message or alert to share."
            return
        }
        viewModelScope.launch {
            _busyAction.value = true
            val result = repository.sendMessage(
                pairing = pairing,
                senderDeviceName = currentDeviceName(),
                category = category,
                title = title,
                body = body,
                sourceApp = sourceApp,
            )
            _busyAction.value = false
            result.onSuccess {
                _feedback.value = "Shared in real time."
                onSuccess()
            }.onFailure { error ->
                _feedback.value = friendlyFirestoreMessage(error, "Failed to share alert.")
            }
        }
    }

    fun toggleAcknowledge(message: SharedMessage) {
        viewModelScope.launch {
            val result = repository.toggleAcknowledge(
                pairingId = message.pairingId,
                messageId = message.id,
                acknowledged = !message.acknowledged,
            )
            result.onFailure { error ->
                _feedback.value = friendlyFirestoreMessage(error, "Could not update status.")
            }
        }
    }

    fun deleteMessage(message: SharedMessage) {
        viewModelScope.launch {
            val result = repository.deleteMessage(
                pairingId = message.pairingId,
                messageId = message.id,
            )
            result.onFailure { error ->
                _feedback.value = friendlyFirestoreMessage(error, "Could not delete alert.")
            }
        }
    }

    private fun currentDisplayName(): String {
        val profile = (profileState.value as? UiState.Success)?.data
        return profile?.displayName?.ifBlank { initialDisplayName } ?: initialDisplayName
    }

    private fun currentDeviceName(): String {
        val profile = (profileState.value as? UiState.Success)?.data
        return profile?.deviceName?.ifBlank { android.os.Build.MODEL ?: "Android Phone" }
            ?: (android.os.Build.MODEL ?: "Android Phone")
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private companion object {
        const val TAG = "PulseLinkVM"
        const val STOP_TIMEOUT_MS = 5000L
    }
}

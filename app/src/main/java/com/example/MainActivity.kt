package com.example

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.signOut
import com.example.data.AppPreferences
import com.example.data.DeviceRole
import com.example.data.PairingStatus
import com.example.data.PulseLinkRepository
import com.example.data.RelayConfigStore
import com.example.data.UiState
import com.example.relay.RelayPermissionUtils
import com.example.ui.PulseLinkViewModel
import com.example.ui.components.ComposeAlertSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.LinkDeviceScreen
import com.example.ui.screens.RelayFeedScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.PulseLinkTheme
import com.example.ui.theme.ThemeMode
import com.example.util.LocalNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow

private data class SharedDraft(
    val title: String,
    val body: String,
    val sourceApp: String = "Share Sheet",
)

private enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    FEED(R.string.nav_feed, Icons.Filled.NotificationsActive, Icons.Outlined.NotificationsActive, "nav_feed"),
    LINK(R.string.nav_link, Icons.Filled.Link, Icons.Outlined.Link, "nav_link"),
    SETTINGS(R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings"),
}

class MainActivity : ComponentActivity() {
    private val pendingShareDraft = MutableStateFlow<SharedDraft?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        LocalNotificationHelper.ensureChannel(this)
        handleIncomingShareIntent(intent)

        setContent {
            val preferences = remember { AppPreferences(applicationContext) }
            val themeMode by preferences.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.DARK)
            val shareDraft by pendingShareDraft.collectAsStateWithLifecycle()

            PulseLinkTheme(themeMode = themeMode) {
                AppRoot(
                    preferences = preferences,
                    pendingShare = shareDraft,
                    onConsumeShare = { pendingShareDraft.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
            if (sharedText.isNotEmpty()) {
                pendingShareDraft.value = SharedDraft(
                    title = sharedSubject.ifBlank { "Shared from app" },
                    body = sharedText,
                    sourceApp = "Share Sheet",
                )
            }
        }
    }
}

@Composable
private fun AppRoot(
    preferences: AppPreferences,
    pendingShare: SharedDraft?,
    onConsumeShare: () -> Unit,
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            PulseLinkApp(
                user = user,
                preferences = preferences,
                pendingShare = pendingShare,
                onConsumeShare = onConsumeShare,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PulseLinkApp(
    user: FirebaseUser,
    preferences: AppPreferences,
    pendingShare: SharedDraft?,
    onConsumeShare: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val relayConfigStore = remember(context) { RelayConfigStore(context) }

    val viewModel: PulseLinkViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                PulseLinkViewModel(
                    repository = PulseLinkRepository(db),
                    preferences = preferences,
                    relayConfigStore = relayConfigStore,
                    currentUserId = user.uid,
                    initialDisplayName = user.displayName ?: "NotiSms Bridge User",
                    initialEmail = user.email,
                )
            }
        },
    )

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val activePairing by viewModel.activePairing.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val busyAction by viewModel.busyAction.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val deviceRole by viewModel.deviceRole.collectAsStateWithLifecycle()
    val localAlertsEnabled by viewModel.localAlertsEnabled.collectAsStateWithLifecycle()
    val autoForwardNotifications by viewModel.autoForwardNotifications.collectAsStateWithLifecycle()
    val autoForwardSms by viewModel.autoForwardSms.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(AppTab.FEED) }
    var showComposeSheet by remember { mutableStateOf(false) }
    var composeDraft by remember { mutableStateOf<SharedDraft?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var listenerGranted by remember {
        mutableStateOf(RelayPermissionUtils.isNotificationListenerEnabled(context))
    }
    var smsGranted by remember {
        mutableStateOf(RelayPermissionUtils.hasSmsPermissions(context))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerGranted = RelayPermissionUtils.isNotificationListenerEnabled(context)
                smsGranted = RelayPermissionUtils.hasSmsPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(feedback) {
        val msg = feedback ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }

    LaunchedEffect(pendingShare) {
        if (pendingShare != null) {
            composeDraft = pendingShare
            currentTab = AppTab.FEED
            showComposeSheet = true
            onConsumeShare()
        }
    }

    LaunchedEffect(viewModel, localAlertsEnabled, deviceRole) {
        viewModel.incomingPartnerAlert.collect { incoming ->
            if (localAlertsEnabled && deviceRole != DeviceRole.SENDER) {
                LocalNotificationHelper.showRelayedAlert(context, incoming)
            }
        }
    }

    val profile = (profileState as? UiState.Success)?.data
    val displayName = profile?.displayName?.ifBlank { user.displayName ?: "NotiSms Bridge User" }
        ?: (user.displayName ?: "NotiSms Bridge User")
    val deviceName = profile?.deviceName?.ifBlank { Build.MODEL ?: "Android Phone" }
        ?: (Build.MODEL ?: "Android Phone")
    val messageCount = (messagesState as? UiState.Success)?.data?.size ?: 0
    val isActiveLink = activePairing?.parsedStatus == PairingStatus.ACTIVE

    if (showComposeSheet) {
        ComposeAlertSheet(
            initialTitle = composeDraft?.title.orEmpty(),
            initialBody = composeDraft?.body.orEmpty(),
            initialSourceApp = composeDraft?.sourceApp.orEmpty(),
            isBusy = busyAction,
            onDismiss = {
                showComposeSheet = false
                composeDraft = null
            },
            onSend = { category, title, body, sourceApp ->
                viewModel.sendAlert(
                    category = category,
                    title = title,
                    body = body,
                    sourceApp = sourceApp,
                    onSuccess = {
                        showComposeSheet = false
                        composeDraft = null
                    },
                )
            },
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = when (currentTab) {
                                AppTab.FEED -> stringResource(R.string.app_name)
                                AppTab.LINK -> "Link Phones"
                                AppTab.SETTINGS -> "Settings"
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            },
            floatingActionButton = {
                if (currentTab == AppTab.FEED && isActiveLink) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            composeDraft = null
                            showComposeSheet = true
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = stringResource(R.string.cd_compose_alert),
                            )
                        },
                        text = { Text(stringResource(R.string.send_alert)) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("fab_send_alert"),
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        AppTab.FEED -> RelayFeedScreen(
                            currentUserId = user.uid,
                            activePairing = activePairing,
                            messagesState = messagesState,
                            selectedCategory = selectedCategory,
                            deviceRole = deviceRole,
                            autoForwardNotifsActive = autoForwardNotifications && listenerGranted,
                            autoForwardSmsActive = autoForwardSms && smsGranted,
                            onSelectCategory = viewModel::selectCategory,
                            onGoToLink = { currentTab = AppTab.LINK },
                            onGoToSettings = { currentTab = AppTab.SETTINGS },
                            onOpenCompose = {
                                composeDraft = null
                                showComposeSheet = true
                            },
                            onToggleAck = viewModel::toggleAcknowledge,
                            onDeleteMessage = viewModel::deleteMessage,
                        )

                        AppTab.LINK -> LinkDeviceScreen(
                            currentUserId = user.uid,
                            myDeviceName = deviceName,
                            deviceRole = deviceRole,
                            activePairing = activePairing,
                            messageCount = messageCount,
                            isBusy = busyAction,
                            onSelectDeviceRole = viewModel::setDeviceRole,
                            onCreateCode = viewModel::createPairingCode,
                            onJoinCode = { code ->
                                viewModel.joinByCode(code) {
                                    currentTab = AppTab.FEED
                                }
                            },
                            onDisconnect = viewModel::disconnectPairing,
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            displayName = displayName,
                            email = user.email,
                            deviceName = deviceName,
                            isLinked = isActiveLink,
                            isBusy = busyAction,
                            deviceRole = deviceRole,
                            localAlertsEnabled = localAlertsEnabled,
                            autoForwardNotifications = autoForwardNotifications,
                            autoForwardSms = autoForwardSms,
                            themeMode = themeMode,
                            onUpdateDeviceName = { name -> viewModel.updateDeviceName(name) },
                            onSelectDeviceRole = viewModel::setDeviceRole,
                            onToggleLocalAlerts = viewModel::setLocalAlertsEnabled,
                            onToggleAutoForwardNotifications = viewModel::setAutoForwardNotifications,
                            onToggleAutoForwardSms = viewModel::setAutoForwardSms,
                            onSyncRecentSms = { viewModel.syncRecentSms(context) },
                            onSelectTheme = viewModel::setThemeMode,
                            onSignOut = {
                                relayConfigStore.clearPairing()
                                signOut(credentialManager, scope)
                            },
                        )
                    }
                }
            }
        }
    }
}

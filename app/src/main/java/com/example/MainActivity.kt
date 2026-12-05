package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.notifications.MeshNotificationHelper
import com.example.ui.MainViewModel
import com.example.ui.components.BottomNavDestination
import com.example.ui.components.GlassBottomNavBar
import com.example.ui.components.LiquidGlassBackground
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.ProvideAppStrings
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.EmergencyScreen
import com.example.ui.screens.NearbyScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.OwnerUpdateScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.WallpaperPickerScreen
import com.example.ui.theme.CampusMeshTheme

object Routes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val CHATS = "chats"
    const val CONTACTS = "contacts"
    const val NEARBY = "nearby"
    const val EMERGENCY = "emergency"
    const val SETTINGS = "settings"
    const val CHAT_DETAIL = "chat/{contactId}"
    const val WALLPAPER = "wallpaper/{contactId}"
    const val OWNER_CENTER = "owner_center"

    fun chatDetail(contactId: String) = "chat/$contactId"
    fun wallpaper(contactId: String) = "wallpaper/$contactId"
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val deepLinkContactId = mutableStateOf<String?>(null)
    private val deepLinkSection = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            CampusMeshTheme(settings = settings) {
                ProvideAppStrings(languageCode = settings.languageCode) {
                    CampusMeshRoot(
                        viewModel = viewModel,
                        deepLinkContactId = deepLinkContactId.value,
                        deepLinkSection = deepLinkSection.value,
                        onClearDeepLinks = {
                            deepLinkContactId.value = null
                            deepLinkSection.value = null
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(MeshNotificationHelper.EXTRA_NAVIGATE_CONTACT_ID)?.let {
            deepLinkContactId.value = it
        }
        if (intent.getBooleanExtra(MeshNotificationHelper.EXTRA_OPEN_EMERGENCY, false)) {
            deepLinkSection.value = Routes.EMERGENCY
        } else if (intent.getBooleanExtra(MeshNotificationHelper.EXTRA_OPEN_CONTACTS, false)) {
            deepLinkSection.value = Routes.CONTACTS
        }
    }
}

@Composable
private fun CampusMeshRoot(
    viewModel: MainViewModel,
    deepLinkContactId: String?,
    deepLinkSection: String?,
    onClearDeepLinks: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val strings = LocalAppStrings.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val identity by viewModel.identity.collectAsStateWithLifecycle()
    val activeConversations by viewModel.activeConversations.collectAsStateWithLifecycle()
    val archivedConversations by viewModel.archivedConversations.collectAsStateWithLifecycle()
    val totalUnread by viewModel.totalUnreadCount.collectAsStateWithLifecycle()
    val pairedContacts by viewModel.pairedContacts.collectAsStateWithLifecycle()
    val pendingRequests by viewModel.pendingPairingRequests.collectAsStateWithLifecycle()
    val blockedContacts by viewModel.blockedContacts.collectAsStateWithLifecycle()
    val emergencyMessages by viewModel.emergencyMessages.collectAsStateWithLifecycle()
    val nearbyPeers by viewModel.nearbyPeers.collectAsStateWithLifecycle()
    val transportStatus by viewModel.transportStatus.collectAsStateWithLifecycle()
    val pendingRelayCount by viewModel.pendingRelayCount.collectAsStateWithLifecycle()
    val voiceBytes by viewModel.voiceStorageBytes.collectAsStateWithLifecycle()
    val receivedFileBytes by viewModel.receivedFileBytes.collectAsStateWithLifecycle()
    val relayBytes by viewModel.relayStorageBytes.collectAsStateWithLifecycle()
    val backupRecords by viewModel.backupRecords.collectAsStateWithLifecycle()
    val ownerLogs by viewModel.ownerLogs.collectAsStateWithLifecycle()
    val relayServiceRunning by viewModel.relayServiceRunning.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()
    val recordingState by viewModel.recordingState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val ownerAuthState by viewModel.ownerAuthState.collectAsStateWithLifecycle()
    val ownerUploadProgress by viewModel.ownerUploadProgress.collectAsStateWithLifecycle()
    val lastZipReport by viewModel.lastZipReport.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route

    LaunchedEffect(deepLinkContactId, deepLinkSection, identity) {
        if (identity != null) {
            deepLinkContactId?.let { id ->
                navController.navigate(Routes.chatDetail(id))
                onClearDeepLinks()
            }
            deepLinkSection?.let { sec ->
                navController.navigate(sec) { launchSingleTop = true }
                onClearDeepLinks()
            }
        }
    }

    val mainTabRoutes = setOf(Routes.CHATS, Routes.CONTACTS, Routes.NEARBY, Routes.EMERGENCY, Routes.SETTINGS)
    val showBottomBar = currentRoute in mainTabRoutes

    val bottomDestinations = listOf(
        BottomNavDestination(
            route = Routes.CHATS,
            label = strings.navChats,
            selectedIcon = Icons.Filled.ChatBubble,
            unselectedIcon = Icons.Outlined.ChatBubbleOutline,
            badgeCount = totalUnread
        ),
        BottomNavDestination(
            route = Routes.CONTACTS,
            label = strings.navContacts,
            selectedIcon = Icons.Filled.Contacts,
            unselectedIcon = Icons.Outlined.Contacts,
            badgeCount = pendingRequests.size
        ),
        BottomNavDestination(
            route = Routes.NEARBY,
            label = strings.navNearby,
            selectedIcon = Icons.Filled.Radar,
            unselectedIcon = Icons.Outlined.Radar,
            badgeCount = nearbyPeers.size
        ),
        BottomNavDestination(
            route = Routes.EMERGENCY,
            label = strings.navEmergency,
            selectedIcon = Icons.Filled.Warning,
            unselectedIcon = Icons.Outlined.WarningAmber
        ),
        BottomNavDestination(
            route = Routes.SETTINGS,
            label = strings.navSettings,
            selectedIcon = Icons.Filled.Settings,
            unselectedIcon = Icons.Outlined.Settings
        )
    )

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { _ ->
        LiquidGlassBackground {
            Box(modifier = Modifier.fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = Routes.SPLASH,
                    enterTransition = { fadeIn(tween(220)) },
                    exitTransition = { fadeOut(tween(180)) }
                ) {
                    composable(Routes.SPLASH) {
                        SplashScreen(
                            onFinished = {
                                val next = if (identity != null && settings.onboardingCompleted) {
                                    Routes.CHATS
                                } else {
                                    Routes.ONBOARDING
                                }
                                navController.navigate(next) {
                                    popUpTo(Routes.SPLASH) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable(Routes.ONBOARDING) {
                        OnboardingScreen(
                            onCreateIdentity = { name, dept ->
                                viewModel.initializeIdentity(name, dept)
                                navController.navigate(Routes.CHATS) {
                                    popUpTo(Routes.ONBOARDING) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable(Routes.CHATS) {
                        ChatsScreen(
                            conversations = activeConversations,
                            archivedConversations = archivedConversations,
                            contacts = pairedContacts,
                            transportStatus = transportStatus,
                            relayEnabled = settings.relayEnabled,
                            onOpenChat = { contactId -> navController.navigate(Routes.chatDetail(contactId)) },
                            onPinConversation = viewModel::setPinned,
                            onArchiveConversation = viewModel::setArchived,
                            onDeleteConversation = viewModel::deleteConversation,
                            onGoToContacts = {
                                navController.navigate(Routes.CONTACTS) { launchSingleTop = true }
                            }
                        )
                    }

                    composable(Routes.CONTACTS) {
                        val personalQr = remember(identity) { viewModel.buildPersonalQrPayload() }
                        ContactsScreen(
                            contacts = pairedContacts,
                            pendingRequests = pendingRequests,
                            personalQrPayload = personalQr,
                            fingerprintProvider = viewModel::fingerprintFor,
                            onPairFromQr = viewModel::pairContactFromQr,
                            onAcceptRequest = viewModel::acceptPairingRequest,
                            onRejectRequest = viewModel::rejectPairingRequest,
                            onToggleBlock = viewModel::toggleBlockContact,
                            onToggleEmergency = viewModel::toggleEmergencyContact,
                            onRemoveContact = viewModel::removeContact,
                            onOpenChat = { contactId -> navController.navigate(Routes.chatDetail(contactId)) }
                        )
                    }

                    composable(Routes.NEARBY) {
                        NearbyScreen(
                            peers = nearbyPeers,
                            transportStatus = transportStatus,
                            settings = settings,
                            pendingRelayCount = pendingRelayCount,
                            onToggleDiscovery = viewModel::setDiscoveryEnabled,
                            onToggleRelay = viewModel::setRelayEnabled,
                            onRefreshHardware = { viewModel.meshRouter.refreshHardwareStatus() },
                            onConnectPeer = viewModel::connectPeer,
                            onDisconnectPeer = viewModel::disconnectPeer,
                            onRequestPair = viewModel::sendPairRequestToPeer
                        )
                    }

                    composable(Routes.EMERGENCY) {
                        EmergencyScreen(
                            contacts = pairedContacts,
                            emergencyMessages = emergencyMessages,
                            optInBroadcast = settings.emergencyOptInBroadcast,
                            onToggleOptInBroadcast = viewModel::setEmergencyOptIn,
                            onSendUrgentPrivate = viewModel::sendEmergencyPrivate,
                            onSendBroadcast = viewModel::sendEmergencyBroadcast
                        )
                    }

                    composable(Routes.SETTINGS) {
                        SettingsScreen(
                            settings = settings,
                            identity = identity,
                            blockedContacts = blockedContacts,
                            backupRecords = backupRecords,
                            voiceBytes = voiceBytes,
                            receivedFileBytes = receivedFileBytes,
                            relayBytes = relayBytes,
                            relayServiceRunning = relayServiceRunning,
                            backupBusy = backupBusy,
                            fingerprintProvider = viewModel::fingerprintFor,
                            onSetThemeMode = viewModel::setThemeMode,
                            onSetGlassIntensity = viewModel::setGlassIntensity,
                            onSetAccentTheme = viewModel::setAccentTheme,
                            onSetReducedMotion = viewModel::setReducedMotion,
                            onSetLanguage = viewModel::setLanguage,
                            onSetRelay = viewModel::setRelayEnabled,
                            onSetDiscovery = viewModel::setDiscoveryEnabled,
                            onSetVisibility = viewModel::setVisibility,
                            onSetBatterySaver = viewModel::setBatterySaver,
                            onToggleForegroundRelay = viewModel::toggleForegroundRelayService,
                            onSetSound = viewModel::setSoundEnabled,
                            onSetVibration = viewModel::setVibrationEnabled,
                            onSetPreviews = viewModel::setShowPreviews,
                            onSetQuietMode = viewModel::setQuietMode,
                            onUnblockContact = { id -> viewModel.toggleBlockContact(id, false) },
                            onPurgeExpired = viewModel::purgeExpiredData,
                            onClearTempRelay = viewModel::clearTempRelayFiles,
                            onExportBackup = viewModel::exportBackup,
                            onRestoreBackup = viewModel::restoreBackup,
                            onUpdateProfile = viewModel::updateProfile,
                            onOpenOwnerCenter = { navController.navigate(Routes.OWNER_CENTER) }
                        )
                    }

                    composable(
                        route = Routes.CHAT_DETAIL,
                        arguments = listOf(navArgument("contactId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val contactId = backStackEntry.arguments?.getString("contactId") ?: return@composable
                        val contact by viewModel.observeContact(contactId).collectAsStateWithLifecycle(null)
                        val conversation by viewModel.observeConversation(contactId).collectAsStateWithLifecycle(null)
                        val messages by viewModel.observeMessages(contactId).collectAsStateWithLifecycle(emptyList())

                        ChatDetailScreen(
                            contact = contact,
                            conversation = conversation,
                            messages = messages,
                            allContacts = pairedContacts.filter { it.contactId != contactId },
                            recordingState = recordingState,
                            playbackState = playbackState,
                            voiceManager = viewModel.voiceManager,
                            onBack = { navController.popBackStack() },
                            onOpenWallpaper = { navController.navigate(Routes.wallpaper(contactId)) },
                            onMarkRead = { viewModel.markConversationRead(contactId) },
                            onSendText = { text, rId, rPrev ->
                                viewModel.sendTextMessage(contactId, text, rId, rPrev)
                            },
                            onSendVoice = { viewModel.sendVoiceNote(contactId) },
                            onSendImageUri = { uri -> viewModel.sendImageFromUri(contactId, uri) },
                            onSendVideoUri = { uri -> viewModel.sendShortVideoFromUri(contactId, uri) },
                            onSendDocumentUri = { uri -> viewModel.sendDocumentFromUri(contactId, uri) },
                            onForwardMessage = viewModel::forwardMessage,
                            onDeleteMessages = viewModel::deleteMessages
                        )
                    }

                    composable(
                        route = Routes.WALLPAPER,
                        arguments = listOf(navArgument("contactId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val contactId = backStackEntry.arguments?.getString("contactId") ?: return@composable
                        val conversation by viewModel.observeConversation(contactId).collectAsStateWithLifecycle(null)

                        WallpaperPickerScreen(
                            conversation = conversation,
                            onBack = { navController.popBackStack() },
                            onApplyWallpaper = { type, value, dim ->
                                viewModel.updateWallpaper(contactId, type, value, dim)
                            },
                            onApplyGalleryUri = { uri, dim ->
                                viewModel.applyGalleryWallpaper(contactId, uri, dim)
                            }
                        )
                    }

                    composable(Routes.OWNER_CENTER) {
                        OwnerUpdateScreen(
                            initialBackendUrl = settings.ownerBackendUrl,
                            authState = ownerAuthState,
                            signingSha256 = remember { viewModel.ownerManager.getAppSigningSha256() },
                            zipReport = lastZipReport,
                            uploadProgress = ownerUploadProgress,
                            auditLogs = ownerLogs,
                            onBack = { navController.popBackStack() },
                            onAuthenticate = viewModel::authenticateOwner,
                            onLockSession = { viewModel.ownerManager.lockSession() },
                            onValidateZip = viewModel::validateOwnerZip,
                            onUploadZip = viewModel::uploadOwnerZip,
                            onDownloadSourceZip = viewModel::downloadOwnerSourceZip
                        )
                    }
                }

                if (showBottomBar) {
                    GlassBottomNavBar(
                        destinations = bottomDestinations,
                        currentRoute = currentRoute ?: Routes.CHATS,
                        onSelect = { route ->
                            navController.navigate(route) {
                                popUpTo(Routes.CHATS) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }
}

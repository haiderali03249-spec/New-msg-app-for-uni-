package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.CampusMeshApp
import com.example.backup.BackupResult
import com.example.crypto.QrPairingCodec
import com.example.data.db.AttachmentEntity
import com.example.data.db.BackupRecordEntity
import com.example.data.db.ContactEntity
import com.example.data.db.ConversationEntity
import com.example.data.db.ConversationWithContact
import com.example.data.db.LocalIdentityEntity
import com.example.data.db.MessageEntity
import com.example.data.db.MessageType
import com.example.data.db.MessageWithAttachment
import com.example.data.db.OwnerUpdateLogEntity
import com.example.data.db.PairingStatus
import com.example.data.db.RelayPacketEntity
import com.example.data.db.TransferState
import com.example.data.db.WallpaperType
import com.example.data.prefs.AccentTheme
import com.example.data.prefs.AppSettings
import com.example.data.prefs.DeviceVisibility
import com.example.data.prefs.ThemeMode
import com.example.media.AttachmentValidationResult
import com.example.media.VoicePlaybackState
import com.example.media.VoiceRecordingState
import com.example.mesh.MeshEvent
import com.example.mesh.MeshRelayForegroundService
import com.example.mesh.NearbyPeer
import com.example.mesh.TransportStatus
import com.example.owner.OwnerAuthState
import com.example.owner.ZipValidationReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as CampusMeshApp
    private val container = app.container
    private val db = container.database
    private val settingsRepo = container.settingsRepository
    private val crypto = container.cryptoEngine
    val meshRouter = container.meshRouter
    val voiceManager = container.voiceAudioManager
    val attachmentManager = container.attachmentManager
    val ownerManager = container.ownerUpdateManager

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val identity: StateFlow<LocalIdentityEntity?> = db.localIdentityDao().observeIdentity()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeConversations: StateFlow<List<ConversationWithContact>> =
        db.conversationDao().observeActiveConversations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedConversations: StateFlow<List<ConversationWithContact>> =
        db.conversationDao().observeArchivedConversations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalUnreadCount: StateFlow<Int> =
        db.conversationDao().observeTotalUnreadCount()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val pairedContacts: StateFlow<List<ContactEntity>> =
        db.contactDao().observePairedContacts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingPairingRequests: StateFlow<List<ContactEntity>> =
        db.contactDao().observePendingRequests()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val emergencyContacts: StateFlow<List<ContactEntity>> =
        db.contactDao().observeEmergencyContacts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val blockedContacts: StateFlow<List<ContactEntity>> =
        db.contactDao().observeBlockedContacts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val emergencyMessages: StateFlow<List<MessageEntity>> =
        db.messageDao().observeEmergencyMessages()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val nearbyPeers: StateFlow<List<NearbyPeer>> =
        meshRouter.nearbyPeers
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val transportStatus: StateFlow<TransportStatus> =
        meshRouter.transportStatus
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TransportStatus())

    val pendingRelayCount: StateFlow<Int> =
        db.relayDao().observePendingRelayCount()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val relayPackets: StateFlow<List<RelayPacketEntity>> =
        db.relayDao().observeAllRelayPackets()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val voiceStorageBytes: StateFlow<Long> =
        db.attachmentDao().observeVoiceBytes()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val receivedFileBytes: StateFlow<Long> =
        db.attachmentDao().observeReceivedFileBytes()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val relayStorageBytes: StateFlow<Long> =
        db.relayDao().observeRelayStorageBytes()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val backupRecords: StateFlow<List<BackupRecordEntity>> =
        db.recordsDao().observeBackups()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val ownerLogs: StateFlow<List<OwnerUpdateLogEntity>> =
        db.recordsDao().observeOwnerLogs()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val relayServiceRunning: StateFlow<Boolean> = MeshRelayForegroundService.isRunning
    val recordingState: StateFlow<VoiceRecordingState> = voiceManager.recordingState
    val playbackState: StateFlow<VoicePlaybackState> = voiceManager.playbackState
    val ownerAuthState: StateFlow<OwnerAuthState> = ownerManager.authState
    val ownerUploadProgress: StateFlow<Float> = ownerManager.uploadProgress

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastEvents = _toastEvents.asSharedFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _lastZipReport = MutableStateFlow<ZipValidationReport?>(null)
    val lastZipReport: StateFlow<ZipValidationReport?> = _lastZipReport.asStateFlow()

    init {
        viewModelScope.launch {
            meshRouter.events.collect { ev ->
                when (ev) {
                    is MeshEvent.PairingRequestReceived ->
                        _toastEvents.emit("Pairing request from ${ev.contact.displayName}")
                    is MeshEvent.RouteUnavailable ->
                        _toastEvents.emit(ev.reason)
                    is MeshEvent.Error ->
                        _toastEvents.emit(ev.message)
                    is MeshEvent.Info ->
                        _toastEvents.emit(ev.message)
                }
            }
        }
    }

    fun initializeIdentity(displayName: String, department: String) {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) {
            emitToast("Please enter a display name.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val generated = crypto.generateIdentity()
            db.localIdentityDao().upsertIdentity(
                LocalIdentityEntity(
                    deviceId = generated.deviceId,
                    displayName = cleanName,
                    department = department.trim(),
                    ecdhPublicKeyBase64 = generated.ecdhPublicKeyBase64,
                    signingPublicKeyBase64 = generated.signingPublicKeyBase64,
                    wrappedEcdhPrivateKeyBase64 = generated.wrappedEcdhPrivateKeyBase64,
                    wrappedSigningPrivateKeyBase64 = generated.wrappedSigningPrivateKeyBase64,
                    createdAt = System.currentTimeMillis()
                )
            )
            settingsRepo.setOnboardingCompleted(true)
            meshRouter.refreshHardwareStatus()
        }
    }

    fun updateProfile(displayName: String, department: String) {
        val clean = displayName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val cur = db.localIdentityDao().getIdentity() ?: return@launch
            db.localIdentityDao().upsertIdentity(
                cur.copy(displayName = clean, department = department.trim())
            )
            emitToast("Profile updated")
        }
    }

    fun buildPersonalQrPayload(): String? {
        val id = identity.value ?: return null
        val signPriv = runCatching { crypto.unwrapPrivateKey(id.wrappedSigningPrivateKeyBase64) }.getOrNull()
            ?: return null
        val signedData = "${id.deviceId}|${id.ecdhPublicKeyBase64}|${id.signingPublicKeyBase64}"
            .toByteArray(Charsets.UTF_8)
        val sig = crypto.signPacketMetadata(signPriv, signedData)
        return QrPairingCodec.encode(
            deviceId = id.deviceId,
            displayName = id.displayName,
            department = id.department,
            ecdhPublicKeyBase64 = id.ecdhPublicKeyBase64,
            signingPublicKeyBase64 = id.signingPublicKeyBase64,
            signatureBase64 = sig
        )
    }

    fun pairContactFromQr(rawQr: String): Boolean {
        val result = QrPairingCodec.decodeAndVerify(rawQr, crypto)
        val card = result.getOrElse { err ->
            emitToast("Invalid QR: ${err.message}")
            return false
        }
        val localId = identity.value?.deviceId
        if (card.deviceId == localId) {
            emitToast("You cannot pair with your own QR code.")
            return false
        }
        viewModelScope.launch(Dispatchers.IO) {
            db.contactDao().upsertContact(
                ContactEntity(
                    contactId = card.deviceId,
                    displayName = card.displayName,
                    department = card.department,
                    ecdhPublicKeyBase64 = card.ecdhPublicKeyBase64,
                    signingPublicKeyBase64 = card.signingPublicKeyBase64,
                    isVerified = true,
                    pairingStatus = PairingStatus.PAIRED
                )
            )
            db.conversationDao().insertIfMissing(
                ConversationEntity(conversationId = card.deviceId, contactId = card.deviceId)
            )
            emitToast("Verified and paired with ${card.displayName}")
        }
        return true
    }

    fun acceptPairingRequest(contactId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.contactDao().updatePairingStatus(contactId, PairingStatus.PAIRED, verified = true)
            db.conversationDao().insertIfMissing(
                ConversationEntity(conversationId = contactId, contactId = contactId)
            )
            emitToast("Contact pairing accepted")
        }
    }

    fun rejectPairingRequest(contactId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.contactDao().deleteContact(contactId)
            emitToast("Pairing request rejected")
        }
    }

    fun toggleBlockContact(contactId: String, block: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.contactDao().setBlocked(contactId, block)
            emitToast(if (block) "Contact blocked" else "Contact unblocked")
        }
    }

    fun toggleEmergencyContact(contactId: String, isEmergency: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.contactDao().setEmergencyContact(contactId, isEmergency)
        }
    }

    fun removeContact(contactId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.contactDao().deleteContact(contactId)
            emitToast("Contact removed")
        }
    }

    fun observeMessages(conversationId: String): Flow<List<MessageWithAttachment>> =
        db.messageDao().observeMessages(conversationId)

    fun observeConversation(conversationId: String): Flow<ConversationEntity?> =
        db.conversationDao().observeConversation(conversationId)

    fun observeContact(contactId: String): Flow<ContactEntity?> =
        db.contactDao().observeContact(contactId)

    fun markConversationRead(conversationId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.conversationDao().markRead(conversationId)
        }
    }

    fun sendTextMessage(
        contactId: String,
        text: String,
        replyToId: String? = null,
        replyPreview: String? = null
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val res = meshRouter.sendPrivateMessage(
                contactId = contactId,
                messageType = MessageType.TEXT,
                textContent = clean,
                replyToMessageId = replyToId,
                replyPreview = replyPreview
            )
            if (res.isFailure) {
                emitToast(res.exceptionOrNull()?.message ?: "Send failed")
            }
        }
    }

    fun sendVoiceNote(contactId: String) {
        val recorded = voiceManager.consumeRecordedFile() ?: return
        val file = File(recorded.first)
        if (!file.exists()) return
        viewModelScope.launch(Dispatchers.IO) {
            val bytes = file.readBytes()
            val att = AttachmentEntity(
                attachmentId = UUID.randomUUID().toString(),
                messageId = "",
                fileName = file.name,
                mimeType = "audio/mp4",
                byteSize = bytes.size.toLong(),
                localPath = file.absolutePath,
                sha256Hex = crypto.sha256Hex(bytes),
                durationMs = recorded.second,
                transferProgress = 1f,
                transferState = TransferState.PENDING
            )
            meshRouter.sendPrivateMessage(
                contactId = contactId,
                messageType = MessageType.VOICE,
                textContent = "",
                attachment = att
            )
        }
    }

    fun sendImageFromUri(contactId: String, uri: Uri, caption: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            when (val res = attachmentManager.prepareImageAttachment(uri)) {
                is AttachmentValidationResult.Invalid -> emitToast(res.reason)
                is AttachmentValidationResult.Valid -> {
                    meshRouter.sendPrivateMessage(
                        contactId = contactId,
                        messageType = MessageType.IMAGE,
                        textContent = caption,
                        attachment = res.attachment
                    )
                }
            }
        }
    }

    fun sendShortVideoFromUri(contactId: String, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val res = attachmentManager.prepareShortVideoAttachment(uri)) {
                is AttachmentValidationResult.Invalid -> emitToast(res.reason)
                is AttachmentValidationResult.Valid -> {
                    meshRouter.sendPrivateMessage(
                        contactId = contactId,
                        messageType = MessageType.VIDEO,
                        textContent = "",
                        attachment = res.attachment
                    )
                }
            }
        }
    }

    fun sendDocumentFromUri(contactId: String, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val res = attachmentManager.prepareDocumentAttachment(uri)) {
                is AttachmentValidationResult.Invalid -> emitToast(res.reason)
                is AttachmentValidationResult.Valid -> {
                    meshRouter.sendPrivateMessage(
                        contactId = contactId,
                        messageType = MessageType.DOCUMENT,
                        textContent = res.attachment.fileName,
                        attachment = res.attachment
                    )
                }
            }
        }
    }

    fun forwardMessage(message: MessageEntity, targetContactId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val att = message.attachmentId?.let { db.attachmentDao().getAttachment(it) }
            meshRouter.sendPrivateMessage(
                contactId = targetContactId,
                messageType = message.type,
                textContent = message.textContent,
                attachment = att?.copy(attachmentId = UUID.randomUUID().toString(), messageId = "")
            )
            emitToast("Message forwarded")
        }
    }

    fun deleteMessages(messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            db.messageDao().deleteMessages(messageIds)
        }
    }

    fun setPinned(conversationId: String, pinned: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.conversationDao().setPinned(conversationId, pinned)
        }
    }

    fun setArchived(conversationId: String, archived: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.conversationDao().setArchived(conversationId, archived)
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.messageDao().deleteConversationMessages(conversationId)
            db.conversationDao().deleteConversation(conversationId)
        }
    }

    fun updateWallpaper(conversationId: String, type: String, value: String, dimAlpha: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            db.conversationDao().insertIfMissing(
                ConversationEntity(conversationId = conversationId, contactId = conversationId)
            )
            db.conversationDao().updateWallpaper(conversationId, type, value, dimAlpha)
            emitToast("Chat wallpaper updated")
        }
    }

    fun applyGalleryWallpaper(conversationId: String, uri: Uri, dimAlpha: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            val path = attachmentManager.copyWallpaperToInternal(uri, conversationId)
            if (path == null) {
                emitToast("Could not load selected image")
            } else {
                updateWallpaper(conversationId, WallpaperType.IMAGE, path, dimAlpha)
            }
        }
    }

    fun connectPeer(peer: NearbyPeer) {
        viewModelScope.launch(Dispatchers.IO) {
            meshRouter.connectPeer(peer)
        }
    }

    fun disconnectPeer(peer: NearbyPeer) {
        viewModelScope.launch(Dispatchers.IO) {
            meshRouter.disconnectPeer(peer)
        }
    }

    fun sendPairRequestToPeer(peer: NearbyPeer) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = meshRouter.sendPairingRequest(peer)
            if (res.isSuccess) emitToast("Pairing request sent to ${peer.displayName}")
            else emitToast(res.exceptionOrNull()?.message ?: "Could not send pairing request")
        }
    }

    fun sendEmergencyPrivate(contactIds: List<String>, text: String) {
        if (contactIds.isEmpty() || text.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            contactIds.forEach { id ->
                meshRouter.sendPrivateMessage(
                    contactId = id,
                    messageType = MessageType.EMERGENCY_PRIVATE,
                    textContent = text.trim(),
                    isEmergency = true
                )
            }
            emitToast("Urgent private alert queued for ${contactIds.size} contact(s)")
        }
    }

    fun sendEmergencyBroadcast(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val res = meshRouter.sendEmergencyBroadcast(text.trim())
            if (res.isSuccess) {
                val sent = res.getOrDefault(0)
                emitToast(
                    if (sent > 0) "Emergency broadcast relayed to $sent connected peer(s)"
                    else "Emergency broadcast queued; no relay peers connected right now"
                )
            } else {
                emitToast(res.exceptionOrNull()?.message ?: "Broadcast failed")
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsRepo.updateThemeMode(mode) }
    fun setGlassIntensity(v: Float) = viewModelScope.launch { settingsRepo.updateGlassIntensity(v) }
    fun setAccentTheme(a: AccentTheme) = viewModelScope.launch { settingsRepo.updateAccentTheme(a) }
    fun setReducedMotion(e: Boolean) = viewModelScope.launch { settingsRepo.updateReducedMotion(e) }
    fun setLanguage(code: String) = viewModelScope.launch { settingsRepo.updateLanguage(code) }
    fun setVisibility(v: DeviceVisibility) = viewModelScope.launch { settingsRepo.updateDeviceVisibility(v) }
    fun setBatterySaver(e: Boolean) = viewModelScope.launch { settingsRepo.updateBatterySaver(e) }
    fun setAutoDiscovery(e: Boolean) = viewModelScope.launch { settingsRepo.updateAutoDiscovery(e) }
    fun setSoundEnabled(e: Boolean) = viewModelScope.launch { settingsRepo.updateSoundEnabled(e) }
    fun setVibrationEnabled(e: Boolean) = viewModelScope.launch { settingsRepo.updateVibrationEnabled(e) }
    fun setShowPreviews(e: Boolean) = viewModelScope.launch { settingsRepo.updateShowMessagePreviews(e) }
    fun setQuietMode(e: Boolean) = viewModelScope.launch { settingsRepo.updateQuietMode(e) }
    fun setEmergencyOptIn(e: Boolean) = viewModelScope.launch { settingsRepo.updateEmergencyOptIn(e) }
    fun setOwnerBackendUrl(url: String) = viewModelScope.launch { settingsRepo.updateOwnerBackendUrl(url) }

    fun setRelayEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateRelayEnabled(enabled)
            if (enabled) MeshRelayForegroundService.start(app)
        }
    }

    fun setDiscoveryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateDiscoveryEnabled(enabled)
            if (enabled) MeshRelayForegroundService.start(app)
        }
    }

    fun toggleForegroundRelayService(start: Boolean) {
        if (start) MeshRelayForegroundService.start(app)
        else MeshRelayForegroundService.stop(app)
    }

    fun purgeExpiredData() {
        viewModelScope.launch(Dispatchers.IO) {
            meshRouter.cleanupExpiredData()
            emitToast("Expired packets cleaned")
        }
    }

    fun clearTempRelayFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val count = db.relayDao().clearAllTemporaryRelayPackets()
            emitToast("Cleared $count temporary relay packet(s)")
        }
    }

    fun exportBackup(uri: Uri, password: String, fileName: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            val res: BackupResult = container.backupManager.exportEncryptedBackup(uri, password, fileName)
            _backupBusy.value = false
            emitToast(
                if (res.success) "Encrypted backup saved (${res.byteSize} bytes)"
                else res.errorMessage ?: "Backup failed"
            )
        }
    }

    fun restoreBackup(uri: Uri, password: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            val res: BackupResult = container.backupManager.restoreEncryptedBackup(uri, password)
            _backupBusy.value = false
            emitToast(
                if (res.success) "Restored ${res.restoredContacts} contacts & ${res.restoredMessages} messages"
                else res.errorMessage ?: "Restore failed"
            )
        }
    }

    fun authenticateOwner(backendUrl: String, password: String) {
        viewModelScope.launch {
            setOwnerBackendUrl(backendUrl)
            val res = ownerManager.authenticateOwner(backendUrl, password)
            if (res.isFailure) {
                emitToast(res.exceptionOrNull()?.message ?: "Owner authentication failed")
            } else {
                emitToast("Owner session authenticated")
            }
        }
    }

    fun validateOwnerZip(uri: Uri, fileName: String) {
        viewModelScope.launch {
            val report = ownerManager.validateZipArchive(uri, fileName)
            _lastZipReport.value = report
            emitToast(
                if (report.isValid) "ZIP validated (${report.entryCount} entries)"
                else report.errorMessage ?: "ZIP validation failed"
            )
        }
    }

    fun uploadOwnerZip(backendUrl: String, uri: Uri) {
        val report = _lastZipReport.value ?: return
        viewModelScope.launch {
            val res = ownerManager.uploadValidatedZip(backendUrl, uri, report)
            emitToast(res.getOrElse { it.message ?: "Upload failed" })
        }
    }

    fun downloadOwnerSourceZip(backendUrl: String, destUri: Uri) {
        viewModelScope.launch {
            val res = ownerManager.downloadProtectedSourceZip(backendUrl, destUri)
            emitToast(res.getOrElse { it.message ?: "Download failed" })
        }
    }

    fun fingerprintFor(ecdhPub: String, signPub: String): String =
        crypto.fingerprintForKeys(ecdhPub, signPub)

    private fun emitToast(msg: String) {
        viewModelScope.launch { _toastEvents.emit(msg) }
    }
}

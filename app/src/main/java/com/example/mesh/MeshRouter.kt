package com.example.mesh

import android.util.Base64
import com.example.crypto.EncryptedEnvelope
import com.example.crypto.MeshCryptoEngine
import com.example.data.db.AttachmentDao
import com.example.data.db.AttachmentEntity
import com.example.data.db.CampusMeshDatabase
import com.example.data.db.ContactEntity
import com.example.data.db.ConversationEntity
import com.example.data.db.DeliveryReceiptEntity
import com.example.data.db.LocalIdentityEntity
import com.example.data.db.MessageEntity
import com.example.data.db.MessageStatus
import com.example.data.db.MessageType
import com.example.data.db.PacketPriority
import com.example.data.db.PairingStatus
import com.example.data.db.RelayPacketEntity
import com.example.data.db.RelayState
import com.example.data.db.SeenPacketEntity
import com.example.data.db.TransferState
import com.example.data.db.TransportKind
import com.example.data.prefs.AppSettings
import com.example.data.prefs.DeviceVisibility
import com.example.data.prefs.SettingsRepository
import com.example.notifications.MeshNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.UUID

sealed class MeshEvent {
    data class PairingRequestReceived(val contact: ContactEntity) : MeshEvent()
    data class RouteUnavailable(val packetId: String, val reason: String) : MeshEvent()
    data class Error(val message: String) : MeshEvent()
    data class Info(val message: String) : MeshEvent()
}

/**
 * Multi-hop Store-and-Forward Mesh Routing Engine.
 * Handles E2EE message creation, multi-hop relay forwarding (only when Relay is ON),
 * TTL/duplicate/loop prevention, signed delivery acknowledgements, and media payloads.
 */
class MeshRouter(
    private val db: CampusMeshDatabase,
    private val crypto: MeshCryptoEngine,
    private val bleTransport: BleMeshTransport,
    private val wifiDirectTransport: WifiDirectTransport,
    private val settingsRepo: SettingsRepository,
    private val notificationHelper: MeshNotificationHelper,
    private val mediaDir: File
) {
    companion object {
        const val DEFAULT_MAX_TTL = 7
        const val DEFAULT_MESSAGE_EXPIRY_MS = 24 * 60 * 60 * 1000L
        const val EMERGENCY_EXPIRY_MS = 6 * 60 * 60 * 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _events = MutableSharedFlow<MeshEvent>(extraBufferCapacity = 32)
    val events: Flow<MeshEvent> = _events.asSharedFlow()

    private val _transportStatus = MutableStateFlow(TransportStatus())
    val transportStatus: StateFlow<TransportStatus> = _transportStatus.asStateFlow()

    val nearbyPeers: MutableStateFlow<List<NearbyPeer>> = MutableStateFlow(emptyList())

    private var currentSettings: AppSettings = AppSettings()

    init {
        mediaDir.mkdirs()

        settingsRepo.settingsFlow
            .onEach { settings ->
                currentSettings = settings
                applyConnectivitySettings(settings)
            }
            .launchIn(scope)

        combine(
            bleTransport.peers,
            wifiDirectTransport.peers,
            bleTransport.bleStatus,
            wifiDirectTransport.wifiState
        ) { blePeers, wifiPeers, bleSt, wifiSt ->
            val merged = (blePeers + wifiPeers).distinctBy { "${it.transport}:${it.peerAddress}" }
            nearbyPeers.value = merged
            _transportStatus.value = TransportStatus(
                bleSupported = bleSt.supported,
                bleEnabled = bleSt.enabled,
                bleScanning = bleSt.scanning,
                bleAdvertising = bleSt.advertising,
                wifiDirectSupported = wifiSt.supported,
                wifiEnabled = wifiSt.wifiEnabled,
                wifiDirectDiscovering = wifiSt.discovering,
                wifiDirectGroupConnected = wifiSt.groupFormed,
                activeError = bleSt.error ?: wifiSt.error
            )
        }.launchIn(scope)

        bleTransport.incomingFrames
            .onEach { frame -> handleIncomingRawFrame(frame) }
            .launchIn(scope)

        wifiDirectTransport.incomingFrames
            .onEach { frame -> handleIncomingRawFrame(frame) }
            .launchIn(scope)

        // Periodic store-and-forward retry & expiry cleanup loop
        scope.launch {
            while (true) {
                delay(15_000L)
                processPendingRelayQueue()
                cleanupExpiredData()
            }
        }
    }

    private suspend fun applyConnectivitySettings(settings: AppSettings) {
        val identity = db.localIdentityDao().getIdentity() ?: return
        if (settings.discoveryEnabled) {
            bleTransport.startDiscovery(settings.batterySaverMode)
            wifiDirectTransport.startDiscovery(settings.batterySaverMode)
        } else {
            bleTransport.stopDiscovery()
            wifiDirectTransport.stopDiscovery()
        }

        if (settings.deviceVisibility != DeviceVisibility.HIDDEN && settings.discoveryEnabled) {
            bleTransport.startAdvertising(identity.deviceId, identity.displayName)
            wifiDirectTransport.startAdvertising(identity.deviceId, identity.displayName)
        } else {
            bleTransport.stopAdvertising()
            wifiDirectTransport.stopAdvertising()
        }
    }

    fun refreshHardwareStatus() {
        bleTransport.refreshState()
        wifiDirectTransport.refreshState()
    }

    suspend fun connectPeer(peer: NearbyPeer): Result<Unit> {
        val result = when (peer.transport) {
            TransportChannel.BLE -> bleTransport.connectPeer(peer.peerAddress)
            TransportChannel.WIFI_DIRECT -> wifiDirectTransport.connectPeer(peer.peerAddress)
        }
        if (result.isSuccess) {
            sendHelloIdentity(peer)
            processPendingRelayQueue()
        } else {
            _events.emit(MeshEvent.Error(result.exceptionOrNull()?.message ?: "Connection failed"))
        }
        return result
    }

    suspend fun disconnectPeer(peer: NearbyPeer) {
        when (peer.transport) {
            TransportChannel.BLE -> bleTransport.disconnectPeer(peer.peerAddress)
            TransportChannel.WIFI_DIRECT -> wifiDirectTransport.disconnectPeer(peer.peerAddress)
        }
    }

    suspend fun sendPairingRequest(peer: NearbyPeer): Result<Unit> = runCatching {
        val identity = db.localIdentityDao().getIdentity()
            ?: throw IllegalStateException("Local identity not initialized")
        val signPriv = crypto.unwrapPrivateKey(identity.wrappedSigningPrivateKeyBase64)
        val payloadJson = JSONObject().apply {
            put("name", identity.displayName)
            put("dept", identity.department)
            put("ecdh", identity.ecdhPublicKeyBase64)
            put("sign", identity.signingPublicKeyBase64)
        }.toString().toByteArray(Charsets.UTF_8)

        val packetId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val sig = crypto.signPacketMetadata(signPriv, payloadJson)
        val packet = MeshPacket(
            packetId = packetId,
            packetType = MeshPacketType.PAIR_REQUEST,
            senderId = identity.deviceId,
            recipientId = peer.deviceId,
            isBroadcast = false,
            priority = PacketPriority.EMERGENCY,
            ttlRemaining = 1,
            hopCount = 0,
            timestamp = now,
            expiresAt = now + 300_000L,
            encryptedPayloadBase64 = Base64.encodeToString(payloadJson, Base64.NO_WRAP),
            ivBase64 = "",
            saltBase64 = "",
            signatureBase64 = sig,
            senderEcdhPubKeyBase64 = identity.ecdhPublicKeyBase64,
            senderSignPubKeyBase64 = identity.signingPublicKeyBase64,
            seenByNodes = listOf(identity.deviceId)
        )
        sendPacketToPeer(peer, packet).getOrThrow()
    }

    private suspend fun sendHelloIdentity(peer: NearbyPeer) {
        val identity = db.localIdentityDao().getIdentity() ?: return
        val signPriv = runCatching { crypto.unwrapPrivateKey(identity.wrappedSigningPrivateKeyBase64) }.getOrNull() ?: return
        val payloadJson = JSONObject().apply {
            put("name", identity.displayName)
            put("ecdh", identity.ecdhPublicKeyBase64)
            put("sign", identity.signingPublicKeyBase64)
        }.toString().toByteArray(Charsets.UTF_8)
        val now = System.currentTimeMillis()
        val packet = MeshPacket(
            packetId = UUID.randomUUID().toString(),
            packetType = MeshPacketType.HELLO_IDENTITY,
            senderId = identity.deviceId,
            recipientId = peer.deviceId,
            isBroadcast = false,
            priority = PacketPriority.NORMAL,
            ttlRemaining = 1,
            hopCount = 0,
            timestamp = now,
            expiresAt = now + 60_000L,
            encryptedPayloadBase64 = Base64.encodeToString(payloadJson, Base64.NO_WRAP),
            ivBase64 = "",
            saltBase64 = "",
            signatureBase64 = crypto.signPacketMetadata(signPriv, payloadJson),
            senderEcdhPubKeyBase64 = identity.ecdhPublicKeyBase64,
            senderSignPubKeyBase64 = identity.signingPublicKeyBase64,
            seenByNodes = listOf(identity.deviceId)
        )
        sendPacketToPeer(peer, packet)
    }

    suspend fun sendPrivateMessage(
        contactId: String,
        messageType: String,
        textContent: String,
        attachment: AttachmentEntity? = null,
        replyToMessageId: String? = null,
        replyPreview: String? = null,
        isEmergency: Boolean = false
    ): Result<MessageEntity> = runCatching {
        val identity = db.localIdentityDao().getIdentity()
            ?: throw IllegalStateException("Local identity not initialized")
        val contact = db.contactDao().getContact(contactId)
            ?: throw IllegalStateException("Recipient contact not found")
        if (contact.isBlocked) {
            throw IllegalStateException("Cannot send messages to a blocked contact")
        }

        val now = System.currentTimeMillis()
        val ttlMs = if (isEmergency) EMERGENCY_EXPIRY_MS else DEFAULT_MESSAGE_EXPIRY_MS
        val expiresAt = now + ttlMs
        val messageId = UUID.randomUUID().toString()

        val finalAttachment = attachment?.copy(messageId = messageId)
        if (finalAttachment != null) {
            db.attachmentDao().upsertAttachment(finalAttachment)
        }

        val msg = MessageEntity(
            messageId = messageId,
            conversationId = contactId,
            senderId = identity.deviceId,
            recipientId = contactId,
            type = messageType,
            textContent = textContent,
            attachmentId = finalAttachment?.attachmentId,
            replyToMessageId = replyToMessageId,
            replyPreview = replyPreview,
            timestamp = now,
            expiresAt = expiresAt,
            status = MessageStatus.QUEUED,
            isIncoming = false,
            hopCount = 0,
            isEmergency = isEmergency
        )

        db.conversationDao().insertIfMissing(
            ConversationEntity(conversationId = contactId, contactId = contactId)
        )
        db.messageDao().insertMessage(msg)
        db.conversationDao().updateSummary(
            conversationId = contactId,
            preview = previewTextFor(messageType, textContent, finalAttachment),
            time = now,
            unreadDelta = 0
        )

        // Build E2EE payload
        val bodyJson = JSONObject().apply {
            put("msgType", messageType)
            put("text", textContent)
            if (replyToMessageId != null) put("replyId", replyToMessageId)
            if (replyPreview != null) put("replyPrev", replyPreview)
            put("isEmergency", isEmergency)
            if (finalAttachment != null) {
                val fileBytes = File(finalAttachment.localPath).readBytes()
                put("attName", finalAttachment.fileName)
                put("attMime", finalAttachment.mimeType)
                put("attSha", finalAttachment.sha256Hex)
                put("attDur", finalAttachment.durationMs)
                put("attB64", Base64.encodeToString(fileBytes, Base64.NO_WRAP))
            }
        }.toString().toByteArray(Charsets.UTF_8)

        val packet = buildEncryptedPacket(
            identity = identity,
            packetId = messageId,
            packetType = MeshPacketType.DATA_MESSAGE,
            recipientId = contactId,
            recipientEcdhPubKeyBase64 = contact.ecdhPublicKeyBase64,
            isBroadcast = false,
            priority = if (isEmergency) PacketPriority.EMERGENCY else PacketPriority.NORMAL,
            timestamp = now,
            expiresAt = expiresAt,
            plaintext = bodyJson
        )

        enqueueAndDispatchPacket(packet, preferHighBandwidth = finalAttachment != null)
        msg
    }

    suspend fun sendEmergencyBroadcast(
        textContent: String,
        expiryMillis: Long = EMERGENCY_EXPIRY_MS
    ): Result<Int> = runCatching {
        val identity = db.localIdentityDao().getIdentity()
            ?: throw IllegalStateException("Local identity not initialized")
        val now = System.currentTimeMillis()
        val expiresAt = now + expiryMillis
        val packetId = UUID.randomUUID().toString()

        val bodyJson = JSONObject().apply {
            put("msgType", MessageType.EMERGENCY_BROADCAST)
            put("text", textContent)
            put("senderName", identity.displayName)
            put("isEmergency", true)
        }.toString().toByteArray(Charsets.UTF_8)

        val signPriv = crypto.unwrapPrivateKey(identity.wrappedSigningPrivateKeyBase64)
        val packetStub = MeshPacket(
            packetId = packetId,
            packetType = MeshPacketType.EMERGENCY_BROADCAST,
            senderId = identity.deviceId,
            recipientId = "BROADCAST_ALL",
            isBroadcast = true,
            priority = PacketPriority.EMERGENCY,
            ttlRemaining = DEFAULT_MAX_TTL,
            hopCount = 0,
            timestamp = now,
            expiresAt = expiresAt,
            encryptedPayloadBase64 = "",
            ivBase64 = "",
            saltBase64 = "",
            signatureBase64 = "",
            senderEcdhPubKeyBase64 = identity.ecdhPublicKeyBase64,
            senderSignPubKeyBase64 = identity.signingPublicKeyBase64,
            seenByNodes = listOf(identity.deviceId)
        )
        val envelope = crypto.encryptEmergencyBroadcast(signPriv, bodyJson, packetStub.aadBytes())
        val packet = packetStub.copy(
            encryptedPayloadBase64 = envelope.ciphertextBase64,
            ivBase64 = envelope.ivBase64,
            saltBase64 = envelope.saltBase64,
            signatureBase64 = envelope.signatureBase64
        )

        db.messageDao().insertMessage(
            MessageEntity(
                messageId = packetId,
                conversationId = "EMERGENCY_BROADCAST",
                senderId = identity.deviceId,
                recipientId = "BROADCAST_ALL",
                type = MessageType.EMERGENCY_BROADCAST,
                textContent = textContent,
                timestamp = now,
                expiresAt = expiresAt,
                status = MessageStatus.QUEUED,
                isIncoming = false,
                hopCount = 0,
                isEmergency = true
            )
        )

        enqueueAndDispatchPacket(packet, preferHighBandwidth = false)
    }

    private fun buildEncryptedPacket(
        identity: LocalIdentityEntity,
        packetId: String,
        packetType: String,
        recipientId: String,
        recipientEcdhPubKeyBase64: String,
        isBroadcast: Boolean,
        priority: Int,
        timestamp: Long,
        expiresAt: Long,
        plaintext: ByteArray
    ): MeshPacket {
        val ecdhPriv = crypto.unwrapPrivateKey(identity.wrappedEcdhPrivateKeyBase64)
        val signPriv = crypto.unwrapPrivateKey(identity.wrappedSigningPrivateKeyBase64)
        val stub = MeshPacket(
            packetId = packetId,
            packetType = packetType,
            senderId = identity.deviceId,
            recipientId = recipientId,
            isBroadcast = isBroadcast,
            priority = priority,
            ttlRemaining = DEFAULT_MAX_TTL,
            hopCount = 0,
            timestamp = timestamp,
            expiresAt = expiresAt,
            encryptedPayloadBase64 = "",
            ivBase64 = "",
            saltBase64 = "",
            signatureBase64 = "",
            senderEcdhPubKeyBase64 = identity.ecdhPublicKeyBase64,
            senderSignPubKeyBase64 = identity.signingPublicKeyBase64,
            seenByNodes = listOf(identity.deviceId)
        )
        val envelope = crypto.encryptPrivateMessage(
            senderSignPrivateKey = signPriv,
            senderEcdhPrivateKey = ecdhPriv,
            recipientEcdhPublicKeyBase64 = recipientEcdhPubKeyBase64,
            plaintext = plaintext,
            aad = stub.aadBytes()
        )
        return stub.copy(
            encryptedPayloadBase64 = envelope.ciphertextBase64,
            ivBase64 = envelope.ivBase64,
            saltBase64 = envelope.saltBase64,
            signatureBase64 = envelope.signatureBase64
        )
    }

    private suspend fun enqueueAndDispatchPacket(packet: MeshPacket, preferHighBandwidth: Boolean): Int {
        db.relayDao().markPacketSeen(SeenPacketEntity(packet.packetId, packet.timestamp, packet.expiresAt))
        db.relayDao().insertRelayPacket(
            RelayPacketEntity(
                packetId = packet.packetId,
                packetType = packet.packetType,
                senderId = packet.senderId,
                recipientId = packet.recipientId,
                isBroadcast = packet.isBroadcast,
                priority = packet.priority,
                ttlRemaining = packet.ttlRemaining,
                hopCount = packet.hopCount,
                createdAt = packet.timestamp,
                expiresAt = packet.expiresAt,
                encryptedPayloadBase64 = packet.encryptedPayloadBase64,
                ivBase64 = packet.ivBase64,
                saltBase64 = packet.saltBase64,
                signatureBase64 = packet.signatureBase64,
                senderEcdhPubKeyBase64 = packet.senderEcdhPubKeyBase64,
                senderSignPubKeyBase64 = packet.senderSignPubKeyBase64,
                seenByNodesCsv = packet.seenByNodes.joinToString(","),
                state = RelayState.QUEUED
            )
        )

        val dispatchedCount = dispatchPacketNow(packet, preferHighBandwidth)
        if (dispatchedCount == 0) {
            _events.emit(
                MeshEvent.RouteUnavailable(
                    packet.packetId,
                    "No connected relay phones nearby. Encrypted packet queued for store-and-forward delivery."
                )
            )
        } else {
            db.messageDao().updateMessageStatus(packet.packetId, MessageStatus.SENT_TO_PEER, packet.hopCount)
        }
        return dispatchedCount
    }

    private suspend fun dispatchPacketNow(packet: MeshPacket, preferHighBandwidth: Boolean): Int {
        val connected = nearbyPeers.value.filter { it.connectionState == PeerConnectionState.CONNECTED }
        if (connected.isEmpty()) return 0

        // Prefer direct peer if connected; otherwise forward to relay peers not in seenByNodes
        val directPeer = connected.firstOrNull { it.deviceId == packet.recipientId }
        val targets = if (directPeer != null && !packet.isBroadcast) {
            listOf(directPeer)
        } else {
            connected.filter { it.deviceId !in packet.seenByNodes }
        }

        var sentCount = 0
        for (peer in targets) {
            val chosenPeer = if (preferHighBandwidth && peer.transport == TransportChannel.BLE) {
                connected.firstOrNull { it.deviceId == peer.deviceId && it.transport == TransportChannel.WIFI_DIRECT } ?: peer
            } else {
                peer
            }
            if (sendPacketToPeer(chosenPeer, packet).isSuccess) {
                sentCount++
            }
        }
        return sentCount
    }

    private suspend fun sendPacketToPeer(peer: NearbyPeer, packet: MeshPacket): Result<Unit> {
        val bytes = packet.toJsonBytes()
        return when (peer.transport) {
            TransportChannel.WIFI_DIRECT -> wifiDirectTransport.sendBytesWithProgress(
                peer.peerAddress, packet.packetId, null, bytes
            )
            TransportChannel.BLE -> {
                if (bytes.size > 48 * 1024 && wifiDirectTransport.isAvailableAndReady) {
                    val wifiPeer = nearbyPeers.value.firstOrNull {
                        it.deviceId == peer.deviceId && it.transport == TransportChannel.WIFI_DIRECT &&
                            it.connectionState == PeerConnectionState.CONNECTED
                    }
                    if (wifiPeer != null) {
                        return wifiDirectTransport.sendBytesWithProgress(wifiPeer.peerAddress, packet.packetId, null, bytes)
                    }
                }
                bleTransport.sendBytes(peer.peerAddress, bytes)
            }
        }
    }

    private suspend fun handleIncomingRawFrame(frame: IncomingTransportFrame) {
        val packet = MeshPacket.fromJsonBytes(frame.bytes).getOrNull() ?: return
        val identity = db.localIdentityDao().getIdentity() ?: return
        val now = System.currentTimeMillis()

        // 1. Expiry check
        if (packet.expiresAt < now) return

        // 2. Duplicate / loop check
        if (packet.packetId.isBlank()) return
        if (db.relayDao().hasSeenPacket(packet.packetId)) return
        if (identity.deviceId in packet.seenByNodes && packet.senderId != identity.deviceId) return
        db.relayDao().markPacketSeen(SeenPacketEntity(packet.packetId, now, packet.expiresAt))

        // 3. Handle control frames (HELLO, PAIR_REQUEST, PAIR_ACCEPT, PAIR_REJECT)
        when (packet.packetType) {
            MeshPacketType.HELLO_IDENTITY -> {
                val payload = Base64.decode(packet.encryptedPayloadBase64, Base64.NO_WRAP)
                if (crypto.verifyPacketMetadata(packet.senderSignPubKeyBase64, payload, packet.signatureBase64)) {
                    val json = JSONObject(String(payload, Charsets.UTF_8))
                    bleTransport.updatePeerIdentity(
                        frame.fromAddress,
                        packet.senderId,
                        json.optString("name", "Campus Peer"),
                        json.optString("ecdh"),
                        json.optString("sign")
                    )
                    db.contactDao().updatePresence(
                        packet.senderId,
                        now,
                        if (frame.transport == TransportChannel.WIFI_DIRECT) TransportKind.WIFI_DIRECT else TransportKind.BLE
                    )
                }
                return
            }
            MeshPacketType.PAIR_REQUEST -> {
                handleIncomingPairRequest(packet)
                return
            }
            MeshPacketType.PAIR_ACCEPT -> {
                db.contactDao().updatePairingStatus(packet.senderId, PairingStatus.PAIRED, true)
                _events.emit(MeshEvent.Info("Pairing accepted"))
                return
            }
            MeshPacketType.PAIR_REJECT -> {
                db.contactDao().updatePairingStatus(packet.senderId, PairingStatus.REJECTED, false)
                _events.emit(MeshEvent.Info("Pairing request declined"))
                return
            }
            MeshPacketType.DELIVERY_ACK -> {
                handleDeliveryAck(packet, identity)
                return
            }
        }

        // 4. Data / Broadcast handling
        val isForMe = packet.recipientId == identity.deviceId
        if (isForMe) {
            deliverPrivatePacketLocally(packet, identity, frame.transport)
            return
        }

        if (packet.isBroadcast && currentSettings.emergencyOptInBroadcast) {
            deliverBroadcastLocally(packet)
        }

        // 5. Multi-hop Relay Forwarding (ONLY if Relay is ON and TTL > 0)
        if (!currentSettings.relayEnabled) return
        if (packet.ttlRemaining <= 0) return

        val forwarded = packet.copy(
            ttlRemaining = packet.ttlRemaining - 1,
            hopCount = packet.hopCount + 1,
            seenByNodes = packet.seenByNodes + identity.deviceId
        )

        // Relay phones store ONLY encrypted relay_packets — NEVER in messages or conversations!
        db.relayDao().insertRelayPacket(
            RelayPacketEntity(
                packetId = forwarded.packetId,
                packetType = forwarded.packetType,
                senderId = forwarded.senderId,
                recipientId = forwarded.recipientId,
                isBroadcast = forwarded.isBroadcast,
                priority = forwarded.priority,
                ttlRemaining = forwarded.ttlRemaining,
                hopCount = forwarded.hopCount,
                createdAt = forwarded.timestamp,
                expiresAt = forwarded.expiresAt,
                encryptedPayloadBase64 = forwarded.encryptedPayloadBase64,
                ivBase64 = forwarded.ivBase64,
                saltBase64 = forwarded.saltBase64,
                signatureBase64 = forwarded.signatureBase64,
                senderEcdhPubKeyBase64 = forwarded.senderEcdhPubKeyBase64,
                senderSignPubKeyBase64 = forwarded.senderSignPubKeyBase64,
                seenByNodesCsv = forwarded.seenByNodes.joinToString(","),
                state = RelayState.FORWARDING
            )
        )
        dispatchPacketNow(forwarded, preferHighBandwidth = false)
    }

    private suspend fun handleIncomingPairRequest(packet: MeshPacket) {
        val payload = Base64.decode(packet.encryptedPayloadBase64, Base64.NO_WRAP)
        if (!crypto.verifyPacketMetadata(packet.senderSignPubKeyBase64, payload, packet.signatureBase64)) return
        val json = JSONObject(String(payload, Charsets.UTF_8))
        val existing = db.contactDao().getContact(packet.senderId)
        if (existing?.isBlocked == true) return

        val contact = ContactEntity(
            contactId = packet.senderId,
            displayName = json.optString("name", "Campus User"),
            department = json.optString("dept", ""),
            ecdhPublicKeyBase64 = json.getString("ecdh"),
            signingPublicKeyBase64 = json.getString("sign"),
            pairingStatus = PairingStatus.PENDING_INCOMING,
            lastSeenAt = System.currentTimeMillis()
        )
        db.contactDao().upsertContact(contact)
        _events.emit(MeshEvent.PairingRequestReceived(contact))
        notificationHelper.showPairingNotification(contact.displayName)
    }

    private suspend fun deliverPrivatePacketLocally(
        packet: MeshPacket,
        identity: LocalIdentityEntity,
        transport: TransportChannel
    ) {
        val senderContact = db.contactDao().getContact(packet.senderId)
        if (senderContact?.isBlocked == true) return

        val ecdhPriv = crypto.unwrapPrivateKey(identity.wrappedEcdhPrivateKeyBase64)
        val plaintext = runCatching {
            crypto.decryptPrivateMessage(
                recipientEcdhPrivateKey = ecdhPriv,
                senderEcdhPublicKeyBase64 = packet.senderEcdhPubKeyBase64,
                senderSignPublicKeyBase64 = packet.senderSignPubKeyBase64,
                envelope = EncryptedEnvelope(
                    ciphertextBase64 = packet.encryptedPayloadBase64,
                    ivBase64 = packet.ivBase64,
                    saltBase64 = packet.saltBase64,
                    signatureBase64 = packet.signatureBase64
                ),
                aad = packet.aadBytes()
            )
        }.getOrElse {
            _events.emit(MeshEvent.Error("Encrypted message verification failed from ${packet.senderId.take(8)}"))
            return
        }

        val body = JSONObject(String(plaintext, Charsets.UTF_8))
        val msgType = body.optString("msgType", MessageType.TEXT)
        val text = body.optString("text", "")
        val isEmergency = body.optBoolean("isEmergency", false)

        if (senderContact == null) {
            db.contactDao().upsertContact(
                ContactEntity(
                    contactId = packet.senderId,
                    displayName = "Peer ${packet.senderId.take(6)}",
                    ecdhPublicKeyBase64 = packet.senderEcdhPubKeyBase64,
                    signingPublicKeyBase64 = packet.senderSignPubKeyBase64,
                    pairingStatus = PairingStatus.PAIRED,
                    lastSeenAt = System.currentTimeMillis()
                )
            )
        } else {
            db.contactDao().updatePresence(
                packet.senderId,
                System.currentTimeMillis(),
                if (transport == TransportChannel.WIFI_DIRECT) TransportKind.WIFI_DIRECT else TransportKind.BLE
            )
        }

        var attachmentId: String? = null
        var attachmentEntity: AttachmentEntity? = null
        if (body.has("attB64")) {
            val attBytes = Base64.decode(body.getString("attB64"), Base64.NO_WRAP)
            val expectedSha = body.getString("attSha")
            if (crypto.sha256Hex(attBytes) == expectedSha) {
                val safeName = body.getString("attName").replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val dest = File(mediaDir, "${packet.packetId}_$safeName")
                dest.writeBytes(attBytes)
                attachmentId = UUID.randomUUID().toString()
                attachmentEntity = AttachmentEntity(
                    attachmentId = attachmentId,
                    messageId = packet.packetId,
                    fileName = safeName,
                    mimeType = body.getString("attMime"),
                    byteSize = attBytes.size.toLong(),
                    localPath = dest.absolutePath,
                    sha256Hex = expectedSha,
                    durationMs = body.optLong("attDur", 0L),
                    transferProgress = 1f,
                    transferState = TransferState.COMPLETED
                )
                db.attachmentDao().upsertAttachment(attachmentEntity)
            }
        }

        val conversationId = packet.senderId
        db.conversationDao().insertIfMissing(
            ConversationEntity(conversationId = conversationId, contactId = conversationId)
        )
        db.messageDao().insertMessage(
            MessageEntity(
                messageId = packet.packetId,
                conversationId = conversationId,
                senderId = packet.senderId,
                recipientId = identity.deviceId,
                type = msgType,
                textContent = text,
                attachmentId = attachmentId,
                replyToMessageId = body.optString("replyId", "").ifEmpty { null },
                replyPreview = body.optString("replyPrev", "").ifEmpty { null },
                timestamp = packet.timestamp,
                expiresAt = packet.expiresAt,
                status = MessageStatus.DELIVERED,
                isIncoming = true,
                hopCount = packet.hopCount,
                isEmergency = isEmergency
            )
        )
        db.conversationDao().updateSummary(
            conversationId = conversationId,
            preview = previewTextFor(msgType, text, attachmentEntity),
            time = packet.timestamp,
            unreadDelta = 1
        )

        val totalUnread = db.conversationDao().observeTotalUnreadCount().first()
        val senderName = senderContact?.displayName ?: "Peer ${packet.senderId.take(6)}"
        notificationHelper.showNewMessageNotification(
            contactId = conversationId,
            senderName = senderName,
            preview = previewTextFor(msgType, text, attachmentEntity),
            unreadCount = totalUnread,
            isEmergency = isEmergency
        )

        // Send signed DELIVERY_ACK back across mesh
        sendSignedDeliveryAck(packet, identity)
    }

    private suspend fun deliverBroadcastLocally(packet: MeshPacket) {
        val senderContact = db.contactDao().getContact(packet.senderId)
        if (senderContact?.isBlocked == true) return
        val plaintext = runCatching {
            crypto.decryptEmergencyBroadcast(
                senderSignPublicKeyBase64 = packet.senderSignPubKeyBase64,
                envelope = EncryptedEnvelope(
                    ciphertextBase64 = packet.encryptedPayloadBase64,
                    ivBase64 = packet.ivBase64,
                    saltBase64 = packet.saltBase64,
                    signatureBase64 = packet.signatureBase64
                ),
                aad = packet.aadBytes()
            )
        }.getOrNull() ?: return

        val body = JSONObject(String(plaintext, Charsets.UTF_8))
        val text = body.optString("text", "")
        val senderName = senderContact?.displayName ?: body.optString("senderName", "Campus Alert")

        db.messageDao().insertMessage(
            MessageEntity(
                messageId = packet.packetId,
                conversationId = "EMERGENCY_BROADCAST",
                senderId = packet.senderId,
                recipientId = "BROADCAST_ALL",
                type = MessageType.EMERGENCY_BROADCAST,
                textContent = "[$senderName] $text",
                timestamp = packet.timestamp,
                expiresAt = packet.expiresAt,
                status = MessageStatus.DELIVERED,
                isIncoming = true,
                hopCount = packet.hopCount,
                isEmergency = true
            )
        )

        notificationHelper.showNewMessageNotification(
            contactId = "EMERGENCY_BROADCAST",
            senderName = "EMERGENCY: $senderName",
            preview = text,
            unreadCount = 1,
            isEmergency = true
        )
    }

    private suspend fun sendSignedDeliveryAck(original: MeshPacket, identity: LocalIdentityEntity) {
        val signPriv = crypto.unwrapPrivateKey(identity.wrappedSigningPrivateKeyBase64)
        val now = System.currentTimeMillis()
        val ackId = UUID.randomUUID().toString()
        val ackData = "${original.packetId}|${identity.deviceId}|$now".toByteArray(Charsets.UTF_8)
        val sig = crypto.signPacketMetadata(signPriv, ackData)

        val ackPacket = MeshPacket(
            packetId = ackId,
            packetType = MeshPacketType.DELIVERY_ACK,
            senderId = identity.deviceId,
            recipientId = original.senderId,
            isBroadcast = false,
            priority = PacketPriority.EMERGENCY,
            ttlRemaining = DEFAULT_MAX_TTL,
            hopCount = 0,
            timestamp = now,
            expiresAt = now + DEFAULT_MESSAGE_EXPIRY_MS,
            encryptedPayloadBase64 = Base64.encodeToString(ackData, Base64.NO_WRAP),
            ivBase64 = "",
            saltBase64 = "",
            signatureBase64 = sig,
            senderEcdhPubKeyBase64 = identity.ecdhPublicKeyBase64,
            senderSignPubKeyBase64 = identity.signingPublicKeyBase64,
            seenByNodes = listOf(identity.deviceId),
            ackForPacketId = original.packetId
        )
        enqueueAndDispatchPacket(ackPacket, preferHighBandwidth = false)
    }

    private suspend fun handleDeliveryAck(packet: MeshPacket, identity: LocalIdentityEntity) {
        val ackFor = packet.ackForPacketId ?: return
        val ackData = Base64.decode(packet.encryptedPayloadBase64, Base64.NO_WRAP)
        if (!crypto.verifyPacketMetadata(packet.senderSignPubKeyBase64, ackData, packet.signatureBase64)) return

        if (packet.recipientId == identity.deviceId) {
            db.messageDao().updateMessageStatus(ackFor, MessageStatus.DELIVERED, packet.hopCount)
            db.relayDao().markPacketDelivered(ackFor)
            db.relayDao().insertDeliveryReceipt(
                DeliveryReceiptEntity(
                    packetId = ackFor,
                    recipientId = packet.senderId,
                    receivedAt = packet.timestamp,
                    hopCount = packet.hopCount,
                    ackSignatureBase64 = packet.signatureBase64
                )
            )
        } else if (currentSettings.relayEnabled && packet.ttlRemaining > 0) {
            val forwarded = packet.copy(
                ttlRemaining = packet.ttlRemaining - 1,
                hopCount = packet.hopCount + 1,
                seenByNodes = packet.seenByNodes + identity.deviceId
            )
            dispatchPacketNow(forwarded, preferHighBandwidth = false)
        }
    }

    suspend fun processPendingRelayQueue() {
        val now = System.currentTimeMillis()
        val pending = db.relayDao().getPendingPackets(now)
        if (pending.isEmpty()) return

        val identity = db.localIdentityDao().getIdentity() ?: return
        for (entity in pending) {
            if (entity.nextRetryAt > now) continue
            if (entity.senderId != identity.deviceId && !currentSettings.relayEnabled) continue

            val packet = MeshPacket(
                packetId = entity.packetId,
                packetType = entity.packetType,
                senderId = entity.senderId,
                recipientId = entity.recipientId,
                isBroadcast = entity.isBroadcast,
                priority = entity.priority,
                ttlRemaining = entity.ttlRemaining,
                hopCount = entity.hopCount,
                timestamp = entity.createdAt,
                expiresAt = entity.expiresAt,
                encryptedPayloadBase64 = entity.encryptedPayloadBase64,
                ivBase64 = entity.ivBase64,
                saltBase64 = entity.saltBase64,
                signatureBase64 = entity.signatureBase64,
                senderEcdhPubKeyBase64 = entity.senderEcdhPubKeyBase64,
                senderSignPubKeyBase64 = entity.senderSignPubKeyBase64,
                seenByNodes = entity.seenByNodesCsv.split(",").filter { it.isNotBlank() },
                ackForPacketId = entity.ackForPacketId
            )
            val sent = dispatchPacketNow(packet, preferHighBandwidth = false)
            val nextRetry = now + minOf(120_000L, 10_000L * (entity.retryCount + 1))
            db.relayDao().updateRelayAttempt(
                packetId = entity.packetId,
                state = if (sent > 0) RelayState.FORWARDING else RelayState.QUEUED,
                retryCount = entity.retryCount + 1,
                lastAttemptAt = now,
                nextRetryAt = nextRetry
            )
        }
    }

    suspend fun cleanupExpiredData() {
        val now = System.currentTimeMillis()
        db.messageDao().markExpiredMessages(now)
        db.relayDao().purgeExpiredAndCompleted(now)
        db.relayDao().purgeExpiredSeenPackets(now)
    }

    private fun previewTextFor(type: String, text: String, attachment: AttachmentEntity?): String {
        return when (type) {
            MessageType.VOICE -> "Voice message (${(attachment?.durationMs ?: 0L) / 1000}s)"
            MessageType.IMAGE -> if (text.isNotBlank()) "Photo: $text" else "Photo"
            MessageType.VIDEO -> "Short video (${(attachment?.durationMs ?: 0L) / 1000}s)"
            MessageType.DOCUMENT -> "Document: ${attachment?.fileName ?: "file"}"
            MessageType.EMERGENCY_PRIVATE, MessageType.EMERGENCY_BROADCAST -> "EMERGENCY: $text"
            else -> text
        }
    }
}

package com.example.mesh

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class PeerConnectionState {
    DISCOVERED,
    REQUESTING,
    INCOMING_REQUEST,
    CONNECTED,
    REJECTED,
    DISCONNECTED
}

enum class TransportChannel {
    BLE,
    WIFI_DIRECT
}

data class NearbyPeer(
    val peerAddress: String,
    val deviceId: String,
    val displayName: String,
    val rssi: Int = -70,
    val transport: TransportChannel,
    val connectionState: PeerConnectionState = PeerConnectionState.DISCOVERED,
    val supportsWifiDirect: Boolean = false,
    val lastSeenAt: Long = System.currentTimeMillis(),
    val ecdhPublicKeyBase64: String? = null,
    val signingPublicKeyBase64: String? = null
)

data class TransportStatus(
    val bleSupported: Boolean = false,
    val bleEnabled: Boolean = false,
    val bleScanning: Boolean = false,
    val bleAdvertising: Boolean = false,
    val wifiDirectSupported: Boolean = false,
    val wifiEnabled: Boolean = false,
    val wifiDirectDiscovering: Boolean = false,
    val wifiDirectGroupConnected: Boolean = false,
    val activeError: String? = null
)

data class IncomingTransportFrame(
    val fromAddress: String,
    val transport: TransportChannel,
    val bytes: ByteArray
)

data class TransferProgressEvent(
    val packetId: String,
    val attachmentId: String?,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val completed: Boolean = false,
    val error: String? = null
)

interface MeshTransport {
    val channel: TransportChannel
    val peers: StateFlow<List<NearbyPeer>>
    val incomingFrames: Flow<IncomingTransportFrame>
    val isAvailableAndReady: Boolean

    fun startDiscovery(batterySaver: Boolean)
    fun stopDiscovery()
    fun startAdvertising(localDeviceId: String, displayName: String)
    fun stopAdvertising()
    suspend fun connectPeer(peerAddress: String): Result<Unit>
    suspend fun disconnectPeer(peerAddress: String)
    suspend fun sendBytes(peerAddress: String, bytes: ByteArray): Result<Unit>
    fun shutdown()
}

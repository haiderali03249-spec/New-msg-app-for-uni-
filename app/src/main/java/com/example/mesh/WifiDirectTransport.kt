package com.example.mesh

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pDeviceList
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Genuine Android Wi-Fi Direct (WifiP2pManager) + high-bandwidth TCP socket channel
 * for photos, voice notes, 5-second videos, and documents.
 */
@SuppressLint("MissingPermission")
class WifiDirectTransport(
    private val context: Context
) : MeshTransport {

    companion object {
        const val MESH_TCP_PORT = 48921
        private const val MAX_FRAME_BYTES = 16 * 1024 * 1024 // 16 MB safety ceiling
    }

    override val channel = TransportChannel.WIFI_DIRECT

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val p2pManager = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var p2pChannel: WifiP2pManager.Channel? = null
    private var receiverRegistered = false

    private val _peers = MutableStateFlow<List<NearbyPeer>>(emptyList())
    override val peers: StateFlow<List<NearbyPeer>> = _peers.asStateFlow()

    private val _incomingFrames = MutableSharedFlow<IncomingTransportFrame>(extraBufferCapacity = 32)
    override val incomingFrames: Flow<IncomingTransportFrame> = _incomingFrames.asSharedFlow()

    private val _transferProgress = MutableSharedFlow<TransferProgressEvent>(extraBufferCapacity = 64)
    val transferProgress: Flow<TransferProgressEvent> = _transferProgress.asSharedFlow()

    data class WifiDirectState(
        val supported: Boolean = false,
        val wifiEnabled: Boolean = false,
        val discovering: Boolean = false,
        val groupFormed: Boolean = false,
        val isGroupOwner: Boolean = false,
        val groupOwnerHost: String? = null,
        val error: String? = null
    )

    private val _wifiState = MutableStateFlow(WifiDirectState())
    val wifiState: StateFlow<WifiDirectState> = _wifiState.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private val peerHostMap = ConcurrentHashMap<String, String>()
    private var pendingGroupDeferred: CompletableDeferred<String?>? = null

    override val isAvailableAndReady: Boolean
        get() = hasWifiDirectHardware() && wifiManager?.isWifiEnabled == true && hasWifiDirectPermissions()

    fun refreshState() {
        val supported = hasWifiDirectHardware()
        val wifiEnabled = wifiManager?.isWifiEnabled == true
        val perms = hasWifiDirectPermissions()
        _wifiState.update {
            it.copy(
                supported = supported,
                wifiEnabled = wifiEnabled,
                error = when {
                    !supported -> "Wi-Fi Direct is not supported on this device."
                    !wifiEnabled -> "Wi-Fi is disabled. Enable Wi-Fi for high-speed media transfer."
                    !perms -> "Nearby Wi-Fi permission required for Wi-Fi Direct discovery."
                    else -> null
                }
            )
        }
    }

    private fun hasWifiDirectHardware(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT) && p2pManager != null
    }

    fun hasWifiDirectPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    private val p2pReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, WifiP2pManager.WIFI_P2P_STATE_DISABLED)
                    _wifiState.update { it.copy(wifiEnabled = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED) }
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    if (hasWifiDirectPermissions()) {
                        p2pChannel?.let { ch ->
                            p2pManager?.requestPeers(ch) { peerList: WifiP2pDeviceList ->
                                updatePeersList(peerList.deviceList)
                            }
                        }
                    }
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    p2pChannel?.let { ch ->
                        p2pManager?.requestConnectionInfo(ch) { info: WifiP2pInfo ->
                            onConnectionInfoUpdated(info)
                        }
                    }
                }
            }
        }
    }

    private fun ensureInitialized() {
        if (p2pChannel == null && p2pManager != null) {
            p2pChannel = p2pManager.initialize(context, context.mainLooper, null)
        }
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(p2pReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(p2pReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    private fun onConnectionInfoUpdated(info: WifiP2pInfo) {
        val ownerHost = info.groupOwnerAddress?.hostAddress
        _wifiState.update {
            it.copy(
                groupFormed = info.groupFormed,
                isGroupOwner = info.isGroupOwner,
                groupOwnerHost = ownerHost
            )
        }
        if (info.groupFormed) {
            startTcpServerIfNeeded()
            pendingGroupDeferred?.complete(ownerHost)
        }
    }

    private fun startTcpServerIfNeeded() {
        if (serverSocket != null) return
        scope.launch {
            runCatching {
                val server = ServerSocket(MESH_TCP_PORT)
                serverSocket = server
                while (!server.isClosed) {
                    val client = server.accept()
                    scope.launch { handleIncomingClientSocket(client) }
                }
            }
        }
    }

    private suspend fun handleIncomingClientSocket(socket: Socket) {
        socket.use { sock ->
            val remoteIp = sock.inetAddress?.hostAddress ?: "wifi-direct-peer"
            val input = DataInputStream(sock.getInputStream())
            val length = input.readInt()
            if (length <= 0 || length > MAX_FRAME_BYTES) return

            val payload = ByteArray(length)
            var read = 0
            while (read < length) {
                val chunk = input.read(payload, read, minOf(16384, length - read))
                if (chunk < 0) break
                read += chunk
            }
            if (read == length) {
                _incomingFrames.emit(
                    IncomingTransportFrame(
                        fromAddress = remoteIp,
                        transport = TransportChannel.WIFI_DIRECT,
                        bytes = payload
                    )
                )
            }
        }
    }

    private fun updatePeersList(devices: Collection<WifiP2pDevice>) {
        _peers.update { existing ->
            devices.map { dev ->
                val prev = existing.find { it.peerAddress == dev.deviceAddress }
                val connState = when (dev.status) {
                    WifiP2pDevice.CONNECTED -> PeerConnectionState.CONNECTED
                    WifiP2pDevice.INVITED -> PeerConnectionState.REQUESTING
                    WifiP2pDevice.FAILED -> PeerConnectionState.DISCONNECTED
                    else -> prev?.connectionState ?: PeerConnectionState.DISCOVERED
                }
                NearbyPeer(
                    peerAddress = dev.deviceAddress,
                    deviceId = prev?.deviceId ?: dev.deviceAddress,
                    displayName = dev.deviceName.ifBlank { "Wi-Fi Peer" },
                    transport = TransportChannel.WIFI_DIRECT,
                    connectionState = connState,
                    supportsWifiDirect = true,
                    lastSeenAt = System.currentTimeMillis()
                )
            }
        }
    }

    override fun startDiscovery(batterySaver: Boolean) {
        refreshState()
        if (!isAvailableAndReady) return
        ensureInitialized()
        val ch = p2pChannel ?: return
        p2pManager?.discoverPeers(ch, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _wifiState.update { it.copy(discovering = true, error = null) }
            }

            override fun onFailure(reason: Int) {
                _wifiState.update { it.copy(discovering = false, error = "Wi-Fi Direct discovery error ($reason)") }
            }
        })
    }

    override fun stopDiscovery() {
        p2pChannel?.let { ch ->
            p2pManager?.stopPeerDiscovery(ch, null)
        }
        _wifiState.update { it.copy(discovering = false) }
    }

    override fun startAdvertising(localDeviceId: String, displayName: String) {
        ensureInitialized()
        startTcpServerIfNeeded()
    }

    override fun stopAdvertising() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    override suspend fun connectPeer(peerAddress: String): Result<Unit> = runCatching {
        if (!isAvailableAndReady) throw IllegalStateException("Wi-Fi Direct unavailable")
        ensureInitialized()
        val ch = p2pChannel ?: throw IllegalStateException("Wi-Fi Direct channel unavailable")
        val config = WifiP2pConfig().apply {
            deviceAddress = peerAddress
            wps.setup = WpsInfo.PBC
        }

        val deferred = CompletableDeferred<String?>()
        pendingGroupDeferred = deferred

        p2pManager?.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {}
            override fun onFailure(reason: Int) {
                deferred.completeExceptionally(IllegalStateException("Wi-Fi Direct connect failed ($reason)"))
            }
        })

        val host = withTimeoutOrNull(15_000L) { deferred.await() }
            ?: throw IllegalStateException("Wi-Fi Direct connection timed out")
        peerHostMap[peerAddress] = host
    }

    override suspend fun disconnectPeer(peerAddress: String) {
        peerHostMap.remove(peerAddress)
        p2pChannel?.let { ch -> p2pManager?.removeGroup(ch, null) }
    }

    override suspend fun sendBytes(peerAddress: String, bytes: ByteArray): Result<Unit> =
        sendBytesWithProgress(peerAddress, "frame", null, bytes)

    suspend fun sendBytesWithProgress(
        peerAddress: String,
        packetId: String,
        attachmentId: String?,
        bytes: ByteArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val host = peerHostMap[peerAddress]
                ?: _wifiState.value.groupOwnerHost
                ?: throw IllegalStateException("No active Wi-Fi Direct IP route to $peerAddress")

            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, MESH_TCP_PORT), 8_000)
                val out = DataOutputStream(socket.getOutputStream())
                out.writeInt(bytes.size)
                var sent = 0
                val chunkSize = 16 * 1024
                while (sent < bytes.size) {
                    val count = minOf(chunkSize, bytes.size - sent)
                    out.write(bytes, sent, count)
                    sent += count
                    _transferProgress.emit(
                        TransferProgressEvent(
                            packetId = packetId,
                            attachmentId = attachmentId,
                            bytesTransferred = sent.toLong(),
                            totalBytes = bytes.size.toLong(),
                            completed = sent == bytes.size
                        )
                    )
                }
                out.flush()
            }
        }
    }

    override fun shutdown() {
        stopDiscovery()
        stopAdvertising()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(p2pReceiver) }
            receiverRegistered = false
        }
    }
}

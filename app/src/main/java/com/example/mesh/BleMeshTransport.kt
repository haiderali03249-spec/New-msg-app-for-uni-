package com.example.mesh

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Genuine Android Bluetooth Low Energy GATT + Scanner + Advertiser transport.
 * Uses Campus Mesh Service UUID and a chunked framing protocol for multi-packet payloads.
 */
@SuppressLint("MissingPermission")
class BleMeshTransport(
    private val context: Context
) : MeshTransport {

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
        val CHAR_RX_UUID: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
        val CHAR_TX_UUID: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val DEFAULT_CHUNK_PAYLOAD = 180
    }

    override val channel = TransportChannel.BLE

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _peers = MutableStateFlow<List<NearbyPeer>>(emptyList())
    override val peers: StateFlow<List<NearbyPeer>> = _peers.asStateFlow()

    private val _incomingFrames = MutableSharedFlow<IncomingTransportFrame>(extraBufferCapacity = 64)
    override val incomingFrames: Flow<IncomingTransportFrame> = _incomingFrames.asSharedFlow()

    private val _bleStatus = MutableStateFlow(BleState())
    val bleStatus: StateFlow<BleState> = _bleStatus.asStateFlow()

    data class BleState(
        val supported: Boolean = false,
        val enabled: Boolean = false,
        val scanning: Boolean = false,
        val advertising: Boolean = false,
        val error: String? = null
    )

    private var gattServer: BluetoothGattServer? = null
    private val activeGatts = ConcurrentHashMap<String, BluetoothGatt>()
    private val negotiatedMtu = ConcurrentHashMap<String, Int>()
    private val writeCompletion = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val incomingReassembly = ConcurrentHashMap<String, ReassemblyBuffer>()
    private val sendMutex = Mutex()
    private val connectedCentralDevices = ConcurrentHashMap<String, BluetoothDevice>()

    private data class ReassemblyBuffer(
        val totalChunks: Int,
        val chunks: MutableMap<Int, ByteArray> = ConcurrentHashMap(),
        val createdAt: Long = System.currentTimeMillis()
    )

    override val isAvailableAndReady: Boolean
        get() = hasBleHardware() && adapter?.isEnabled == true && hasBlePermissions()

    fun refreshState() {
        val supported = hasBleHardware()
        val enabled = adapter?.isEnabled == true
        val perms = hasBlePermissions()
        _bleStatus.update {
            it.copy(
                supported = supported,
                enabled = enabled,
                error = when {
                    !supported -> "Bluetooth Low Energy hardware not supported on this device."
                    !enabled -> "Bluetooth is turned off. Enable Bluetooth to discover nearby phones."
                    !perms -> "Bluetooth permissions required for nearby mesh discovery."
                    else -> null
                }
            )
        }
    }

    private fun hasBleHardware(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
            adapter != null
    }

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            val serviceData = result.scanRecord?.getServiceData(ParcelUuid(SERVICE_UUID))
            val parsedInfo = serviceData?.let { String(it, Charsets.UTF_8) } ?: ""
            val parts = parsedInfo.split("|")
            val advertisedDeviceId = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: address
            val advertisedName = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
                ?: runCatching { device.name }.getOrNull()
                ?: "Campus Node"

            upsertDiscoveredPeer(
                NearbyPeer(
                    peerAddress = address,
                    deviceId = advertisedDeviceId,
                    displayName = advertisedName,
                    rssi = result.rssi,
                    transport = TransportChannel.BLE,
                    lastSeenAt = System.currentTimeMillis()
                )
            )
        }

        override fun onScanFailed(errorCode: Int) {
            _bleStatus.update { it.copy(scanning = false, error = "BLE scan failed (code $errorCode)") }
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            _bleStatus.update { it.copy(advertising = true, error = null) }
        }

        override fun onStartFailure(errorCode: Int) {
            _bleStatus.update { it.copy(advertising = false, error = "BLE advertise failed (code $errorCode)") }
        }
    }

    override fun startDiscovery(batterySaver: Boolean) {
        refreshState()
        if (!isAvailableAndReady) return
        val scanner = adapter?.bluetoothLeScanner ?: run {
            _bleStatus.update { it.copy(error = "BLE scanner unavailable") }
            return
        }
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(SERVICE_UUID))
            .build()
        val scanMode = if (batterySaver) {
            ScanSettings.SCAN_MODE_LOW_POWER
        } else {
            ScanSettings.SCAN_MODE_BALANCED
        }
        val settings = ScanSettings.Builder()
            .setScanMode(scanMode)
            .build()

        runCatching {
            scanner.startScan(listOf(filter), settings, scanCallback)
            _bleStatus.update { it.copy(scanning = true, error = null) }
        }.onFailure { err ->
            _bleStatus.update { it.copy(scanning = false, error = err.message) }
        }
    }

    override fun stopDiscovery() {
        if (!hasBlePermissions()) {
            _bleStatus.update { it.copy(scanning = false) }
            return
        }
        runCatching {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        }
        _bleStatus.update { it.copy(scanning = false) }
    }

    override fun startAdvertising(localDeviceId: String, displayName: String) {
        refreshState()
        if (!isAvailableAndReady) return
        ensureGattServerStarted()

        val advertiser = adapter?.bluetoothLeAdvertiser ?: run {
            _bleStatus.update { it.copy(error = "BLE advertising not supported on this hardware") }
            return
        }

        val shortPayload = "${localDeviceId.take(12)}|${displayName.take(10)}".toByteArray(Charsets.UTF_8)
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(SERVICE_UUID))
            .addServiceData(ParcelUuid(SERVICE_UUID), shortPayload)
            .build()

        runCatching {
            advertiser.startAdvertising(settings, data, advertiseCallback)
        }.onFailure { err ->
            _bleStatus.update { it.copy(advertising = false, error = err.message) }
        }
    }

    override fun stopAdvertising() {
        if (!hasBlePermissions()) {
            _bleStatus.update { it.copy(advertising = false) }
            return
        }
        runCatching {
            adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback)
        }
        _bleStatus.update { it.copy(advertising = false) }
    }

    private fun ensureGattServerStarted() {
        if (gattServer != null || !hasBlePermissions()) return
        val server = bluetoothManager?.openGattServer(context, object : BluetoothGattServerCallback() {
            override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connectedCentralDevices[device.address] = device
                    updatePeerConnectionState(device.address, PeerConnectionState.CONNECTED)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connectedCentralDevices.remove(device.address)
                    updatePeerConnectionState(device.address, PeerConnectionState.DISCONNECTED)
                }
            }

            override fun onCharacteristicWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                characteristic: BluetoothGattCharacteristic,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray
            ) {
                if (characteristic.uuid == CHAR_RX_UUID) {
                    handleIncomingChunk(device.address, value)
                }
                if (responseNeeded) {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
                }
            }

            override fun onDescriptorWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                descriptor: BluetoothGattDescriptor,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray
            ) {
                if (responseNeeded) {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
                }
            }
        }) ?: return

        val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val rxChar = BluetoothGattCharacteristic(
            CHAR_RX_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE
        )
        val txChar = BluetoothGattCharacteristic(
            CHAR_TX_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        val cccd = BluetoothGattDescriptor(
            CCCD_UUID,
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
        )
        txChar.addDescriptor(cccd)
        service.addCharacteristic(rxChar)
        service.addCharacteristic(txChar)
        server.addService(service)
        gattServer = server
    }

    override suspend fun connectPeer(peerAddress: String): Result<Unit> = runCatching {
        if (!isAvailableAndReady) throw IllegalStateException("Bluetooth LE unavailable or permission denied")
        val device = adapter?.getRemoteDevice(peerAddress)
            ?: throw IllegalArgumentException("Invalid peer Bluetooth address")

        updatePeerConnectionState(peerAddress, PeerConnectionState.REQUESTING)
        val connectedDeferred = CompletableDeferred<Boolean>()

        val gatt = device.connectGatt(context, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    gatt.requestMtu(247)
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    activeGatts.remove(peerAddress)
                    updatePeerConnectionState(peerAddress, PeerConnectionState.DISCONNECTED)
                    if (!connectedDeferred.isCompleted) connectedDeferred.complete(false)
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    negotiatedMtu[peerAddress] = mtu
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val tx = gatt.getService(SERVICE_UUID)?.getCharacteristic(CHAR_TX_UUID)
                if (status == BluetoothGatt.GATT_SUCCESS && tx != null) {
                    gatt.setCharacteristicNotification(tx, true)
                    val desc = tx.getDescriptor(CCCD_UUID)
                    if (desc != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                        } else {
                            @Suppress("DEPRECATION")
                            desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            gatt.writeDescriptor(desc)
                        }
                    }
                    activeGatts[peerAddress] = gatt
                    updatePeerConnectionState(peerAddress, PeerConnectionState.CONNECTED)
                    if (!connectedDeferred.isCompleted) connectedDeferred.complete(true)
                } else {
                    if (!connectedDeferred.isCompleted) connectedDeferred.complete(false)
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                writeCompletion[peerAddress]?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                if (characteristic.uuid == CHAR_TX_UUID) {
                    handleIncomingChunk(peerAddress, value)
                }
            }

            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (characteristic.uuid == CHAR_TX_UUID) {
                    handleIncomingChunk(peerAddress, characteristic.value ?: return)
                }
            }
        }, BluetoothDevice.TRANSPORT_LE)

        activeGatts[peerAddress] = gatt
        val ok = withTimeoutOrNull(10_000L) { connectedDeferred.await() } ?: false
        if (!ok) {
            gatt.disconnect()
            gatt.close()
            activeGatts.remove(peerAddress)
            updatePeerConnectionState(peerAddress, PeerConnectionState.DISCONNECTED)
            throw IllegalStateException("BLE GATT connection timed out or service unavailable")
        }
    }

    override suspend fun disconnectPeer(peerAddress: String) {
        activeGatts.remove(peerAddress)?.let {
            runCatching { it.disconnect(); it.close() }
        }
        connectedCentralDevices.remove(peerAddress)
        updatePeerConnectionState(peerAddress, PeerConnectionState.DISCONNECTED)
    }

    override suspend fun sendBytes(peerAddress: String, bytes: ByteArray): Result<Unit> = sendMutex.withLock {
        runCatching {
            val mtuPayload = ((negotiatedMtu[peerAddress] ?: DEFAULT_CHUNK_PAYLOAD) - 12).coerceAtLeast(64)
            val chunks = chunkFrame(bytes, mtuPayload)
            val gatt = activeGatts[peerAddress]
            val centralDevice = connectedCentralDevices[peerAddress]

            if (gatt != null) {
                val rx = gatt.getService(SERVICE_UUID)?.getCharacteristic(CHAR_RX_UUID)
                    ?: throw IllegalStateException("Peer BLE RX characteristic unavailable")
                for (chunk in chunks) {
                    val ack = CompletableDeferred<Boolean>()
                    writeCompletion[peerAddress] = ack
                    val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(rx, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        rx.value = chunk
                        @Suppress("DEPRECATION")
                        rx.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(rx)
                    }
                    if (!initiated) throw IllegalStateException("Failed to initiate BLE GATT write")
                    val ok = withTimeoutOrNull(5_000L) { ack.await() } ?: false
                    if (!ok) throw IllegalStateException("BLE GATT chunk write timed out")
                }
            } else if (centralDevice != null && gattServer != null) {
                val tx = gattServer?.getService(SERVICE_UUID)?.getCharacteristic(CHAR_TX_UUID)
                    ?: throw IllegalStateException("Local BLE TX characteristic unavailable")
                for (chunk in chunks) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gattServer?.notifyCharacteristicChanged(centralDevice, tx, false, chunk)
                    } else {
                        @Suppress("DEPRECATION")
                        tx.value = chunk
                        @Suppress("DEPRECATION")
                        gattServer?.notifyCharacteristicChanged(centralDevice, tx, false)
                    }
                }
            } else {
                throw IllegalStateException("Peer $peerAddress is not connected over BLE")
            }
        }
    }

    private fun chunkFrame(payload: ByteArray, maxChunkSize: Int): List<ByteArray> {
        val frameId = (System.nanoTime() and 0xFFFFFFFFL).toInt()
        val total = ((payload.size + maxChunkSize - 1) / maxChunkSize).coerceAtLeast(1)
        val result = ArrayList<ByteArray>(total)
        for (seq in 0 until total) {
            val start = seq * maxChunkSize
            val end = minOf(payload.size, start + maxChunkSize)
            val sliceLen = end - start
            val packet = ByteBuffer.allocate(8 + sliceLen)
                .putInt(frameId)
                .putShort(seq.toShort())
                .putShort(total.toShort())
                .put(payload, start, sliceLen)
                .array()
            result.add(packet)
        }
        return result
    }

    private fun handleIncomingChunk(fromAddress: String, chunk: ByteArray) {
        if (chunk.size < 8) return
        val buffer = ByteBuffer.wrap(chunk)
        val frameId = buffer.int
        val seq = buffer.short.toInt() and 0xFFFF
        val total = buffer.short.toInt() and 0xFFFF
        if (total <= 0 || seq >= total || total > 4096) return

        val data = ByteArray(buffer.remaining())
        buffer.get(data)

        val key = "$fromAddress:$frameId"
        val reassembly = incomingReassembly.getOrPut(key) { ReassemblyBuffer(total) }
        reassembly.chunks[seq] = data

        if (reassembly.chunks.size == reassembly.totalChunks) {
            incomingReassembly.remove(key)
            val full = ByteArrayOutputStream()
            for (i in 0 until reassembly.totalChunks) {
                val part = reassembly.chunks[i] ?: return
                full.write(part)
            }
            scope.launch {
                _incomingFrames.emit(
                    IncomingTransportFrame(
                        fromAddress = fromAddress,
                        transport = TransportChannel.BLE,
                        bytes = full.toByteArray()
                    )
                )
            }
        }
    }

    private fun upsertDiscoveredPeer(peer: NearbyPeer) {
        _peers.update { list ->
            val idx = list.indexOfFirst { it.peerAddress == peer.peerAddress }
            if (idx >= 0) {
                list.toMutableList().apply {
                    val prev = this[idx]
                    this[idx] = peer.copy(
                        connectionState = prev.connectionState,
                        ecdhPublicKeyBase64 = prev.ecdhPublicKeyBase64,
                        signingPublicKeyBase64 = prev.signingPublicKeyBase64
                    )
                }
            } else {
                list + peer
            }
        }
    }

    private fun updatePeerConnectionState(peerAddress: String, state: PeerConnectionState) {
        _peers.update { list ->
            list.map { if (it.peerAddress == peerAddress) it.copy(connectionState = state) else it }
        }
    }

    fun updatePeerIdentity(peerAddress: String, deviceId: String, displayName: String, ecdhPub: String?, signPub: String?) {
        _peers.update { list ->
            val exists = list.any { it.peerAddress == peerAddress }
            if (exists) {
                list.map {
                    if (it.peerAddress == peerAddress) {
                        it.copy(
                            deviceId = deviceId,
                            displayName = displayName,
                            ecdhPublicKeyBase64 = ecdhPub ?: it.ecdhPublicKeyBase64,
                            signingPublicKeyBase64 = signPub ?: it.signingPublicKeyBase64
                        )
                    } else it
                }
            } else {
                list + NearbyPeer(
                    peerAddress = peerAddress,
                    deviceId = deviceId,
                    displayName = displayName,
                    transport = TransportChannel.BLE,
                    connectionState = PeerConnectionState.CONNECTED,
                    ecdhPublicKeyBase64 = ecdhPub,
                    signingPublicKeyBase64 = signPub
                )
            }
        }
    }

    override fun shutdown() {
        stopDiscovery()
        stopAdvertising()
        activeGatts.values.forEach { runCatching { it.disconnect(); it.close() } }
        activeGatts.clear()
        runCatching { gattServer?.close() }
        gattServer = null
    }
}

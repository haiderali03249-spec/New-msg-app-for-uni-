package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppSettings
import com.example.mesh.NearbyPeer
import com.example.mesh.PeerConnectionState
import com.example.mesh.TransportChannel
import com.example.mesh.TransportStatus
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassStatusPill
import com.example.ui.components.NearbyScanningRadar
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.EmergencyRed
import com.example.ui.theme.EmeraldRelay
import com.example.ui.theme.SkyCyan
import com.example.ui.theme.SubtlePurple
import com.example.ui.theme.WarningAmber

@Composable
fun NearbyScreen(
    peers: List<NearbyPeer>,
    transportStatus: TransportStatus,
    settings: AppSettings,
    pendingRelayCount: Int,
    onToggleDiscovery: (Boolean) -> Unit,
    onToggleRelay: (Boolean) -> Unit,
    onRefreshHardware: () -> Unit,
    onConnectPeer: (NearbyPeer) -> Unit,
    onDisconnectPeer: (NearbyPeer) -> Unit,
    onRequestPair: (NearbyPeer) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current

    val requiredPermissions = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
            add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshHardware()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 110.dp)
    ) {
        item {
            Text(strings.nearbyTitle, style = MaterialTheme.typography.headlineMedium)
        }

        // Live Mesh Radar & Hardware Diagnostic Card
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NearbyScanningRadar(isScanning = settings.discoveryEnabled && transportStatus.bleScanning)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (settings.discoveryEnabled) strings.scanningOn else strings.scanningOff,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                GlassStatusPill(
                                    text = if (transportStatus.bleEnabled) "BLE ON" else "BLE OFF",
                                    dotColor = if (transportStatus.bleEnabled) EmeraldRelay else EmergencyRed
                                )
                                GlassStatusPill(
                                    text = if (transportStatus.wifiEnabled) "Wi-Fi ON" else "Wi-Fi OFF",
                                    dotColor = if (transportStatus.wifiEnabled) SkyCyan else WarningAmber
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Encrypted Relay Queue: $pendingRelayCount packet(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = SubtlePurple
                            )
                        }
                    }

                    transportStatus.activeError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodyMedium, color = WarningAmber)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Discovery", style = MaterialTheme.typography.titleMedium)
                        Switch(
                            checked = settings.discoveryEnabled,
                            onCheckedChange = onToggleDiscovery,
                            modifier = Modifier.testTag("nearby_discovery_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Multi-Hop Relay", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (settings.relayEnabled) strings.relayOn else strings.relayOff,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.relayEnabled,
                            onCheckedChange = onToggleRelay,
                            modifier = Modifier.testTag("nearby_relay_switch")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { permLauncher.launch(requiredPermissions) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Grant Permissions")
                        }
                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Radio Settings")
                        }
                    }
                }
            }
        }

        if (peers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Radar,
                    title = strings.noNearbyTitle,
                    subtitle = strings.noNearbySubtitle,
                    actionLabel = "Scan Again",
                    onAction = onRefreshHardware
                )
            }
        } else {
            items(peers, key = { "${it.transport}:${it.peerAddress}" }) { peer ->
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlightBorder = if (peer.connectionState == PeerConnectionState.CONNECTED) EmeraldRelay else null
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (peer.transport == TransportChannel.BLE) Icons.Default.Bluetooth else Icons.Default.Wifi,
                            contentDescription = peer.transport.name,
                            tint = if (peer.transport == TransportChannel.BLE) SkyCyan else SubtlePurple,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(peer.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${peer.transport.name} • RSSI ${peer.rssi} dBm • ${peer.connectionState.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (peer.connectionState == PeerConnectionState.CONNECTED) {
                            IconButton(onClick = { onRequestPair(peer) }) {
                                Icon(Icons.Default.PersonAdd, contentDescription = strings.requestPair, tint = SkyCyan)
                            }
                            IconButton(onClick = { onDisconnectPeer(peer) }) {
                                Icon(Icons.Default.LinkOff, contentDescription = strings.disconnect, tint = EmergencyRed)
                            }
                        } else {
                            Button(onClick = { onConnectPeer(peer) }) {
                                Icon(Icons.Default.Link, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.connect)
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.db.BackupRecordEntity
import com.example.data.db.ContactEntity
import com.example.data.db.LocalIdentityEntity
import com.example.data.prefs.AccentTheme
import com.example.data.prefs.AppSettings
import com.example.data.prefs.DeviceVisibility
import com.example.data.prefs.ThemeMode
import com.example.ui.components.GlassCard
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.EmergencyRed
import com.example.ui.theme.EmeraldRelay
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.SkyCyan
import com.example.ui.theme.SubtlePurple

@Composable
fun SettingsScreen(
    settings: AppSettings,
    identity: LocalIdentityEntity?,
    blockedContacts: List<ContactEntity>,
    backupRecords: List<BackupRecordEntity>,
    voiceBytes: Long,
    receivedFileBytes: Long,
    relayBytes: Long,
    relayServiceRunning: Boolean,
    backupBusy: Boolean,
    fingerprintProvider: (String, String) -> String,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetGlassIntensity: (Float) -> Unit,
    onSetAccentTheme: (AccentTheme) -> Unit,
    onSetReducedMotion: (Boolean) -> Unit,
    onSetLanguage: (String) -> Unit,
    onSetRelay: (Boolean) -> Unit,
    onSetDiscovery: (Boolean) -> Unit,
    onSetVisibility: (DeviceVisibility) -> Unit,
    onSetBatterySaver: (Boolean) -> Unit,
    onToggleForegroundRelay: (Boolean) -> Unit,
    onSetSound: (Boolean) -> Unit,
    onSetVibration: (Boolean) -> Unit,
    onSetPreviews: (Boolean) -> Unit,
    onSetQuietMode: (Boolean) -> Unit,
    onUnblockContact: (String) -> Unit,
    onPurgeExpired: () -> Unit,
    onClearTempRelay: () -> Unit,
    onExportBackup: (Uri, String, String) -> Unit,
    onRestoreBackup: (Uri, String) -> Unit,
    onUpdateProfile: (String, String) -> Unit,
    onOpenOwnerCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val tokens = LocalGlassTokens.current

    var showProfileDialog by remember { mutableStateOf(false) }
    var showBlockedDialog by remember { mutableStateOf(false) }
    var showBackupPasswordDialog by remember { mutableStateOf(false) }
    var isRestorePasswordMode by remember { mutableStateOf(false) }
    var pendingBackupUri by remember { mutableStateOf<Uri?>(null) }
    var backupPassword by remember { mutableStateOf("") }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var versionTapCount by remember { mutableStateOf(0) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val exportDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            pendingBackupUri = uri
            isRestorePasswordMode = false
            backupPassword = ""
            showBackupPasswordDialog = true
        }
    }

    val restoreDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingBackupUri = uri
            isRestorePasswordMode = true
            backupPassword = ""
            showBackupPasswordDialog = true
        }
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
            Text(strings.settingsTitle, style = MaterialTheme.typography.headlineMedium)
        }

        // Local Profile Card
        item {
            GlassCard(onClick = { showProfileDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(identity?.displayName ?: "M", identity?.avatarUri, 52)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(identity?.displayName ?: "Local Node", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = identity?.department?.ifBlank { "Tap to edit profile" } ?: "Tap to edit profile",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (identity != null) {
                            Text(
                                text = "ID: ${identity.deviceId.take(16)}...",
                                style = MaterialTheme.typography.labelSmall,
                                color = SkyCyan
                            )
                        }
                    }
                }
            }
        }

        // Appearance
        item {
            SettingsSectionCard(Icons.Default.Palette, strings.appearanceSection) {
                Text("Theme Mode", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onSetThemeMode(mode) },
                            label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                Text("Accent Color", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AccentTheme.entries.forEach { acc ->
                        FilterChip(
                            selected = settings.accentTheme == acc,
                            onClick = { onSetAccentTheme(acc) },
                            label = { Text(acc.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                Text("Liquid Glass Transparency (${(settings.glassIntensity * 100).toInt()}%)")
                Slider(
                    value = settings.glassIntensity,
                    onValueChange = onSetGlassIntensity,
                    valueRange = 0.25f..1f
                )
                SettingsSwitchRow(
                    title = "Reduced Motion",
                    subtitle = "Minimize animations for accessibility & battery",
                    checked = settings.reducedMotion,
                    onCheckedChange = onSetReducedMotion
                )
            }
        }

        // Language
        item {
            SettingsSectionCard(Icons.Default.Language, strings.languageSection) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = settings.languageCode == "en",
                        onClick = { onSetLanguage("en") },
                        label = { Text(strings.english) },
                        modifier = Modifier.testTag("lang_en_chip")
                    )
                    FilterChip(
                        selected = settings.languageCode == "ur",
                        onClick = { onSetLanguage("ur") },
                        label = { Text(strings.urdu) },
                        modifier = Modifier.testTag("lang_ur_chip")
                    )
                }
            }
        }

        // Connectivity & Background Relay
        item {
            SettingsSectionCard(Icons.Default.SettingsEthernet, strings.connectivitySection) {
                SettingsSwitchRow("Mesh Discovery", "BLE & Wi-Fi Direct peer scanning", settings.discoveryEnabled, onSetDiscovery)
                SettingsSwitchRow("Multi-Hop Relay", "Forward encrypted packets for others", settings.relayEnabled, onSetRelay)
                SettingsSwitchRow("Battery Saver Scanning", "Lower BLE scan duty cycle", settings.batterySaverMode, onSetBatterySaver)
                Text("Device Visibility", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DeviceVisibility.entries.forEach { vis ->
                        FilterChip(
                            selected = settings.deviceVisibility == vis,
                            onClick = { onSetVisibility(vis) },
                            label = { Text(vis.name.replace("_", " ").lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (relayServiceRunning) "Background Relay: RUNNING" else "Background Relay: STOPPED",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (relayServiceRunning) EmeraldRelay else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Android may limit background scanning under Doze or vendor battery rules.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(onClick = { onToggleForegroundRelay(!relayServiceRunning) }) {
                        Text(if (relayServiceRunning) "Stop" else "Start")
                    }
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Android Battery Optimization Settings")
                }
            }
        }

        // Privacy & Security
        item {
            SettingsSectionCard(Icons.Default.Security, strings.privacySection) {
                if (identity != null) {
                    val fp = remember(identity) {
                        fingerprintProvider(identity.ecdhPublicKeyBase64, identity.signingPublicKeyBase64)
                    }
                    Text("Encryption: EC P-256 ECDH + HKDF-SHA256 + AES-256-GCM", style = MaterialTheme.typography.bodyMedium)
                    Text("Private keys wrapped via Android Keystore", style = MaterialTheme.typography.bodyMedium, color = SkyCyan)
                    Text("Local Key Fingerprint:\n$fp", style = MaterialTheme.typography.labelSmall)
                }
                SettingsSwitchRow("Show Message Previews", "Display message text in notifications", settings.showMessagePreviews, onSetPreviews)
                OutlinedButton(onClick = { showBlockedDialog = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Blocked Contacts (${blockedContacts.size})")
                }
            }
        }

        // Notifications
        item {
            SettingsSectionCard(Icons.Default.Notifications, strings.notificationsSection) {
                SettingsSwitchRow("Sound", "Play notification tone", settings.soundEnabled, onSetSound)
                SettingsSwitchRow("Vibration", "Vibrate on incoming messages", settings.vibrationEnabled, onSetVibration)
                SettingsSwitchRow("Quiet Mode", "Mute non-emergency alerts", settings.quietMode, onSetQuietMode)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(
                        onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Check Notification Permission")
                    }
                }
            }
        }

        // Storage & Cleanup
        item {
            SettingsSectionCard(Icons.Default.CleaningServices, strings.storageSection) {
                Text("Voice Messages: ${formatBytes(voiceBytes)}", style = MaterialTheme.typography.bodyMedium)
                Text("Received Media & Docs: ${formatBytes(receivedFileBytes)}", style = MaterialTheme.typography.bodyMedium)
                Text("Temporary Relay Queue: ${formatBytes(relayBytes)}", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onPurgeExpired, modifier = Modifier.weight(1f)) {
                        Text("Purge Expired")
                    }
                    OutlinedButton(onClick = onClearTempRelay, modifier = Modifier.weight(1f)) {
                        Text("Clear Relay Cache")
                    }
                }
            }
        }

        // Backup & Restore
        item {
            SettingsSectionCard(Icons.Default.Backup, strings.backupSection) {
                if (backupBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    "Backups are encrypted locally with PBKDF2-SHA256 + AES-256-GCM at a folder you choose.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            exportDocLauncher.launch("campus_mesh_backup_${System.currentTimeMillis()}.cmbak")
                        },
                        enabled = !backupBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Lock, null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export")
                    }
                    OutlinedButton(
                        onClick = { restoreDocLauncher.launch(arrayOf("*/*")) },
                        enabled = !backupBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Restore, null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore")
                    }
                }
                if (backupRecords.isNotEmpty()) {
                    val latest = backupRecords.first()
                    Text(
                        "Last: ${latest.status} • ${latest.fileName} (${formatBytes(latest.byteSize)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = SkyCyan
                    )
                }
            }
        }

        // Contact Owner (Part 14)
        item {
            SettingsSectionCard(Icons.Default.SupportAgent, strings.contactOwnerTitle) {
                Text("Owner: Haider Ali", style = MaterialTheme.typography.titleMedium)
                Text("WhatsApp: 0324 9192862", style = MaterialTheme.typography.labelSmall, color = SkyCyan)
                Text(strings.contactOwnerDesc, style = MaterialTheme.typography.bodyMedium)
                Button(
                    onClick = {
                        val url = "https://wa.me/923249192862"
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        runCatching { context.startActivity(intent) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldRelay),
                    modifier = Modifier.fillMaxWidth().testTag("contact_owner_button")
                ) {
                    Text(strings.contactOwnerButton, color = Color.White)
                }
            }
        }

        // About & Restricted Owner Update Portal
        item {
            SettingsSectionCard(Icons.Default.Info, strings.aboutSection) {
                Text(
                    text = "Campus Mesh • Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clickable {
                        versionTapCount++
                        if (versionTapCount >= 5) {
                            versionTapCount = 0
                            onOpenOwnerCenter()
                        }
                    }
                )
                Text(
                    "100% offline peer-to-peer architecture. Private keys remain inside Android Keystore.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { showLicensesDialog = true }, modifier = Modifier.weight(1f)) {
                        Text("Licences")
                    }
                    OutlinedButton(
                        onClick = onOpenOwnerCenter,
                        modifier = Modifier.weight(1f).testTag("open_owner_center_button")
                    ) {
                        Icon(Icons.Default.AdminPanelSettings, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Owner Portal")
                    }
                }
            }
        }
    }

    // Profile Edit Dialog
    if (showProfileDialog && identity != null) {
        var name by remember { mutableStateOf(identity.displayName) }
        var dept by remember { mutableStateOf(identity.department) }
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text("Edit Local Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") })
                    OutlinedTextField(value = dept, onValueChange = { dept = it }, label = { Text("Department") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateProfile(name, dept)
                    showProfileDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showProfileDialog = false }) { Text("Cancel") } }
        )
    }

    // Blocked Contacts Dialog
    if (showBlockedDialog) {
        AlertDialog(
            onDismissRequest = { showBlockedDialog = false },
            title = { Text("Blocked Contacts") },
            text = {
                if (blockedContacts.isEmpty()) {
                    Text("No blocked contacts.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        blockedContacts.forEach { bc ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(bc.displayName)
                                TextButton(onClick = { onUnblockContact(bc.contactId) }) {
                                    Text("Unblock", color = EmergencyRed)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBlockedDialog = false }) { Text("Close") } }
        )
    }

    // Backup Password Dialog
    if (showBackupPasswordDialog && pendingBackupUri != null) {
        AlertDialog(
            onDismissRequest = { showBackupPasswordDialog = false },
            title = { Text(if (isRestorePasswordMode) "Enter Backup Password" else "Encrypt Backup") },
            text = {
                OutlinedTextField(
                    value = backupPassword,
                    onValueChange = { backupPassword = it },
                    label = { Text("Password (min 6 chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val uri = pendingBackupUri ?: return@Button
                    if (isRestorePasswordMode) {
                        onRestoreBackup(uri, backupPassword)
                    } else {
                        onExportBackup(uri, backupPassword, "campus_mesh_backup.cmbak")
                    }
                    showBackupPasswordDialog = false
                    backupPassword = ""
                }) { Text(if (isRestorePasswordMode) "Restore" else "Encrypt & Save") }
            },
            dismissButton = {
                TextButton(onClick = { showBackupPasswordDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Open Source Licenses Dialog
    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = { Text("Open Source Licences") },
            text = {
                Text(
                    "• AndroidX Jetpack Compose, Room, WorkManager, CameraX, DataStore (Apache 2.0)\n" +
                        "• Kotlin Coroutines (Apache 2.0)\n" +
                        "• ZXing Core (Apache 2.0)\n" +
                        "• Coil (Apache 2.0)\n" +
                        "• OkHttp (Apache 2.0)"
                )
            },
            confirmButton = { TextButton(onClick = { showLicensesDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    val tokens = LocalGlassTokens.current
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tokens.accentPrimary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.2f MB", bytes / (1024f * 1024f))
    }
}

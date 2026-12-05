package com.example.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.db.OwnerUpdateLogEntity
import com.example.owner.OwnerAuthState
import com.example.owner.ZipValidationReport
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidGlassBackground
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.EmergencyRed
import com.example.ui.theme.EmeraldRelay
import com.example.ui.theme.SkyCyan
import com.example.ui.theme.WarningAmber

@Composable
fun OwnerUpdateScreen(
    initialBackendUrl: String,
    authState: OwnerAuthState,
    signingSha256: String,
    zipReport: ZipValidationReport?,
    uploadProgress: Float,
    auditLogs: List<OwnerUpdateLogEntity>,
    onBack: () -> Unit,
    onAuthenticate: (backendUrl: String, password: String) -> Unit,
    onLockSession: () -> Unit,
    onValidateZip: (Uri, String) -> Unit,
    onUploadZip: (String, Uri) -> Unit,
    onDownloadSourceZip: (String, Uri) -> Unit
) {
    val strings = LocalAppStrings.current
    var backendUrl by remember(initialBackendUrl) { mutableStateOf(initialBackendUrl) }
    var ownerPassword by remember { mutableStateOf("") }
    var selectedZipUri by remember { mutableStateOf<Uri?>(null) }

    val pickZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedZipUri = uri
            onValidateZip(uri, "owner_source_package.zip")
        }
    }

    val saveSourceZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            onDownloadSourceZip(backendUrl, uri)
        }
    }

    LiquidGlassBackground {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                    Text(strings.ownerCenterTitle, style = MaterialTheme.typography.headlineMedium)
                }
            }

            // Honest Android Update Architecture Notice
            item {
                GlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = WarningAmber) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null, tint = WarningAmber)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Source Archive vs APK Update Notice", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "A source .zip is not an installable Android update. Real app updates require a properly signed APK with a matching package ID (com.campusmesh.app), incremented versionCode, and Android's standard user-approved installation. Normal offline mesh messaging never depends on this owner backend.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            // Signing Certificate Check
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.VerifiedUser, null, tint = EmeraldRelay)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Installed APK Signing SHA-256", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(signingSha256, style = MaterialTheme.typography.labelSmall, color = SkyCyan)
                    }
                }
            }

            // Owner Authentication Card (Never hardcoded!)
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, null, tint = SkyCyan)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (authState.isAuthenticated) "Owner Session Active" else "Owner Backend Authentication",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        OutlinedTextField(
                            value = backendUrl,
                            onValueChange = { backendUrl = it },
                            label = { Text("Private HTTPS Owner Backend URL") },
                            placeholder = { Text("https://updates.example.edu") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("owner_url_input")
                        )
                        if (!authState.isAuthenticated) {
                            OutlinedTextField(
                                value = ownerPassword,
                                onValueChange = { ownerPassword = it },
                                label = { Text("Owner Password (verified via PBKDF2 on server)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("owner_password_input")
                            )
                            authState.lastError?.let { err ->
                                Text(err, color = EmergencyRed, style = MaterialTheme.typography.bodyMedium)
                            }
                            Button(
                                onClick = {
                                    val pw = ownerPassword
                                    ownerPassword = ""
                                    onAuthenticate(backendUrl, pw)
                                },
                                modifier = Modifier.fillMaxWidth().testTag("owner_auth_button")
                            ) {
                                Text("Authenticate Over HTTPS")
                            }
                        } else {
                            OutlinedButton(onClick = onLockSession, modifier = Modifier.fillMaxWidth()) {
                                Text("Lock Owner Session")
                            }
                        }
                    }
                }
            }

            // Source ZIP Validation, Upload & Download
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Source Package Validation & Transfer", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Validates selected ZIP archives locally against Zip-Slip traversal, Zip bombs, and Gradle project integrity before upload.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { pickZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
                            modifier = Modifier.fillMaxWidth().testTag("owner_pick_zip_button")
                        ) {
                            Text("Select & Validate Source ZIP")
                        }

                        zipReport?.let { rep ->
                            Text(
                                text = if (rep.isValid) {
                                    "VALID ZIP: ${rep.entryCount} entries • Gradle=${rep.hasGradleStructure}\nSHA-256: ${rep.sha256Hex.take(24)}..."
                                } else {
                                    "REJECTED: ${rep.errorMessage}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (rep.isValid) EmeraldRelay else EmergencyRed
                            )
                        }

                        if (uploadProgress in 0.01f..0.99f) {
                            LinearProgressIndicator(progress = { uploadProgress }, modifier = Modifier.fillMaxWidth())
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { selectedZipUri?.let { onUploadZip(backendUrl, it) } },
                                enabled = authState.isAuthenticated && zipReport?.isValid == true && selectedZipUri != null,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CloudUpload, null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Upload ZIP")
                            }
                            OutlinedButton(
                                onClick = { saveSourceZipLauncher.launch("campus_mesh_source.zip") },
                                enabled = authState.isAuthenticated,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CloudDownload, null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Download ZIP")
                            }
                        }
                    }
                }
            }

            if (auditLogs.isNotEmpty()) {
                item {
                    Text("Owner Audit Log", style = MaterialTheme.typography.titleMedium)
                }
                items(auditLogs, key = { it.id }) { log ->
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "${log.action} • ${log.status}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (log.status in listOf("SUCCESS", "VALID", "UPLOADED", "DOWNLOADED")) EmeraldRelay else WarningAmber
                            )
                            Text(log.details, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${log.archiveName} • ${formatShortTime(log.timestamp)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

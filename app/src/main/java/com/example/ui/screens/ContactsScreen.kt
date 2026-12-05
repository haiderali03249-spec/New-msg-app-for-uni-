package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PeopleOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.crypto.QrPairingCodec
import com.example.data.db.ContactEntity
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.GlassCard
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.EmergencyRed
import com.example.ui.theme.EmeraldRelay
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.SkyCyan
import com.example.ui.theme.WarningAmber
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors

@Composable
fun ContactsScreen(
    contacts: List<ContactEntity>,
    pendingRequests: List<ContactEntity>,
    personalQrPayload: String?,
    fingerprintProvider: (String, String) -> String,
    onPairFromQr: (String) -> Boolean,
    onAcceptRequest: (String) -> Unit,
    onRejectRequest: (String) -> Unit,
    onToggleBlock: (String, Boolean) -> Unit,
    onToggleEmergency: (String, Boolean) -> Unit,
    onRemoveContact: (String) -> Unit,
    onOpenChat: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val tokens = LocalGlassTokens.current

    var searchQuery by remember { mutableStateOf("") }
    var showMyQrDialog by remember { mutableStateOf(false) }
    var showScannerDialog by remember { mutableStateOf(false) }
    var selectedContact by remember { mutableStateOf<ContactEntity?>(null) }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showScannerDialog = true
    }

    val filtered = remember(contacts, searchQuery) {
        if (searchQuery.isBlank()) contacts
        else contacts.filter {
            it.displayName.contains(searchQuery, ignoreCase = true) ||
                it.department.contains(searchQuery, ignoreCase = true)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(strings.contactsTitle, style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showMyQrDialog = true },
                    modifier = Modifier.testTag("my_qr_button")
                ) {
                    Icon(Icons.Default.QrCode2, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.myQrCode)
                }
                Button(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) showScannerDialog = true
                        else cameraPermLauncher.launch(Manifest.permission.CAMERA)
                    },
                    modifier = Modifier.testTag("scan_qr_button")
                ) {
                    Icon(Icons.Default.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.scanQr)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search contacts or department...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 110.dp)
        ) {
            if (pendingRequests.isNotEmpty()) {
                item {
                    Text(
                        text = "${strings.pairingRequests} (${pendingRequests.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = SkyCyan
                    )
                }
                items(pendingRequests, key = { "req_${it.contactId}" }) { req ->
                    GlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = SkyCyan) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatar(req.displayName, req.avatarUri, 42)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(req.displayName, style = MaterialTheme.typography.titleMedium)
                                Text("Wants to pair over mesh", style = MaterialTheme.typography.bodyMedium)
                            }
                            IconButton(onClick = { onAcceptRequest(req.contactId) }) {
                                Icon(Icons.Default.Check, contentDescription = strings.accept, tint = EmeraldRelay)
                            }
                            IconButton(onClick = { onRejectRequest(req.contactId) }) {
                                Icon(Icons.Default.Close, contentDescription = strings.reject, tint = EmergencyRed)
                            }
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.PeopleOutline,
                        title = "No Paired Contacts",
                        subtitle = "Scan a friend's Campus Mesh QR code or send a pairing request from the Nearby tab to verify public keys.",
                        actionLabel = strings.scanQr,
                        onAction = {
                            val granted = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) showScannerDialog = true
                            else cameraPermLauncher.launch(Manifest.permission.CAMERA)
                        }
                    )
                }
            } else {
                items(filtered, key = { it.contactId }) { contact ->
                    GlassCard(
                        onClick = { selectedContact = contact },
                        modifier = Modifier.fillMaxWidth().testTag("contact_card_${contact.contactId}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatar(contact.displayName, contact.avatarUri)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(contact.displayName, style = MaterialTheme.typography.titleMedium)
                                    if (contact.isVerified) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Icon(
                                            Icons.Default.VerifiedUser,
                                            contentDescription = "Verified",
                                            tint = EmeraldRelay,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    if (contact.isEmergencyContact) {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            Icons.Default.Star,
                                            contentDescription = "Emergency Contact",
                                            tint = WarningAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = contact.department.ifBlank { "ID: ${contact.contactId.take(12)}..." },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onOpenChat(contact.contactId) }) {
                                Text("Chat")
                            }
                        }
                    }
                }
            }
        }
    }

    // My QR Code Dialog
    if (showMyQrDialog && personalQrPayload != null) {
        val qrBitmap = remember(personalQrPayload) { QrPairingCodec.generateQrBitmap(personalQrPayload, 560) }
        AlertDialog(
            onDismissRequest = { showMyQrDialog = false },
            title = { Text(strings.myQrCode) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(shape = RoundedCornerShape(18.dp), color = Color.White) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Personal Campus Mesh QR code",
                            modifier = Modifier.size(220.dp).padding(12.dp)
                        )
                    }
                    Text(
                        text = "Contains your public EC P-256 verification keys only. Private keys never leave Android Keystore.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Campus Mesh QR", personalQrPayload))
                    }) {
                        Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy QR Card")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMyQrDialog = false }) { Text("Done") } }
        )
    }

    // Real CameraX + ZXing QR Scanner Dialog (with manual signed QR string paste fallback)
    if (showScannerDialog) {
        QrScannerDialog(
            onDismiss = { showScannerDialog = false },
            onQrDetected = { raw ->
                if (onPairFromQr(raw)) {
                    showScannerDialog = false
                }
            }
        )
    }

    // Contact Detail & Key Verification Dialog
    selectedContact?.let { contact ->
        val fingerprint = remember(contact) {
            fingerprintProvider(contact.ecdhPublicKeyBase64, contact.signingPublicKeyBase64)
        }
        AlertDialog(
            onDismissRequest = { selectedContact = null },
            title = { Text(contact.displayName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (contact.department.isNotBlank()) {
                        Text("Department: ${contact.department}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("Device ID: ${contact.contactId.take(16)}...", style = MaterialTheme.typography.labelSmall)
                    Text("Key Fingerprint:\n$fingerprint", style = MaterialTheme.typography.labelSmall, color = SkyCyan)
                    Text("Last Transport: ${contact.lastTransport}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onToggleEmergency(contact.contactId, !contact.isEmergencyContact)
                                selectedContact = contact.copy(isEmergencyContact = !contact.isEmergencyContact)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                if (contact.isEmergencyContact) Icons.Default.Star else Icons.Default.StarBorder,
                                null,
                                tint = WarningAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (contact.isEmergencyContact) "Emergency" else "Mark SOS")
                        }
                        OutlinedButton(
                            onClick = {
                                onToggleBlock(contact.contactId, !contact.isBlocked)
                                selectedContact = null
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Block, null, tint = EmergencyRed, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (contact.isBlocked) strings.unblock else strings.block)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    selectedContact = null
                    onOpenChat(contact.contactId)
                }) { Text("Open Chat") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onRemoveContact(contact.contactId)
                    selectedContact = null
                }) {
                    Icon(Icons.Default.Delete, null, tint = EmergencyRed, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(strings.removeContact, color = EmergencyRed)
                }
            }
        )
    }
}

@Composable
private fun QrScannerDialog(
    onDismiss: () -> Unit,
    onQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var manualPaste by remember { mutableStateOf("") }
    val reader = remember { MultiFormatReader() }
    val executor = remember { Executors.newSingleThreadExecutor() }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Scan Campus Mesh QR", style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close") }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    AndroidView(
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener({
                                runCatching {
                                    val provider = future.get()
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = previewView.surfaceProvider
                                    }
                                    val analysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()
                                        .also { analyzer ->
                                            analyzer.setAnalyzer(executor) { imageProxy ->
                                                try {
                                                    val buffer = imageProxy.planes[0].buffer
                                                    val data = ByteArray(buffer.remaining())
                                                    buffer.get(data)
                                                    val source = PlanarYUVLuminanceSource(
                                                        data,
                                                        imageProxy.width,
                                                        imageProxy.height,
                                                        0, 0,
                                                        imageProxy.width,
                                                        imageProxy.height,
                                                        false
                                                    )
                                                    val bitmap = BinaryBitmap(HybridBinarizer(source))
                                                    val res = runCatching { reader.decode(bitmap) }.getOrNull()
                                                    if (res != null && res.text.startsWith("CAMPUSMESH:")) {
                                                        ContextCompat.getMainExecutor(ctx).execute {
                                                            onQrDetected(res.text)
                                                        }
                                                    }
                                                } finally {
                                                    imageProxy.close()
                                                }
                                            }
                                        }
                                    provider.unbindAll()
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        analysis
                                    )
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            previewView
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                OutlinedTextField(
                    value = manualPaste,
                    onValueChange = { manualPaste = it },
                    label = { Text("Or paste signed CAMPUSMESH:v1: card") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onQrDetected(manualPaste) },
                    enabled = manualPaste.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Verify & Pair")
                }
            }
        }
    }
}

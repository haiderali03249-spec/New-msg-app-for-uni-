package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.db.AttachmentEntity
import com.example.data.db.ContactEntity
import com.example.data.db.ConversationEntity
import com.example.data.db.MessageEntity
import com.example.data.db.MessageStatus
import com.example.data.db.MessageType
import com.example.data.db.MessageWithAttachment
import com.example.data.db.WallpaperType
import com.example.media.VoiceAudioManager
import com.example.media.VoicePlaybackState
import com.example.media.VoiceRecordingState
import com.example.ui.components.GlassCard
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.EmergencyRed
import com.example.ui.theme.EmeraldRelay
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.NavyDeep
import com.example.ui.theme.SkyCyan
import com.example.ui.theme.SubtlePurple
import com.example.ui.theme.WarningAmber
import java.io.File

@Composable
fun ChatDetailScreen(
    contact: ContactEntity?,
    conversation: ConversationEntity?,
    messages: List<MessageWithAttachment>,
    allContacts: List<ContactEntity>,
    recordingState: VoiceRecordingState,
    playbackState: VoicePlaybackState,
    voiceManager: VoiceAudioManager,
    onBack: () -> Unit,
    onOpenWallpaper: () -> Unit,
    onMarkRead: () -> Unit,
    onSendText: (text: String, replyToId: String?, replyPreview: String?) -> Unit,
    onSendVoice: () -> Unit,
    onSendImageUri: (Uri) -> Unit,
    onSendVideoUri: (Uri) -> Unit,
    onSendDocumentUri: (Uri) -> Unit,
    onForwardMessage: (MessageEntity, String) -> Unit,
    onDeleteMessages: (List<String>) -> Unit
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val tokens = LocalGlassTokens.current
    val listState = rememberLazyListState()

    var textInput by remember { mutableStateOf("") }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showAttachmentBar by remember { mutableStateOf(false) }
    var replyTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var forwardTargetMsg by remember { mutableStateOf<MessageEntity?>(null) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    var previewVideoPath by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(messages.size) {
        onMarkRead()
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    DisposableEffect(Unit) {
        onDispose { voiceManager.stopPlayback() }
    }

    val recordAudioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) voiceManager.startRecording()
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            pendingCameraUri?.let(onSendImageUri)
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val file = File(File(context.cacheDir, "camera").apply { mkdirs() }, "cam_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(onSendImageUri) }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(onSendVideoUri) }

    val docPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(onSendDocumentUri) }

    Box(modifier = Modifier.fillMaxSize()) {
        ChatWallpaperLayer(conversation = conversation)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top Bar (Normal or Selection mode)
            GlassCard(
                cornerRadius = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (selectedIds.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection")
                        }
                        Text(
                            text = "${selectedIds.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (selectedIds.size == 1) {
                            val selectedMsg = messages.firstOrNull { it.message.messageId == selectedIds.first() }?.message
                            if (selectedMsg != null) {
                                IconButton(onClick = {
                                    replyTarget = selectedMsg
                                    selectedIds = emptySet()
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = strings.reply)
                                }
                                IconButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Campus Mesh", selectedMsg.textContent))
                                    selectedIds = emptySet()
                                }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = strings.copy)
                                }
                                IconButton(onClick = {
                                    forwardTargetMsg = selectedMsg
                                    selectedIds = emptySet()
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = strings.forward)
                                }
                            }
                        }
                        IconButton(onClick = {
                            onDeleteMessages(selectedIds.toList())
                            selectedIds = emptySet()
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = strings.delete, tint = EmergencyRed)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        ContactAvatar(
                            name = contact?.displayName ?: "Peer",
                            avatarUri = contact?.avatarUri,
                            sizeDp = 40
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact?.displayName ?: "Encrypted Chat",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (contact?.isVerified == true) "E2EE Verified • Offline Mesh" else "E2EE Mesh",
                                style = MaterialTheme.typography.labelSmall,
                                color = SkyCyan
                            )
                        }
                        IconButton(onClick = onOpenWallpaper, modifier = Modifier.testTag("chat_wallpaper_button")) {
                            Icon(Icons.Default.Wallpaper, contentDescription = strings.wallpaperTitle)
                        }
                    }
                }
            }

            // Messages List
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.message.messageId }) { item ->
                    val isSelected = item.message.messageId in selectedIds
                    AnimatedVisibility(
                        visible = true,
                        enter = if (tokens.reducedMotion) fadeIn()
                        else fadeIn(tween(180)) + slideInVertically(initialOffsetY = { it / 4 })
                    ) {
                        MessageBubble(
                            item = item,
                            isSelected = isSelected,
                            playbackState = playbackState,
                            onTap = {
                                if (selectedIds.isNotEmpty()) {
                                    selectedIds = if (isSelected) selectedIds - item.message.messageId
                                    else selectedIds + item.message.messageId
                                } else {
                                    when (item.message.type) {
                                        MessageType.IMAGE -> item.attachment?.localPath?.let { previewImagePath = it }
                                        MessageType.VIDEO -> item.attachment?.localPath?.let { previewVideoPath = it }
                                        MessageType.DOCUMENT -> item.attachment?.let { att ->
                                            openDocumentWithChooser(context, att)
                                        }
                                        MessageType.VOICE -> item.attachment?.localPath?.let { voiceManager.togglePlayback(it) }
                                    }
                                }
                            },
                            onLongPress = {
                                selectedIds = selectedIds + item.message.messageId
                            }
                        )
                    }
                }
            }

            // Reply banner
            AnimatedVisibility(visible = replyTarget != null) {
                replyTarget?.let { target ->
                    Surface(
                        color = tokens.cardBackground,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Reply, null, tint = SkyCyan, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = target.textContent.ifBlank { target.type },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { replyTarget = null }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel reply", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            // Attachment quick bar
            AnimatedVisibility(visible = showAttachmentBar) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    cornerRadius = 18.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        AttachmentActionButton(Icons.Default.CameraAlt, "Camera") {
                            showAttachmentBar = false
                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                val file = File(File(context.cacheDir, "camera").apply { mkdirs() }, "cam_${System.currentTimeMillis()}.jpg")
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                pendingCameraUri = uri
                                cameraLauncher.launch(uri)
                            } else {
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                        AttachmentActionButton(Icons.Default.Image, "Photo") {
                            showAttachmentBar = false
                            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        AttachmentActionButton(Icons.Default.Videocam, "5s Video") {
                            showAttachmentBar = false
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        }
                        AttachmentActionButton(Icons.Default.Description, "PDF/DOCX") {
                            showAttachmentBar = false
                            docPicker.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "application/msword",
                                    "text/plain"
                                )
                            )
                        }
                    }
                }
            }

            // Emoji Picker Grid
            AnimatedVisibility(visible = showEmojiPicker) {
                EmojiPickerStrip(onSelectEmoji = { emoji -> textInput += emoji })
            }

            // Voice recording waveform bar OR normal composer
            if (recordingState.isRecording || recordingState.isPreviewReady) {
                VoiceRecorderBar(
                    state = recordingState,
                    playbackState = playbackState,
                    onStop = { voiceManager.stopRecording() },
                    onCancel = { voiceManager.cancelRecording() },
                    onPlayPreview = {
                        recordingState.filePath?.let { voiceManager.togglePlayback(it) }
                    },
                    onSend = onSendVoice
                )
            } else {
                GlassCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    cornerRadius = 26.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showEmojiPicker = !showEmojiPicker }) {
                            Icon(Icons.Default.EmojiEmotions, contentDescription = "Emoji")
                        }
                        IconButton(onClick = { showAttachmentBar = !showAttachmentBar }) {
                            Icon(Icons.Default.AttachFile, contentDescription = "Attach")
                        }
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            placeholder = { Text(strings.typeMessageHint) },
                            maxLines = 4,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.weight(1f).testTag("chat_message_input")
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        if (textInput.isBlank()) {
                            IconButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) voiceManager.startRecording()
                                    else recordAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                modifier = Modifier.testTag("voice_record_button")
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = "Record voice", tint = tokens.accentPrimary)
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    onSendText(
                                        textInput,
                                        replyTarget?.messageId,
                                        replyTarget?.textContent?.take(60)
                                    )
                                    textInput = ""
                                    replyTarget = null
                                    showEmojiPicker = false
                                },
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(tokens.accentPrimary)
                                    .testTag("chat_send_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = strings.send, tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    // Forward dialog
    forwardTargetMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { forwardTargetMsg = null },
            title = { Text(strings.forward) },
            text = {
                LazyColumn(modifier = Modifier.height(220.dp)) {
                    items(allContacts, key = { it.contactId }) { target ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onForwardMessage(msg, target.contactId)
                                    forwardTargetMsg = null
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatar(target.displayName, target.avatarUri, 36)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(target.displayName, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { forwardTargetMsg = null }) { Text("Cancel") } }
        )
    }

    // Full-screen Image Preview Dialog
    previewImagePath?.let { path ->
        Dialog(onDismissRequest = { previewImagePath = null }) {
            Surface(shape = RoundedCornerShape(20.dp), color = Color.Black) {
                Box(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                    AsyncImage(
                        model = File(path),
                        contentDescription = "Photo preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(420.dp)
                    )
                    IconButton(
                        onClick = { previewImagePath = null },
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            }
        }
    }

    // Short Video Player Dialog
    previewVideoPath?.let { path ->
        Dialog(onDismissRequest = { previewVideoPath = null }) {
            Surface(shape = RoundedCornerShape(20.dp), color = Color.Black) {
                Box(modifier = Modifier.fillMaxWidth().height(380.dp)) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoPath(path)
                                val mc = MediaController(ctx)
                                mc.setAnchorView(this)
                                setMediaController(mc)
                                start()
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    IconButton(
                        onClick = { previewVideoPath = null },
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
fun ChatWallpaperLayer(conversation: ConversationEntity?) {
    val type = conversation?.wallpaperType ?: WallpaperType.DEFAULT
    val value = conversation?.wallpaperValue ?: "aurora"
    val dim = conversation?.wallpaperDimAlpha ?: 0.25f

    Box(modifier = Modifier.fillMaxSize()) {
        when (type) {
            WallpaperType.IMAGE -> {
                AsyncImage(
                    model = File(value),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            WallpaperType.SOLID -> {
                val color = runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrDefault(NavyDeep)
                Box(modifier = Modifier.fillMaxSize().background(color))
            }
            WallpaperType.GRADIENT -> {
                val colors = when (value) {
                    "sunset_indigo" -> listOf(Color(0xFF0A142D), Color(0xFF2B1C54), Color(0xFF132E63))
                    "emerald_ocean" -> listOf(Color(0xFF041C24), Color(0xFF0B3B49), Color(0xFF091B3A))
                    "midnight_purple" -> listOf(Color(0xFF070C1E), Color(0xFF28194E), Color(0xFF0A1F44))
                    else -> listOf(NavyDeep, Color(0xFF0F2958), Color(0xFF09132B))
                }
                Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(colors)))
            }
            else -> {
                Image(
                    painter = painterResource(
                        id = if (value == "mesh_constellation") R.drawable.img_mesh_hero_bg
                        else R.drawable.img_wallpaper_aurora
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        // Readability overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = dim.coerceIn(0f, 0.75f)))
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    item: MessageWithAttachment,
    isSelected: Boolean,
    playbackState: VoicePlaybackState,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    val strings = LocalAppStrings.current
    val msg = item.message
    val att = item.attachment
    val isOutgoing = !msg.isIncoming

    val bubbleColor = when {
        isSelected -> tokens.accentSecondary.copy(alpha = 0.65f)
        msg.isEmergency -> EmergencyRed.copy(alpha = 0.86f)
        isOutgoing -> tokens.outgoingBubble
        else -> tokens.incomingBubble
    }
    val textColor = if (isOutgoing || msg.isEmergency || tokens.isDark) Color.White else MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isOutgoing) 20.dp else 6.dp,
                bottomEnd = if (isOutgoing) 6.dp else 20.dp
            ),
            color = bubbleColor,
            tonalElevation = 2.dp,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(20.dp))
                .combinedClickable(onClick = onTap, onLongClick = onLongPress)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (msg.isEmergency) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("EMERGENCY", style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
                if (!msg.replyPreview.isNullOrBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    ) {
                        Text(
                            text = msg.replyPreview,
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.85f),
                            maxLines = 2,
                            modifier = Modifier.padding(6.dp)
                        )
                    }
                }

                when (msg.type) {
                    MessageType.IMAGE -> if (att != null) {
                        AsyncImage(
                            model = File(att.localPath),
                            contentDescription = "Photo attachment",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    MessageType.VIDEO -> if (att != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Play video", tint = textColor)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Short Video (${att.durationMs / 1000}s) • Tap to play", color = textColor)
                        }
                    }
                    MessageType.VOICE -> if (att != null) {
                        val isPlayingThis = playbackState.activePath == att.localPath && playbackState.isPlaying
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isPlayingThis) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play voice",
                                tint = textColor
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = textColor.copy(alpha = 0.8f))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${(att.durationMs / 1000).coerceAtLeast(1)}s Voice Note",
                                color = textColor,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        if (playbackState.activePath == att.localPath && playbackState.durationMs > 0) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (playbackState.positionMs.toFloat() / playbackState.durationMs).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    MessageType.DOCUMENT -> if (att != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Description, contentDescription = "Document", tint = textColor)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(att.fileName, color = textColor, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${att.byteSize / 1024} KB • SHA ${att.sha256Hex.take(8)}",
                                    color = textColor.copy(alpha = 0.75f),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }

                if (msg.textContent.isNotBlank()) {
                    Text(
                        text = msg.textContent,
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    if (msg.hopCount > 0) {
                        Text(
                            text = "${msg.hopCount}h • ",
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.7f)
                        )
                    }
                    Text(
                        text = formatShortTime(msg.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.75f)
                    )
                    if (isOutgoing) {
                        Spacer(modifier = Modifier.width(4.dp))
                        val statusIcon = when (msg.status) {
                            MessageStatus.DELIVERED -> Icons.Default.DoneAll
                            MessageStatus.SENT_TO_PEER, MessageStatus.RELAYING -> Icons.Default.Check
                            MessageStatus.EXPIRED, MessageStatus.FAILED -> Icons.Default.ErrorOutline
                            else -> Icons.Default.Schedule
                        }
                        val statusTint = when (msg.status) {
                            MessageStatus.DELIVERED -> SkyCyan
                            MessageStatus.EXPIRED, MessageStatus.FAILED -> WarningAmber
                            else -> textColor.copy(alpha = 0.75f)
                        }
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = when (msg.status) {
                                MessageStatus.DELIVERED -> strings.statusDelivered
                                MessageStatus.SENT_TO_PEER -> strings.statusSentToPeer
                                MessageStatus.RELAYING -> strings.statusRelaying
                                MessageStatus.EXPIRED -> strings.statusExpired
                                MessageStatus.FAILED -> strings.statusFailed
                                else -> strings.statusQueued
                            },
                            tint = statusTint,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = SkyCyan, modifier = Modifier.size(26.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun EmojiPickerStrip(onSelectEmoji: (String) -> Unit) {
    val emojis = remember {
        listOf("😀", "😂", "❤️", "👍", "🙏", "🔥", "🎉", "📍", "⚠️", "🆘", "📶", "🔒", "✅", "👋", "📚", "🏫", "💧", "🚑")
    }
    GlassCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        cornerRadius = 18.dp
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(emojis) { e ->
                Text(
                    text = e,
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSelectEmoji(e) }
                        .padding(6.dp)
                )
            }
        }
    }
}

@Composable
private fun VoiceRecorderBar(
    state: VoiceRecordingState,
    playbackState: VoicePlaybackState,
    onStop: () -> Unit,
    onCancel: () -> Unit,
    onPlayPreview: () -> Unit,
    onSend: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    GlassCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        cornerRadius = 24.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCancel) {
                Icon(Icons.Default.Delete, contentDescription = "Cancel recording", tint = EmergencyRed)
            }
            Text(
                text = String.format("%02d:%02d", (state.elapsedMs / 1000) / 60, (state.elapsedMs / 1000) % 60),
                style = MaterialTheme.typography.labelSmall,
                color = if (state.isRecording) EmergencyRed else SkyCyan
            )
            Spacer(modifier = Modifier.width(8.dp))
            Canvas(modifier = Modifier.weight(1f).height(28.dp)) {
                val bars = state.amplitudes.ifEmpty { listOf(0.2f, 0.4f, 0.3f) }
                val step = size.width / bars.size.coerceAtLeast(1)
                bars.forEachIndexed { idx, amp ->
                    val h = (size.height * amp).coerceAtLeast(6f)
                    val x = idx * step + step / 2f
                    drawLine(
                        color = if (state.isRecording) EmergencyRed else SkyCyan,
                        start = Offset(x, size.height / 2f - h / 2f),
                        end = Offset(x, size.height / 2f + h / 2f),
                        strokeWidth = 5f,
                        cap = StrokeCap.Round
                    )
                }
            }
            if (state.isRecording) {
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop recording", tint = EmergencyRed)
                }
            } else {
                IconButton(onClick = onPlayPreview) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Preview voice"
                    )
                }
                IconButton(
                    onClick = onSend,
                    modifier = Modifier.clip(CircleShape).background(tokens.accentPrimary)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice", tint = Color.White)
                }
            }
        }
    }
}

private fun openDocumentWithChooser(context: Context, attachment: AttachmentEntity) {
    runCatching {
        val file = File(attachment.localPath)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, attachment.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, attachment.fileName))
    }
}

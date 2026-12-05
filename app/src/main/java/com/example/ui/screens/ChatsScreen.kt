package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.db.ContactEntity
import com.example.data.db.ConversationWithContact
import com.example.mesh.TransportStatus
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassStatusPill
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.EmeraldRelay
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatsScreen(
    conversations: List<ConversationWithContact>,
    archivedConversations: List<ConversationWithContact>,
    contacts: List<ContactEntity>,
    transportStatus: TransportStatus,
    relayEnabled: Boolean,
    onOpenChat: (String) -> Unit,
    onPinConversation: (String, Boolean) -> Unit,
    onArchiveConversation: (String, Boolean) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onGoToContacts: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val tokens = LocalGlassTokens.current
    var searchQuery by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var showNewChatDialog by remember { mutableStateOf(false) }

    val sourceList = if (showArchived) archivedConversations else conversations
    val filtered = remember(sourceList, searchQuery) {
        if (searchQuery.isBlank()) sourceList
        else sourceList.filter {
            it.contact.displayName.contains(searchQuery, ignoreCase = true) ||
                it.conversation.lastMessagePreview.contains(searchQuery, ignoreCase = true)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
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
                Column {
                    Text(
                        text = strings.appName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    GlassStatusPill(
                        text = if (relayEnabled && transportStatus.bleEnabled) "Mesh Ready"
                        else if (relayEnabled) "Relay Standby"
                        else "Relay OFF",
                        dotColor = if (transportStatus.bleEnabled && relayEnabled) EmeraldRelay else WarningAmber
                    )
                }

                if (archivedConversations.isNotEmpty() || showArchived) {
                    TextButton(
                        onClick = { showArchived = !showArchived },
                        modifier = Modifier.testTag("toggle_archived_button")
                    ) {
                        Icon(
                            imageVector = if (showArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (showArchived) "Active" else "${strings.archivedChats} (${archivedConversations.size})")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(strings.searchChatsHint) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().testTag("search_chats_input")
            )
            Spacer(modifier = Modifier.height(12.dp))

            if (filtered.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Default.ChatBubbleOutline,
                    title = if (showArchived) "No Archived Chats" else strings.noChatsTitle,
                    subtitle = strings.noChatsSubtitle,
                    actionLabel = strings.addContact,
                    onAction = onGoToContacts
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 110.dp)
                ) {
                    items(filtered, key = { it.conversation.conversationId }) { item ->
                        ConversationRowCard(
                            item = item,
                            onClick = { onOpenChat(item.contact.contactId) },
                            onTogglePin = { onPinConversation(item.conversation.conversationId, !item.conversation.isPinned) },
                            onToggleArchive = { onArchiveConversation(item.conversation.conversationId, !item.conversation.isArchived) },
                            onDelete = { onDeleteConversation(item.conversation.conversationId) }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showNewChatDialog = true },
            containerColor = tokens.accentPrimary,
            contentColor = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 98.dp)
                .testTag("new_chat_fab")
        ) {
            Icon(Icons.Default.AddComment, contentDescription = strings.newChat)
        }
    }

    if (showNewChatDialog) {
        AlertDialog(
            onDismissRequest = { showNewChatDialog = false },
            title = { Text(strings.newChat) },
            text = {
                if (contacts.isEmpty()) {
                    Text("No paired contacts yet. Pair via QR code or Nearby devices first.")
                } else {
                    LazyColumn(modifier = Modifier.height(260.dp)) {
                        items(contacts, key = { it.contactId }) { contact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        showNewChatDialog = false
                                        onOpenChat(contact.contactId)
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ContactAvatar(name = contact.displayName, avatarUri = contact.avatarUri)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(contact.displayName, style = MaterialTheme.typography.titleMedium)
                                    if (contact.department.isNotBlank()) {
                                        Text(
                                            contact.department,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (contacts.isEmpty()) {
                    TextButton(onClick = {
                        showNewChatDialog = false
                        onGoToContacts()
                    }) { Text(strings.addContact) }
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewChatDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun ConversationRowCard(
    item: ConversationWithContact,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    var menuExpanded by remember { mutableStateOf(false) }
    val conv = item.conversation
    val contact = item.contact

    GlassCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_item_${contact.contactId}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ContactAvatar(name = contact.displayName, avatarUri = contact.avatarUri)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = contact.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (conv.isPinned) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Default.PushPin,
                            contentDescription = "Pinned",
                            tint = tokens.accentPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = conv.lastMessagePreview.ifBlank { "No messages yet" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                if (conv.lastMessageTime > 0L) {
                    Text(
                        text = formatShortTime(conv.lastMessageTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedVisibility(visible = conv.unreadCount > 0) {
                        Badge(containerColor = tokens.accentPrimary) {
                            Text(conv.unreadCount.toString(), color = Color.White)
                        }
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Conversation options")
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text(if (conv.isPinned) "Unpin" else "Pin") },
                                leadingIcon = { Icon(Icons.Default.PushPin, null) },
                                onClick = { menuExpanded = false; onTogglePin() }
                            )
                            DropdownMenuItem(
                                text = { Text(if (conv.isArchived) "Unarchive" else "Archive") },
                                leadingIcon = { Icon(Icons.Default.Archive, null) },
                                onClick = { menuExpanded = false; onToggleArchive() }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                onClick = { menuExpanded = false; onDelete() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ContactAvatar(
    name: String,
    avatarUri: String?,
    sizeDp: Int = 46
) {
    val tokens = LocalGlassTokens.current
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    if (avatarUri != null) {
        AsyncImage(
            model = avatarUri,
            contentDescription = "$name avatar",
            modifier = Modifier.size(sizeDp.dp).clip(CircleShape)
        )
    } else {
        Surface(
            modifier = Modifier.size(sizeDp.dp),
            shape = CircleShape,
            color = tokens.accentPrimary.copy(alpha = 0.24f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = tokens.accentPrimary
                )
            }
        }
    }
}

fun formatShortTime(timestamp: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

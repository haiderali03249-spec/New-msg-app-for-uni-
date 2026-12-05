package com.example.ui.screens

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.db.ContactEntity
import com.example.data.db.MessageEntity
import com.example.data.db.MessageType
import com.example.ui.components.GlassCard
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.EmergencyRed
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.SkyCyan
import com.example.ui.theme.WarningAmber

@Composable
fun EmergencyScreen(
    contacts: List<ContactEntity>,
    emergencyMessages: List<MessageEntity>,
    optInBroadcast: Boolean,
    onToggleOptInBroadcast: (Boolean) -> Unit,
    onSendUrgentPrivate: (contactIds: List<String>, message: String) -> Unit,
    onSendBroadcast: (message: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val tokens = LocalGlassTokens.current

    var messageText by remember { mutableStateOf("") }
    var selectedContactIds by remember {
        mutableStateOf(contacts.filter { it.isEmergencyContact }.map { it.contactId }.toSet())
    }
    var showConfirmBroadcast by remember { mutableStateOf(false) }

    val templates = remember {
        listOf(
            "Need urgent medical help at my building.",
            "Trapped / power outage — need assistance.",
            "Safe and checking in via Campus Mesh.",
            "Campus security support requested nearby."
        )
    }

    val pulse = rememberInfiniteTransition(label = "sos_pulse")
    val alertColor by pulse.animateColor(
        initialValue = EmergencyRed,
        targetValue = WarningAmber,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "sos_color"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 110.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, null, tint = if (tokens.reducedMotion) EmergencyRed else alertColor)
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.emergencyTitle, style = MaterialTheme.typography.headlineMedium)
            }
        }

        // Honest Limitation Notice
        item {
            GlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = EmergencyRed) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = strings.emergencyWarning,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Receive Opted-In Nearby Broadcasts", style = MaterialTheme.typography.titleMedium)
                        Switch(checked = optInBroadcast, onCheckedChange = onToggleOptInBroadcast)
                    }
                }
            }
        }

        // Templates + Composer
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick Emergency Templates", style = MaterialTheme.typography.titleMedium)
                    templates.forEach { tpl ->
                        FilterChip(
                            selected = messageText == tpl,
                            onClick = { messageText = tpl },
                            label = { Text(tpl) }
                        )
                    }
                    OutlinedTextField(
                        value = messageText,
                        onValueChange = { messageText = it },
                        label = { Text("Urgent message & exact campus location") },
                        minLines = 2,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("emergency_message_input")
                    )

                    Text("Select Private Recipients (${selectedContactIds.size})", style = MaterialTheme.typography.titleMedium)
                    if (contacts.isEmpty()) {
                        Text(
                            "No paired contacts yet. Pair contacts to send encrypted urgent private messages.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        contacts.forEach { c ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedContactIds = if (c.contactId in selectedContactIds) {
                                            selectedContactIds - c.contactId
                                        } else {
                                            selectedContactIds + c.contactId
                                        }
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = c.contactId in selectedContactIds,
                                    onCheckedChange = { checked ->
                                        selectedContactIds = if (checked) selectedContactIds + c.contactId
                                        else selectedContactIds - c.contactId
                                    }
                                )
                                Text(c.displayName, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }

                    Button(
                        onClick = {
                            onSendUrgentPrivate(selectedContactIds.toList(), messageText)
                            messageText = ""
                        },
                        enabled = messageText.isNotBlank() && selectedContactIds.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accentPrimary),
                        modifier = Modifier.fillMaxWidth().testTag("emergency_private_button")
                    ) {
                        Icon(Icons.Default.Lock, null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.sendUrgentPrivate, color = Color.White)
                    }

                    OutlinedButton(
                        onClick = { showConfirmBroadcast = true },
                        enabled = messageText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("emergency_broadcast_button")
                    ) {
                        Icon(Icons.Default.Campaign, null, tint = EmergencyRed)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.broadcastNearby, color = EmergencyRed)
                    }
                }
            }
        }

        if (emergencyMessages.isNotEmpty()) {
            item {
                Text("Emergency History & Status", style = MaterialTheme.typography.titleMedium)
            }
            items(emergencyMessages, key = { it.messageId }) { msg ->
                val isBroadcast = msg.type == MessageType.EMERGENCY_BROADCAST
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlightBorder = if (isBroadcast) EmergencyRed else SkyCyan
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = if (isBroadcast) "NEARBY BROADCAST • ${msg.status}" else "PRIVATE SOS • ${msg.status}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isBroadcast) EmergencyRed else SkyCyan
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(msg.textContent, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "${formatShortTime(msg.timestamp)} • Hops: ${msg.hopCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = WarningAmber
                        )
                    }
                }
            }
        }
    }

    if (showConfirmBroadcast) {
        AlertDialog(
            onDismissRequest = { showConfirmBroadcast = false },
            title = { Text(strings.confirmBroadcastTitle) },
            text = { Text(strings.confirmBroadcastBody) },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmBroadcast = false
                        onSendBroadcast(messageText)
                        messageText = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmergencyRed)
                ) { Text("Broadcast Now", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmBroadcast = false }) { Text("Cancel") }
            }
        )
    }
}

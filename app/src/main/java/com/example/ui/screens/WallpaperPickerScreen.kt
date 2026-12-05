package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.db.ConversationEntity
import com.example.data.db.WallpaperType
import com.example.ui.components.GlassCard
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalGlassTokens

@Composable
fun WallpaperPickerScreen(
    conversation: ConversationEntity?,
    onBack: () -> Unit,
    onApplyWallpaper: (type: String, value: String, dimAlpha: Float) -> Unit,
    onApplyGalleryUri: (Uri, Float) -> Unit
) {
    val strings = LocalAppStrings.current
    val tokens = LocalGlassTokens.current

    var selectedType by remember(conversation) { mutableStateOf(conversation?.wallpaperType ?: WallpaperType.DEFAULT) }
    var selectedValue by remember(conversation) { mutableStateOf(conversation?.wallpaperValue ?: "aurora") }
    var dimAlpha by remember(conversation) { mutableFloatStateOf(conversation?.wallpaperDimAlpha ?: 0.25f) }

    val previewConv = ConversationEntity(
        conversationId = conversation?.conversationId ?: "",
        contactId = conversation?.contactId ?: "",
        wallpaperType = selectedType,
        wallpaperValue = selectedValue,
        wallpaperDimAlpha = dimAlpha
    )

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onApplyGalleryUri(uri, dimAlpha)
            onBack()
        }
    }

    val solidSwatches = listOf("#060E1F", "#0C1E3E", "#1A1438", "#07272B", "#161B26", "#232D4B")
    val gradientPresets = listOf(
        "aurora_blue" to listOf(Color(0xFF060E1F), Color(0xFF0F2958)),
        "sunset_indigo" to listOf(Color(0xFF0A142D), Color(0xFF2B1C54)),
        "emerald_ocean" to listOf(Color(0xFF041C24), Color(0xFF0B3B49)),
        "midnight_purple" to listOf(Color(0xFF070C1E), Color(0xFF28194E))
    )

    Box(modifier = Modifier.fillMaxSize()) {
        ChatWallpaperLayer(conversation = previewConv)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text(strings.wallpaperTitle, style = MaterialTheme.typography.headlineMedium, color = Color.White)
            }

            // Live chat bubble preview
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Live Readability Preview", style = MaterialTheme.typography.labelMedium)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.incomingBubble,
                        modifier = Modifier.align(Alignment.Start)
                    ) {
                        Text(
                            "Hey, are you in Engineering Hall B?",
                            color = if (tokens.isDark) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.outgoingBubble,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(
                            "Yes! Relayed via mesh in 2 hops.",
                            color = Color.White,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Built-in Art
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Built-in Liquid Glass Art", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("aurora" to "Aurora Glass", "mesh_constellation" to "Mesh Nodes").forEach { (id, label) ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selectedType == WallpaperType.DEFAULT && selectedValue == id)
                                    tokens.accentPrimary.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.08f),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        selectedType = WallpaperType.DEFAULT
                                        selectedValue = id
                                    }
                            ) {
                                Text(label, modifier = Modifier.padding(14.dp))
                            }
                        }
                    }
                }
            }

            // Gradients & Solid Colors
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Gradients", style = MaterialTheme.typography.titleMedium)
                    LazyRow(
                        contentPadding = PaddingValues(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(gradientPresets) { (id, cols) ->
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Brush.verticalGradient(cols))
                                    .border(
                                        width = if (selectedType == WallpaperType.GRADIENT && selectedValue == id) 3.dp else 1.dp,
                                        color = if (selectedType == WallpaperType.GRADIENT && selectedValue == id) Color.White else Color.White.copy(alpha = 0.25f),
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable {
                                        selectedType = WallpaperType.GRADIENT
                                        selectedValue = id
                                    }
                            )
                        }
                    }
                    Text("Solid Colors", style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(solidSwatches) { hex ->
                            val c = Color(android.graphics.Color.parseColor(hex))
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(
                                        width = if (selectedType == WallpaperType.SOLID && selectedValue == hex) 3.dp else 1.dp,
                                        color = Color.White,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        selectedType = WallpaperType.SOLID
                                        selectedValue = hex
                                    }
                            )
                        }
                    }
                }
            }

            // Readability Overlay & Gallery
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Readability Overlay (${(dimAlpha * 100).toInt()}%)", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = dimAlpha,
                        onValueChange = { dimAlpha = it },
                        valueRange = 0f..0.75f
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                galleryPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Image, null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Gallery Photo")
                        }
                        OutlinedButton(
                            onClick = {
                                selectedType = WallpaperType.DEFAULT
                                selectedValue = "aurora"
                                dimAlpha = 0.25f
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Refresh, null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reset")
                        }
                    }
                }
            }

            Button(
                onClick = {
                    onApplyWallpaper(selectedType, selectedValue, dimAlpha)
                    onBack()
                },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text("Save Wallpaper For This Chat Only")
            }
        }
    }
}

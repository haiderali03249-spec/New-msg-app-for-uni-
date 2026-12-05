package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.NavyDeep
import com.example.ui.theme.SkyCyan
import com.example.ui.theme.SubtlePurple

@Composable
fun LiquidGlassBackground(
    modifier: Modifier = Modifier,
    showHeroTexture: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalGlassTokens.current
    val bgBrush = if (tokens.isDark) {
        Brush.verticalGradient(
            colors = listOf(
                NavyDeep,
                Color(0xFF0A1936),
                Color(0xFF071127)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFF2F6FF),
                Color(0xFFE4EDFF),
                Color(0xFFEDF2FF)
            )
        )
    }

    Box(modifier = modifier.fillMaxSize().background(bgBrush)) {
        if (showHeroTexture && tokens.isDark) {
            Image(
                painter = painterResource(id = R.drawable.img_mesh_hero_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.32f)
            )
        }
        // Subtle ambient radial glow
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        tokens.accentPrimary.copy(alpha = if (tokens.isDark) 0.18f else 0.10f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.15f, size.height * 0.12f),
                    radius = size.width * 0.7f
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        tokens.accentSecondary.copy(alpha = if (tokens.isDark) 0.14f else 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.72f),
                    radius = size.width * 0.65f
                )
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    onClick: (() -> Unit)? = null,
    highlightBorder: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalGlassTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !tokens.reducedMotion) 0.985f else 1f,
        animationSpec = spring(stiffness = 600f),
        label = "glass_press"
    )
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            (highlightBorder ?: tokens.cardBorder),
            (highlightBorder ?: tokens.cardBorder).copy(alpha = 0.25f)
        )
    )

    Surface(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = androidx.compose.material3.ripple(),
                        onClick = onClick
                    )
                } else Modifier
            ),
        shape = shape,
        color = tokens.cardBackground,
        border = BorderStroke(1.dp, borderBrush),
        tonalElevation = 2.dp
    ) {
        Box(content = content)
    }
}

@Composable
fun AnimatedMeshLogo(
    modifier: Modifier = Modifier,
    sizeDp: Dp = 92.dp
) {
    val tokens = LocalGlassTokens.current
    val infinite = rememberInfiniteTransition(label = "mesh_logo")
    val pulse by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logo_pulse"
    )
    val actualPulse = if (tokens.reducedMotion) 1f else pulse

    Box(modifier = modifier.size(sizeDp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        SkyCyan.copy(alpha = 0.35f),
                        SubtlePurple.copy(alpha = 0.14f),
                        Color.Transparent
                    )
                ),
                radius = r * actualPulse
            )
            drawCircle(
                color = ElectricBlue.copy(alpha = 0.45f),
                radius = r * 0.78f,
                style = Stroke(width = 2.5f)
            )
            // Mesh triangle links
            val top = Offset(center.x, center.y - r * 0.44f)
            val left = Offset(center.x - r * 0.40f, center.y + r * 0.28f)
            val right = Offset(center.x + r * 0.40f, center.y + r * 0.28f)
            drawLine(SkyCyan, top, left, strokeWidth = 4f, cap = StrokeCap.Round)
            drawLine(SubtlePurple, top, right, strokeWidth = 4f, cap = StrokeCap.Round)
            drawLine(ElectricBlue, left, right, strokeWidth = 4f, cap = StrokeCap.Round)
            listOf(top, left, right).forEach { pt ->
                drawCircle(Color.White, radius = 9f, center = pt)
                drawCircle(SkyCyan, radius = 5f, center = pt)
            }
        }
    }
}

@Composable
fun NearbyScanningRadar(
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    val infinite = rememberInfiniteTransition(label = "radar")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_ring"
    )

    Canvas(modifier = modifier.size(96.dp)) {
        val maxR = size.minDimension / 2f
        if (isScanning && !tokens.reducedMotion) {
            val r1 = maxR * phase
            val r2 = maxR * ((phase + 0.5f) % 1f)
            drawCircle(
                color = SkyCyan.copy(alpha = (1f - phase) * 0.65f),
                radius = r1,
                style = Stroke(width = 3f)
            )
            drawCircle(
                color = SubtlePurple.copy(alpha = (1f - ((phase + 0.5f) % 1f)) * 0.5f),
                radius = r2,
                style = Stroke(width = 2.5f)
            )
        }
        drawCircle(
            color = if (isScanning) SkyCyan else Color.Gray.copy(alpha = 0.4f),
            radius = 12f
        )
    }
}

data class BottomNavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int = 0
)

@Composable
fun GlassBottomNavBar(
    destinations: List<BottomNavDestination>,
    currentRoute: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = tokens.cardBackground,
            border = BorderStroke(1.dp, tokens.cardBorder),
            tonalElevation = 6.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEach { dest ->
                    val selected = currentRoute == dest.route
                    val tint by animateColorAsState(
                        targetValue = if (selected) tokens.accentPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        label = "nav_tint"
                    )
                    val bgColor by animateColorAsState(
                        targetValue = if (selected) tokens.accentPrimary.copy(alpha = 0.18f) else Color.Transparent,
                        label = "nav_pill"
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(bgColor)
                            .clickable { onSelect(dest.route) }
                            .padding(vertical = 6.dp)
                            .testTag("nav_${dest.route}")
                    ) {
                        BadgedBox(
                            badge = {
                                if (dest.badgeCount > 0) {
                                    Badge(containerColor = tokens.accentPrimary) {
                                        Text(
                                            text = if (dest.badgeCount > 99) "99+" else dest.badgeCount.toString(),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                contentDescription = dest.label,
                                tint = tint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = dest.label,
                            color = tint,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GlassStatusPill(
    text: String,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tokens.cardBackground,
        border = BorderStroke(1.dp, tokens.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    AnimatedVisibility(
        visible = true,
        enter = if (tokens.reducedMotion) fadeIn() else fadeIn() + scaleIn(initialScale = 0.94f)
    ) {
        GlassCard(modifier = modifier.fillMaxWidth().padding(20.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(tokens.accentPrimary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tokens.accentPrimary,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (actionLabel != null && onAction != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.accentPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onAction)
                    ) {
                        Text(
                            text = actionLabel,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

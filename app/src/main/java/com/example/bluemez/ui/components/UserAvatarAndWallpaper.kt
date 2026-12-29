package com.example.bluemez.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.bluemez.data.ChatWallpaperConfig
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import java.io.File
import kotlin.math.roundToInt

/**
 * Strips any optional `?v=...` cache-busting query suffix from a locally stored avatar path.
 */
fun cleanLocalImagePath(rawPath: String?): String? =
    rawPath?.substringBefore('?')?.takeIf { it.isNotBlank() }

/**
 * Reusable circular avatar inside BlueMez's signature animated LED ring.
 * Safely displays local profile pictures with cache-busting and gracefully falls back to initials.
 */
@Composable
fun UserAvatar(
    avatarPath: String?,
    fallbackText: String,
    modifier: Modifier = Modifier,
    updatedAt: Long = 0L,
    size: Dp = 48.dp,
    ringWidth: Dp = 1.8.dp,
    ringColor: Color = CyanAccent,
    secondaryAccent: Color = ElectricBlue,
    isActive: Boolean = false,
    showSoftGlow: Boolean = isActive,
    onClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val cleanPath = remember(avatarPath) { cleanLocalImagePath(avatarPath) }
    val fileExists = remember(cleanPath, updatedAt, avatarPath) {
        cleanPath != null && runCatching { File(cleanPath).exists() }.getOrDefault(false)
    }
    val cacheKey = remember(avatarPath, updatedAt) {
        if (avatarPath.isNullOrBlank()) null else "$avatarPath#$updatedAt"
    }

    CircularLedRing(
        modifier = modifier,
        size = size,
        ringWidth = ringWidth,
        accentColor = ringColor,
        secondaryAccent = secondaryAccent,
        isActive = isActive,
        showSoftGlow = showSoftGlow,
        coreColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = onClick
    ) {
        val innerSize = (size - ringWidth * 4.5f).coerceAtLeast(16.dp)
        if (fileExists && cleanPath != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(cleanPath))
                    .memoryCacheKey(cacheKey)
                    .diskCacheKey(cacheKey)
                    .crossfade(true)
                    .build(),
                contentDescription = fallbackText,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(innerSize)
                    .clip(CircleShape)
            )
        } else {
            Text(
                text = fallbackText.take(2).uppercase(),
                style = when {
                    size >= 84.dp -> MaterialTheme.typography.headlineSmall
                    size >= 52.dp -> MaterialTheme.typography.titleSmall
                    else -> MaterialTheme.typography.labelLarge
                },
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

data class WallpaperPreset(
    val id: String,
    val label: String,
    val colors: List<Color>
)

val BlueMezWallpaperPresets: List<WallpaperPreset> = listOf(
    WallpaperPreset(
        id = "obsidian",
        label = "Obsidian",
        colors = listOf(Color(0xFF060B14), Color(0xFF08101E), Color(0xFF05080F))
    ),
    WallpaperPreset(
        id = "ocean_cyan",
        label = "Ocean Cyan",
        colors = listOf(Color(0xFF041421), Color(0xFF062C3D), Color(0xFF050F1A))
    ),
    WallpaperPreset(
        id = "midnight_aurora",
        label = "Aurora",
        colors = listOf(Color(0xFF090E24), Color(0xFF102447), Color(0xFF07232E))
    ),
    WallpaperPreset(
        id = "emerald_pulse",
        label = "Emerald",
        colors = listOf(Color(0xFF041512), Color(0xFF072B23), Color(0xFF051117))
    ),
    WallpaperPreset(
        id = "crimson_nebula",
        label = "Nebula",
        colors = listOf(Color(0xFF1A0914), Color(0xFF2B1026), Color(0xFF0A0D1A))
    ),
    WallpaperPreset(
        id = "minimal_slate",
        label = "Slate",
        colors = listOf(Color(0xFF111827), Color(0xFF1F2937), Color(0xFF0F172A))
    )
)

fun findWallpaperPreset(presetId: String): WallpaperPreset =
    BlueMezWallpaperPresets.firstOrNull { it.id == presetId } ?: BlueMezWallpaperPresets.first()

/**
 * Background layer for an individual chat conversation.
 * Renders either a local photo with adjustable readability scrim or a curated gradient preset.
 */
@Composable
fun ChatWallpaperLayer(
    config: ChatWallpaperConfig,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val customPath = remember(config.customImagePath) { cleanLocalImagePath(config.customImagePath) }
    val hasCustomPhoto = remember(customPath) {
        customPath != null && runCatching { File(customPath).exists() }.getOrDefault(false)
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (hasCustomPhoto && customPath != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(customPath))
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = config.dimAlpha.coerceIn(0.15f, 0.85f)))
            )
        } else {
            val preset = findWallpaperPreset(config.presetId)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(colors = preset.colors))
            )
        }
    }
}

@Composable
fun ChatWallpaperPickerDialog(
    currentConfig: ChatWallpaperConfig,
    onSelectPreset: (String) -> Unit,
    onPickCustomPhoto: () -> Unit,
    onDimChanged: (Float) -> Unit,
    onResetDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    val hasCustomPhoto = !currentConfig.customImagePath.isNullOrBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text("Chat Wallpaper", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Choose a theme preset or pick a local photo stored only on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(156.dp)
                ) {
                    items(BlueMezWallpaperPresets, key = { it.id }) { preset ->
                        val isSelected = !hasCustomPhoto && currentConfig.presetId == preset.id
                        Box(
                            modifier = Modifier
                                .height(68.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(preset.colors))
                                .border(
                                    width = if (isSelected) 2.2.dp else 1.dp,
                                    color = if (isSelected) CyanAccent else Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .clickable { onSelectPreset(preset.id) }
                                .testTag("wallpaper_preset_${preset.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (isSelected) {
                                    Surface(shape = CircleShape, color = CyanAccent.copy(alpha = 0.25f)) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = CyanAccent,
                                            modifier = Modifier
                                                .padding(3.dp)
                                                .size(14.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onPickCustomPhoto,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("pick_wallpaper_photo_button")
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (hasCustomPhoto) "Change Local Photo" else "Pick Photo from Device")
                }

                if (hasCustomPhoto) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Dim Overlay", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = "${(currentConfig.dimAlpha * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = CyanAccent
                            )
                        }
                        Slider(
                            value = currentConfig.dimAlpha,
                            onValueChange = onDimChanged,
                            valueRange = 0.15f..0.85f,
                            colors = SliderDefaults.colors(
                                thumbColor = CyanAccent,
                                activeTrackColor = CyanAccent
                            )
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onResetDefault) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset")
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, shape = CircleShape) {
                Text("Done")
            }
        }
    )
}

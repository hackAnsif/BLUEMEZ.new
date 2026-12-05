package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val BlueMezDarkColorScheme = darkColorScheme(
    primary = ElectricBlueBright,
    onPrimary = Color.White,
    primaryContainer = ElectricBlueContainer,
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = CyanAccent,
    onSecondary = MidnightNavy,
    secondaryContainer = CyanContainer,
    onSecondaryContainer = CyanSoft,
    tertiary = VerifiedEmerald,
    onTertiary = MidnightNavy,
    background = MidnightNavy,
    onBackground = Color(0xFFEAF1FF),
    surface = DeepNavy,
    onSurface = Color(0xFFEAF1FF),
    surfaceVariant = NavySurface,
    onSurfaceVariant = Color(0xFFA9BDD9),
    surfaceContainerLow = DeepNavy,
    surfaceContainer = NavySurface,
    surfaceContainerHigh = NavySurfaceElevated,
    outline = NavyOutline,
    error = AlertCoral,
    onError = Color.White
)

private val BlueMezLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E6FF),
    onPrimaryContainer = Color(0xFF062559),
    secondary = LightSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFF6FF),
    onSecondaryContainer = Color(0xFF003744),
    tertiary = Color(0xFF008A48),
    onTertiary = Color.White,
    background = LightCanvas,
    onBackground = LightNavyInk,
    surface = LightSurface,
    onSurface = LightNavyInk,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightSlateInk,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = Color(0xFFD9E6F7),
    outline = LightOutline,
    error = Color(0xFFD32F2F),
    onError = Color.White
)

val BlueMezShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

enum class ThemePreference {
    SYSTEM, DARK, LIGHT
}

@Composable
fun BlueMezTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> BlueMezDarkColorScheme
        else -> BlueMezLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = BlueMezShapes,
        content = content
    )
}

package com.ishar.kuma

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Kuma identity: deep navy surfaces with one restrained blue accent. */
object KumaColors {
    val Navy = Color(0xFF071321)
    val Surface = Color(0xFF0E1D2E)
    val Panel = Color(0xFF15283A)
    val PanelHigh = Color(0xFF1B3246)
    val Selected = Color(0xFF17394D)
    val Accent = Color(0xFF1F9FDA)
    val AccentTint = Color(0x331F9FDA)
    val White = Color(0xFFF4FAF9)
    val Muted = Color(0xFFA6B8C5)
    val Danger = Color(0xFFFF8890)
    val Outline = Color(0xFF34505E)
    val Thumbnail = Color(0xFF0A1B2B)
}

private val KumaScheme = darkColorScheme(
    primary = KumaColors.Accent,
    onPrimary = KumaColors.Navy,
    primaryContainer = KumaColors.Selected,
    onPrimaryContainer = KumaColors.White,
    secondary = KumaColors.Accent,
    onSecondary = KumaColors.Navy,
    secondaryContainer = KumaColors.Selected,
    onSecondaryContainer = KumaColors.White,
    tertiary = KumaColors.Accent,
    onTertiary = KumaColors.Navy,
    tertiaryContainer = KumaColors.Selected,
    onTertiaryContainer = KumaColors.White,
    inversePrimary = KumaColors.Accent,
    inverseSurface = KumaColors.White,
    inverseOnSurface = KumaColors.Navy,
    surfaceTint = KumaColors.Accent,
    errorContainer = Color(0xFF4A1F25),
    onErrorContainer = KumaColors.Danger,
    surfaceDim = KumaColors.Navy,
    surfaceBright = KumaColors.PanelHigh,
    background = KumaColors.Navy,
    onBackground = KumaColors.White,
    surface = KumaColors.Navy,
    onSurface = KumaColors.White,
    surfaceVariant = KumaColors.Panel,
    onSurfaceVariant = KumaColors.Muted,
    surfaceContainer = KumaColors.Surface,
    surfaceContainerHigh = KumaColors.Panel,
    surfaceContainerHighest = KumaColors.PanelHigh,
    surfaceContainerLow = KumaColors.Surface,
    surfaceContainerLowest = KumaColors.Navy,
    error = KumaColors.Danger,
    onError = KumaColors.Navy,
    outline = KumaColors.Outline,
    outlineVariant = KumaColors.Outline,
    scrim = Color(0xCC000000),
)

private val KumaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Kuma is a dark-only product; the theme ignores the system setting on purpose. */
@Composable
fun KumaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = KumaScheme, shapes = KumaShapes, content = content)
}

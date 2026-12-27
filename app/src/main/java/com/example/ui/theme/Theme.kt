package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val PulseLinkDarkColorScheme = darkColorScheme(
    primary = CrimsonRedDark,
    onPrimary = OnCrimsonRedDark,
    primaryContainer = CrimsonContainerDark,
    onPrimaryContainer = OnCrimsonContainerDark,
    secondary = MetallicGoldDark,
    onSecondary = OnMetallicGoldDark,
    secondaryContainer = GoldContainerDark,
    onSecondaryContainer = OnGoldContainerDark,
    tertiary = EmberGoldDark,
    onTertiary = OnEmberGoldDark,
    tertiaryContainer = EmberContainerDark,
    onTertiaryContainer = OnEmberContainerDark,
    background = BgObsidian,
    onBackground = OnSurfaceObsidian,
    surface = SurfaceObsidian,
    onSurface = OnSurfaceObsidian,
    surfaceVariant = SurfaceContainerHighObsidian,
    onSurfaceVariant = OnSurfaceVariantObsidian,
    surfaceContainerLowest = BgObsidian,
    surfaceContainerLow = SurfaceContainerLowObsidian,
    surfaceContainer = SurfaceContainerObsidian,
    surfaceContainerHigh = SurfaceContainerHighObsidian,
    surfaceContainerHighest = SurfaceContainerHighestObsidian,
    outline = OutlineObsidian,
    outlineVariant = OutlineVariantObsidian,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

private val PulseLinkLightColorScheme = lightColorScheme(
    primary = CrimsonRedLight,
    onPrimary = OnCrimsonRedLight,
    primaryContainer = CrimsonContainerLight,
    onPrimaryContainer = OnCrimsonContainerLight,
    secondary = MetallicGoldLight,
    onSecondary = OnMetallicGoldLight,
    secondaryContainer = GoldContainerLight,
    onSecondaryContainer = OnGoldContainerLight,
    tertiary = EmberGoldLight,
    onTertiary = OnEmberGoldLight,
    tertiaryContainer = EmberContainerLight,
    onTertiaryContainer = OnEmberContainerLight,
    background = BgLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceContainerHighLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    surfaceContainerLowest = SurfaceLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    surfaceContainerHighest = SurfaceContainerHighestLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

private val PulseLinkShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
}

@Composable
fun PulseLinkTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    // Default to Dark Obsidian so the Red, Gold & Black aesthetic shines immediately
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> true
    }

    MaterialTheme(
        colorScheme = if (useDark) PulseLinkDarkColorScheme else PulseLinkLightColorScheme,
        typography = Typography,
        shapes = PulseLinkShapes,
        content = content,
    )
}

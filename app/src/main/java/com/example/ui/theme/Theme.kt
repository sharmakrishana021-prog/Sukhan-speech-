package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SukhanDarkColorScheme = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = ChampagneGoldDeep,
    primaryContainer = ChampagneContainer,
    onPrimaryContainer = ChampagneOnContainer,
    secondary = SageMist,
    onSecondary = SageDeep,
    secondaryContainer = SageContainer,
    onSecondaryContainer = SageOnContainer,
    tertiary = TwilightRose,
    onTertiary = TwilightRoseDeep,
    background = CharcoalBackground,
    onBackground = IvoryText,
    surface = CharcoalSurface,
    onSurface = IvoryText,
    surfaceVariant = CharcoalSurfaceContainer,
    onSurfaceVariant = SlateAshText,
    surfaceContainerLowest = CharcoalBackground,
    surfaceContainerLow = CharcoalSurfaceLow,
    surfaceContainer = CharcoalSurfaceContainer,
    surfaceContainerHigh = CharcoalSurfaceHigh,
    surfaceContainerHighest = CharcoalSurfaceHighest,
    outline = CharcoalOutline,
    outlineVariant = CharcoalOutlineSubtle,
    error = SoftCrimson,
    onError = SoftCrimsonDeep
)

private val SukhanLightColorScheme = lightColorScheme(
    primary = BurnishedGold,
    onPrimary = BurnishedGoldOn,
    primaryContainer = BurnishedContainer,
    onPrimaryContainer = BurnishedOnContainer,
    secondary = ForestSage,
    onSecondary = BurnishedGoldOn,
    secondaryContainer = ForestSageContainer,
    onSecondaryContainer = ForestSageOnContainer,
    tertiary = TwilightRoseDeep,
    onTertiary = BurnishedGoldOn,
    background = ParchmentBackground,
    onBackground = InkText,
    surface = ParchmentSurface,
    onSurface = InkText,
    surfaceVariant = ParchmentSurfaceContainer,
    onSurfaceVariant = WarmGrayText,
    surfaceContainerLowest = ParchmentBackground,
    surfaceContainerLow = ParchmentSurfaceLow,
    surfaceContainer = ParchmentSurfaceContainer,
    surfaceContainerHigh = ParchmentSurfaceHigh,
    surfaceContainerHighest = ParchmentSurfaceHighest,
    outline = ParchmentOutline,
    outlineVariant = ParchmentOutlineSubtle,
    error = TerracottaError,
    onError = BurnishedGoldOn
)

val SukhanShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun SukhanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SukhanDarkColorScheme else SukhanLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SukhanTypography,
        shapes = SukhanShapes,
        content = content
    )
}

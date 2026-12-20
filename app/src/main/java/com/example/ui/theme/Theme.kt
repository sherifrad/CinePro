package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val CineReelDarkColorScheme = darkColorScheme(
    primary = CinemaAmber,
    onPrimary = OnCinemaAmber,
    primaryContainer = CinemaAmberContainer,
    onPrimaryContainer = CinemaAmber,
    secondary = OpticalCyan,
    onSecondary = OnOpticalCyan,
    secondaryContainer = OpticalCyanContainer,
    onSecondaryContainer = OpticalCyan,
    tertiary = SafeGreen,
    onTertiary = OpticalBlack,
    background = OpticalBlack,
    onBackground = ChalkWhite,
    surface = DarkroomSlate,
    onSurface = ChalkWhite,
    surfaceVariant = GunmetalSurface,
    onSurfaceVariant = CoolTitanium,
    surfaceContainerLowest = OpticalBlack,
    surfaceContainerLow = DarkroomSlate,
    surfaceContainer = GunmetalSurface,
    surfaceContainerHigh = ElevatedGraphite,
    surfaceContainerHighest = HairlineOptical,
    outline = HairlineOptical,
    outlineVariant = MutedSlate,
    error = TallyCrimson,
    onError = ChalkWhite,
    errorContainer = TallyCrimsonContainer,
    onErrorContainer = TallyCrimson
)

val CineReelShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CineReelProTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CineReelDarkColorScheme,
        typography = CineReelTypography,
        shapes = CineReelShapes,
        content = content
    )
}

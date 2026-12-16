package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val TelegriveDarkColorScheme = darkColorScheme(
    primary = SoftPurplePrimary,
    onPrimary = ObsidianBlack,
    primaryContainer = DeepPurpleContainer,
    onPrimaryContainer = PureWhiteText,
    secondary = VioletSecondary,
    onSecondary = PureWhiteText,
    secondaryContainer = ElevatedVioletSurface,
    onSecondaryContainer = LavenderTertiary,
    tertiary = LavenderTertiary,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = PureWhiteText,
    surface = VoidSurface,
    onSurface = PureWhiteText,
    surfaceVariant = DarkVioletSurface,
    onSurfaceVariant = MutedLavenderText,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = VoidSurface,
    surfaceContainer = DarkVioletSurface,
    surfaceContainerHigh = ElevatedVioletSurface,
    outline = GlassBorderDark,
    outlineVariant = SubtleDividerDark,
    error = StatusCoral,
    onError = ObsidianBlack,
)

private val TelegriveLightColorScheme = lightColorScheme(
    primary = DeepVioletPrimary,
    onPrimary = Color.White,
    primaryContainer = LightElevatedSurface,
    onPrimaryContainer = DeepVioletText,
    secondary = VioletSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E2FF),
    onSecondaryContainer = DeepVioletText,
    tertiary = SoftPurplePrimary,
    onTertiary = DeepVioletText,
    background = AlabasterLavender,
    onBackground = DeepVioletText,
    surface = LightCardSurface,
    onSurface = DeepVioletText,
    surfaceVariant = LightElevatedSurface,
    onSurfaceVariant = MutedSlateText,
    surfaceContainerLowest = AlabasterLavender,
    surfaceContainerLow = Color(0xFFFAF9FE),
    surfaceContainer = LightCardSurface,
    surfaceContainerHigh = LightElevatedSurface,
    outline = Color(0x225E3AE2),
    outlineVariant = Color(0x14151223),
    error = Color(0xFFDC2626),
    onError = Color.White,
)

val TelegriveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun TelegriveTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) TelegriveDarkColorScheme else TelegriveLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = TelegriveTypography,
        shapes = TelegriveShapes,
        content = content
    )
}

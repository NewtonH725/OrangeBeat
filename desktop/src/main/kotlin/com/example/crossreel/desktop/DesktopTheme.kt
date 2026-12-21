package com.example.crossreel.desktop

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.crossreel.StudioPalette

val AppBackground = Color(StudioPalette.APP_BACKGROUND)
val SurfaceBase = Color(StudioPalette.SURFACE_BASE)
val SurfaceDim = Color(StudioPalette.SURFACE_DIM)
val SurfaceContainerLowest = Color(StudioPalette.SURFACE_CONTAINER_LOWEST)
val SurfaceContainerLow = Color(StudioPalette.SURFACE_CONTAINER_LOW)
val SurfaceContainer = Color(StudioPalette.SURFACE_CONTAINER)
val SurfaceContainerHigh = Color(StudioPalette.SURFACE_CONTAINER_HIGH)
val SurfaceContainerHighest = Color(StudioPalette.SURFACE_CONTAINER_HIGHEST)

val FlameOrange = Color(StudioPalette.FLAME_ORANGE)
val PrimaryContainerColor = Color(StudioPalette.PRIMARY_CONTAINER)
val OnPrimaryContainerColor = Color(StudioPalette.ON_PRIMARY_CONTAINER)

val WarmAmber = Color(StudioPalette.WARM_AMBER)
val SecondaryContainerColor = Color(StudioPalette.SECONDARY_CONTAINER)
val OnSecondaryContainerColor = Color(StudioPalette.ON_SECONDARY_CONTAINER)

val TertiaryCoral = Color(StudioPalette.TERTIARY_CORAL)
val OutlineColor = Color(StudioPalette.OUTLINE)
val OutlineVariantColor = Color(StudioPalette.OUTLINE_VARIANT)

val TextPrimary = Color(StudioPalette.TEXT_PRIMARY)
val TextSecondary = Color(StudioPalette.TEXT_SECONDARY)
val TextMuted = Color(StudioPalette.TEXT_MUTED)

private val ExpressiveDarkColorScheme = darkColorScheme(
    primary = FlameOrange,
    onPrimary = Color.White,
    primaryContainer = PrimaryContainerColor,
    onPrimaryContainer = OnPrimaryContainerColor,
    secondary = WarmAmber,
    onSecondary = Color(0xFF452B00),
    secondaryContainer = SecondaryContainerColor,
    onSecondaryContainer = OnSecondaryContainerColor,
    tertiary = TertiaryCoral,
    onTertiary = Color.White,
    background = AppBackground,
    onBackground = TextPrimary,
    surface = SurfaceBase,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceContainer,
    onSurfaceVariant = TextSecondary,
    surfaceDim = SurfaceDim,
    surfaceContainerLowest = SurfaceContainerLowest,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainer = SurfaceContainer,
    surfaceContainerHigh = SurfaceContainerHigh,
    surfaceContainerHighest = SurfaceContainerHighest,
    outline = OutlineColor,
    outlineVariant = OutlineVariantColor
)

val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

val DesktopTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Black, fontSize = 32.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 18.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 0.5.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 0.5.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, letterSpacing = 0.5.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 10.sp, letterSpacing = 0.4.sp)
)

val TabularNumberStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum"
)

@Composable
fun OrangeBeatDesktopTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ExpressiveDarkColorScheme,
        typography = DesktopTypography,
        shapes = ExpressiveShapes,
        content = content
    )
}

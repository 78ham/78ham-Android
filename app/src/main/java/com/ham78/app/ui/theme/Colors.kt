package com.ham78.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// 沿用启动图标的粉紫蓝色带，正文和交互色加深，确保浅底上的对比度。
val Background = Color(0xFFFDFAFF)
val Surface = Color.White
val SurfaceCard = Color(0xFFF5EFFB)
val SurfaceElevated = Color(0xFFF0E5FA)
val TextPrimary = Color(0xFF281832)
val TextSecondary = Color(0xFF695676)
val TextOnPrimary = Color.White
val Divider = Color(0xFFE5D8EF)
val BrandPurple = Color(0xFF71229A)
val BrandViolet = Color(0xFF903FC2)
val BrandBlue = Color(0xFF3855AB)
val BrandCyan = Color(0xFF006B74)
val Connected = Color(0xFF007956)
val Connecting = Color(0xFF8C5005)
val Error = Color(0xFFB42445)
val PttTransmitting = Color(0xFFBB1949)

val TalkGradient = Brush.verticalGradient(
    listOf(Color(0xFFBD50D8), Color(0xFF9637C2), Color(0xFF742CAD))
)
val MessageGradient = Brush.horizontalGradient(listOf(Color(0xFF7F30BD), Color(0xFF9838BE)))
val TransmitGradient = Brush.horizontalGradient(listOf(PttTransmitting, Color(0xFFD03034)))

private val RadioPalette = lightColorScheme(
    primary = BrandPurple,
    onPrimary = TextOnPrimary,
    primaryContainer = SurfaceElevated,
    onPrimaryContainer = Color(0xFF49175F),
    secondary = BrandViolet,
    onSecondary = TextOnPrimary,
    secondaryContainer = SurfaceElevated,
    onSecondaryContainer = BrandPurple,
    tertiary = BrandCyan,
    background = Background,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = SurfaceCard,
    surfaceContainerHigh = Background,
    surfaceContainerHighest = SurfaceElevated,
    outline = Color(0xFF917F9F),
    outlineVariant = Divider,
    error = Error
)

private val RadioShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun HamTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = RadioPalette, shapes = RadioShapes, content = content)
}

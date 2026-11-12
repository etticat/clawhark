package ai.etti.clawhark.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * ClawHark on the phone: the watch app's black-and-red, opened up for a larger canvas.
 * One dark palette on purpose. It matches the watch and keeps the red reserved for
 * "the microphone is live".
 */
object Ink {
    val Background = Color(0xFF0B0B0C)
    val Surface = Color(0xFF131315)
    val SurfaceRaised = Color(0xFF1A1A1D)
    val Hairline = Color(0xFF26262B)
    val HairlineStrong = Color(0xFF3A3A41)

    val Text = Color(0xFFF3F1EC)
    val TextDim = Color(0xFFB1AFA9)
    val TextMuted = Color(0xFF77756F)

    /** Brand red from the watch app. Fills and the live-mic signal only. */
    val Red = Color(0xFFCC3333)
    /** Lighter red that stays legible as text on the dark background. */
    val RedBright = Color(0xFFFF6B63)
    val RedWash = Color(0x1FCC3333)

    val Good = Color(0xFF5FCB9A)
    val Warn = Color(0xFFE7B052)
}

private val Serif = FontFamily.Serif
private val Sans = FontFamily.SansSerif
val Mono = FontFamily.Monospace

private val ClawHarkType = Typography(
    displayLarge = TextStyle(fontFamily = Serif, fontSize = 44.sp, lineHeight = 48.sp, letterSpacing = (-0.02).em),
    displayMedium = TextStyle(fontFamily = Serif, fontSize = 36.sp, lineHeight = 40.sp, letterSpacing = (-0.02).em),
    headlineLarge = TextStyle(fontFamily = Serif, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.01).em),
    headlineMedium = TextStyle(fontFamily = Serif, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.01).em),
    titleLarge = TextStyle(fontFamily = Sans, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = Sans, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = Sans, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(
        fontFamily = Mono, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.12.em, fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(fontFamily = Mono, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.12.em)
)

private val ClawHarkColors = darkColorScheme(
    primary = Ink.Red,
    onPrimary = Color.White,
    secondary = Ink.RedBright,
    background = Ink.Background,
    onBackground = Ink.Text,
    surface = Ink.Surface,
    onSurface = Ink.Text,
    surfaceVariant = Ink.SurfaceRaised,
    onSurfaceVariant = Ink.TextDim,
    surfaceContainer = Ink.Surface,
    surfaceContainerHigh = Ink.SurfaceRaised,
    surfaceContainerHighest = Ink.SurfaceRaised,
    surfaceContainerLow = Ink.Surface,
    outline = Ink.HairlineStrong,
    outlineVariant = Ink.Hairline,
    error = Ink.RedBright,
    inverseSurface = Ink.Text,
    inverseOnSurface = Ink.Background
)

@Composable
fun ClawHarkTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ClawHarkColors, typography = ClawHarkType, content = content)
}

package fi.bundo.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF245B48), onPrimary = Color.White,
    primaryContainer = Color(0xFFBCEBD2), onPrimaryContainer = Color(0xFF082116),
    secondary = Color(0xFF52635A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5E8DC), onSecondaryContainer = Color(0xFF102018),
    tertiary = Color(0xFF52635A), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD5E8DC), onTertiaryContainer = Color(0xFF102018),
    background = Color(0xFFF8F9F4), onBackground = Color(0xFF191D19),
    surface = Color(0xFFF8F9F4), onSurface = Color(0xFF191D19),
    surfaceVariant = Color(0xFFECEFE8), onSurfaceVariant = Color(0xFF566056),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F4EE),
    surfaceContainer = Color(0xFFECEFE8), surfaceContainerHigh = Color(0xFFE6E9E2),
    surfaceContainerHighest = Color(0xFFE0E4DC),
    surfaceBright = Color(0xFFF8F9F4), surfaceDim = Color(0xFFD8DBD4),
    outline = Color(0xFF747D73), outlineVariant = Color(0xFFDDE2D9),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF2E322D), inverseOnSurface = Color(0xFFF0F2EC),
    inversePrimary = Color(0xFFA1D2BA), surfaceTint = Color(0xFF245B48),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA1D2BA), onPrimary = Color(0xFF083827),
    primaryContainer = Color(0xFF28513F), onPrimaryContainer = Color(0xFFD6F8E4),
    secondary = Color(0xFFB7CBC0), onSecondary = Color(0xFF23352C),
    secondaryContainer = Color(0xFF394B41), onSecondaryContainer = Color(0xFFD5E8DC),
    tertiary = Color(0xFFB7CBC0), onTertiary = Color(0xFF23352C),
    tertiaryContainer = Color(0xFF394B41), onTertiaryContainer = Color(0xFFD5E8DC),
    background = Color(0xFF111511), onBackground = Color(0xFFE0E4DD),
    surface = Color(0xFF111511), onSurface = Color(0xFFE0E4DD),
    surfaceVariant = Color(0xFF232822), onSurfaceVariant = Color(0xFFA9B3A7),
    surfaceContainerLowest = Color(0xFF191D18), surfaceContainerLow = Color(0xFF191D18),
    surfaceContainer = Color(0xFF1D211C), surfaceContainerHigh = Color(0xFF282C26),
    surfaceContainerHighest = Color(0xFF33372F),
    surfaceBright = Color(0xFF373B34), surfaceDim = Color(0xFF111511),
    outline = Color(0xFF8C958B), outlineVariant = Color(0xFF2F362F),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE0E4DD), inverseOnSurface = Color(0xFF2E322D),
    inversePrimary = Color(0xFF245B48), surfaceTint = Color(0xFFA1D2BA),
)

/**
 * The phone's own sans, Roboto on most, at five sizes: 12, 14, 16, 18 and 22. Nearly everything is 14.
 * Tell texts apart by weight, then colour, then space, and only then by size.
 */
private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
)

private val BunDoTypography = Typography(
    headlineLarge = type(22, 28, FontWeight.Medium),
    headlineMedium = type(22, 28, FontWeight.Medium),
    headlineSmall = type(18, 24, FontWeight.Medium),
    titleLarge = type(18, 24, FontWeight.Medium),
    titleMedium = type(16, 22, FontWeight.Medium),
    titleSmall = type(14, 20, FontWeight.Medium),
    bodyLarge = type(14, 20),
    bodyMedium = type(14, 20),
    bodySmall = type(12, 16),
    labelLarge = type(14, 20, FontWeight.Medium),
    labelMedium = type(12, 16, FontWeight.Medium),
    labelSmall = type(12, 16, FontWeight.Medium),
)

/** Fields and buttons are nearly square, cards a little softer. Nothing is a pill. */
private val BunDoShapes = Shapes(extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(9.dp),
    medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(20.dp))

@Composable
internal fun darkTheme() = MaterialTheme.colorScheme.surface.luminance() < .5f

/** The edge of something to press or fill in, a little clearer than the edge of a card. */
@Composable
internal fun controlEdge() = if (darkTheme()) Color(0xFF465248) else Color(0xFFC9D1C6)

/** The rabbit is evergreen on paper and paper on dark, as its drawing was made. Green is for things to press. */
@Composable
internal fun rabbitInk() = if (darkTheme()) Color(0xFFF8F9F4) else MaterialTheme.colorScheme.primary

internal data class WarnColors(val text: Color, val container: Color)

/** Late and repeatedly moved tasks. Red stays reserved for losing something. */
@Composable
internal fun warnColors() = if (!darkTheme())
    WarnColors(Color(0xFF6B4400), Color(0xFFFFE9BF)) else WarnColors(Color(0xFFFFE2A9), Color(0xFF3D3114))

@Composable
fun BunDoTheme(appearance: String, content: @Composable () -> Unit) {
    val dark = when (appearance) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = BunDoTypography,
        shapes = BunDoShapes,
        content = content,
    )
}

package cl.andradereyes.stix.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Modo claro "cuaderno": papel crema, tinta, azul, verde hoja y madera. */
private val Notebook = lightColorScheme(
    primary = Color(0xFF3D78AD),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E4F2),
    onPrimaryContainer = Color(0xFF173A5A),
    secondary = Color(0xFF9A6B3F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEFDFCB),
    onSecondaryContainer = Color(0xFF4A3018),
    tertiary = Color(0xFF4F8A4A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD7E8D1),
    onTertiaryContainer = Color(0xFF1F3D1C),
    error = Color(0xFFC25D77),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF5DCE2),
    onErrorContainer = Color(0xFF5E1A2C),
    background = Color(0xFFF5F1E8),
    onBackground = Color(0xFF2B2D35),
    surface = Color(0xFFF5F1E8),
    onSurface = Color(0xFF2B2D35),
    surfaceVariant = Color(0xFFE6DFD0),
    onSurfaceVariant = Color(0xFF6D6A63),
    surfaceBright = Color(0xFFFFFDF8),
    surfaceDim = Color(0xFFE2DCCF),
    surfaceContainerLowest = Color(0xFFFFFDF8),
    surfaceContainerLow = Color(0xFFFFFBF3),
    surfaceContainer = Color(0xFFF0EADD),
    surfaceContainerHigh = Color(0xFFEBE4D6),
    surfaceContainerHighest = Color(0xFFE4DCCB),
    outline = Color(0xFFB9B0A0),
    outlineVariant = Color(0xFFE0D8C8),
    inverseSurface = Color(0xFF2B2D35),
    inverseOnSurface = Color(0xFFF5F1E8),
    inversePrimary = Color(0xFF8FB8DE),
    scrim = Color(0xFF000000),
)

/** Modo oscuro "noche en el escritorio". */
private val Night = darkColorScheme(
    primary = Color(0xFF8FB8DE),
    onPrimary = Color(0xFF13202F),
    primaryContainer = Color(0xFF2D4560),
    onPrimaryContainer = Color(0xFFD6E4F2),
    secondary = Color(0xFFD9B38C),
    onSecondary = Color(0xFF2E1F10),
    secondaryContainer = Color(0xFF4A3A2A),
    onSecondaryContainer = Color(0xFFF1DEC8),
    tertiary = Color(0xFF9CC58F),
    onTertiary = Color(0xFF15280F),
    tertiaryContainer = Color(0xFF2F4429),
    onTertiaryContainer = Color(0xFFD7E8D1),
    error = Color(0xFFE8A5B4),
    onError = Color(0xFF3D1220),
    errorContainer = Color(0xFF5A2B38),
    onErrorContainer = Color(0xFFF5DCE2),
    background = Color(0xFF1B2130),
    onBackground = Color(0xFFEBE6DC),
    surface = Color(0xFF1B2130),
    onSurface = Color(0xFFEBE6DC),
    surfaceVariant = Color(0xFF323A4E),
    onSurfaceVariant = Color(0xFFA7A39A),
    surfaceBright = Color(0xFF3A4359),
    surfaceDim = Color(0xFF161B27),
    surfaceContainerLowest = Color(0xFF151A26),
    surfaceContainerLow = Color(0xFF212838),
    surfaceContainer = Color(0xFF242B3C),
    surfaceContainerHigh = Color(0xFF2B3346),
    surfaceContainerHighest = Color(0xFF333C51),
    outline = Color(0xFF5C6479),
    outlineVariant = Color(0xFF39425A),
    inverseSurface = Color(0xFFEBE6DC),
    inverseOnSurface = Color(0xFF1B2130),
    inversePrimary = Color(0xFF3D78AD),
    scrim = Color(0xFF000000),
)

@Composable
fun StixTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Night else Notebook, content = content)
}

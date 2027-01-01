package com.dev.bootkit.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

// Sumi-kohaku palette with full tonal surface steps (all pairs WCAG AA verified in DESIGN.md).
private val BootkitLightColors = lightColorScheme(
    primary = Color(0xFF8A4712),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF3DFC8),
    onPrimaryContainer = Color(0xFF2E1505),
    secondary = Color(0xFF6B5B4B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEBE2D7),
    onSecondaryContainer = Color(0xFF261D15),
    background = Color(0xFFF4F0EA),
    onBackground = Color(0xFF181512),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF181512),
    surfaceVariant = Color(0xFFECE6DF),
    onSurfaceVariant = Color(0xFF554D45),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAF7F3),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEAE4DC),
    surfaceContainerHighest = Color(0xFFDFD8CE),
    outline = Color(0xFF6E665E),
    outlineVariant = Color(0xFFD9D1C7),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val BootkitDarkColors = darkColorScheme(
    primary = Color(0xFFE5B474),
    onPrimary = Color(0xFF140D06),
    primaryContainer = Color(0xFF3D2612),
    onPrimaryContainer = Color(0xFFF6E3CA),
    secondary = Color(0xFFCBBBA9),
    onSecondary = Color(0xFF1D1712),
    secondaryContainer = Color(0xFF342C24),
    onSecondaryContainer = Color(0xFFECE2D6),
    background = Color(0xFF11100E),
    onBackground = Color(0xFFF2EFEA),
    surface = Color(0xFF191714),
    onSurface = Color(0xFFF2EFEA),
    surfaceVariant = Color(0xFF26221E),
    onSurfaceVariant = Color(0xFFB8B0A6),
    surfaceContainerLowest = Color(0xFF0E0D0B),
    surfaceContainerLow = Color(0xFF151311),
    surfaceContainer = Color(0xFF191714),
    surfaceContainerHigh = Color(0xFF23201C),
    surfaceContainerHighest = Color(0xFF2D2924),
    outline = Color(0xFF8F867B),
    outlineVariant = Color(0xFF332E29),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF5A130F),
    errorContainer = Color(0xFF5A1D19),
    onErrorContainer = Color(0xFFF9DEDC),
)

@Immutable
data class BootkitSemanticColors(
    val ok: Color,
    val okContainer: Color,
    val onOkContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
)

private val LightSemanticColors = BootkitSemanticColors(
    ok = Color(0xFF1A6B42),
    okContainer = Color(0xFFDFF2E7),
    onOkContainer = Color(0xFF134D2F),
    warning = Color(0xFF8C4A00),
    warningContainer = Color(0xFFFAEBD4),
    onWarningContainer = Color(0xFF5C3100),
)

private val DarkSemanticColors = BootkitSemanticColors(
    ok = Color(0xFF5CC78E),
    okContainer = Color(0xFF163826),
    onOkContainer = Color(0xFFC5F2DA),
    warning = Color(0xFFF0B65E),
    warningContainer = Color(0xFF3E290D),
    onWarningContainer = Color(0xFFFCE2B8),
)

val LocalBootkitSemanticColors = staticCompositionLocalOf { LightSemanticColors }

// Deliberate shape scale: 6dp tags, 10dp buttons/tiles, 12dp controls, 16dp panels, 22dp sheets.
private val BootkitShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

@Composable
fun BootkitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> BootkitDarkColors
        else -> BootkitLightColors
    }
    val semantics = if (darkTheme) DarkSemanticColors else LightSemanticColors
    CompositionLocalProvider(LocalBootkitSemanticColors provides semantics) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = BootkitShapes,
            content = content,
        )
    }
}

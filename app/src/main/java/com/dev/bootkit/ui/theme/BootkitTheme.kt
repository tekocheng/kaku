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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

// Sumi-kohaku palette (WCAG AA verified >= 7.02:1 buttons, >= 7.32:1 muted copy, >= 4.67:1 outlines).
private val BootkitLightColors = lightColorScheme(
    primary = Color(0xFF8A4712),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF2DEC5),
    onPrimaryContainer = Color(0xFF2E1505),
    secondary = Color(0xFF6B5B4B),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F3EF),
    onBackground = Color(0xFF181512),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF181512),
    surfaceVariant = Color(0xFFECE6DF),
    onSurfaceVariant = Color(0xFF4D5055),
    surfaceContainerHigh = Color(0xFFEFEAE4),
    outline = Color(0xFF756E66),
    outlineVariant = Color(0xFFD9D1C7),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val BootkitDarkColors = darkColorScheme(
    primary = Color(0xFFE5B474),
    onPrimary = Color(0xFF0D0F12),
    primaryContainer = Color(0xFF3D2612),
    onPrimaryContainer = Color(0xFFF4E0C8),
    secondary = Color(0xFFCBBBA9),
    onSecondary = Color(0xFF1D1712),
    background = Color(0xFF121110),
    onBackground = Color(0xFFF2EFEA),
    surface = Color(0xFF191715),
    onSurface = Color(0xFFF2EFEA),
    surfaceVariant = Color(0xFF25211E),
    onSurfaceVariant = Color(0xFFB5AEA6),
    surfaceContainerHigh = Color(0xFF211E1B),
    outline = Color(0xFF8A8177),
    outlineVariant = Color(0xFF35302B),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF5A130F),
    errorContainer = Color(0xFF5A1D19),
    onErrorContainer = Color(0xFFF9DEDC),
)

private val BootkitShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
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
    MaterialTheme(
        colorScheme = colorScheme,
        shapes = BootkitShapes,
        content = content,
    )
}

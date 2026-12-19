package com.miradio.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// Paleta "Studio Dial": ámbar cálido sobre grafito OLED profundo para máxima legibilidad nocturna y en coche
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB74D),
    onPrimary = Color(0xFF231500),
    primaryContainer = Color(0xFF3E2607),
    onPrimaryContainer = Color(0xFFFFDFB8),
    secondary = Color(0xFFFF9E40),
    onSecondary = Color(0xFF231500),
    secondaryContainer = Color(0xFF332719),
    onSecondaryContainer = Color(0xFFF5DEC4),
    tertiary = Color(0xFF4DD0E1),
    onTertiary = Color(0xFF002B31),
    tertiaryContainer = Color(0xFF0B3840),
    onTertiaryContainer = Color(0xFFB4F0F8),
    background = Color(0xFF0E0F12),
    onBackground = Color(0xFFECEEF2),
    surface = Color(0xFF14161B),
    onSurface = Color(0xFFECEEF2),
    surfaceVariant = Color(0xFF232730),
    onSurfaceVariant = Color(0xFFA8B0BE),
    surfaceContainerLowest = Color(0xFF0A0B0E),
    surfaceContainerLow = Color(0xFF16181D),
    surfaceContainer = Color(0xFF1C1F26),
    surfaceContainerHigh = Color(0xFF232730),
    surfaceContainerHighest = Color(0xFF2C313C),
    outline = Color(0xFF454C5C),
    outlineVariant = Color(0xFF2B303B),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3E0604),
    errorContainer = Color(0xFF5A1614),
    onErrorContainer = Color(0xFFFFDAD6)
)

// Modo claro de alto contraste optimizado para visibilidad bajo luz solar / exterior
private val LightColors = lightColorScheme(
    primary = Color(0xFFD95F02),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE3C2),
    onPrimaryContainer = Color(0xFF331400),
    secondary = Color(0xFF9A5B13),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFCE7CE),
    onSecondaryContainer = Color(0xFF301A00),
    tertiary = Color(0xFF007C91),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCDEFF5),
    onTertiaryContainer = Color(0xFF00262D),
    background = Color(0xFFF6F7FA),
    onBackground = Color(0xFF16181D),
    surface = Color(0xFFF6F7FA),
    onSurface = Color(0xFF16181D),
    surfaceVariant = Color(0xFFE7E9F0),
    onSurfaceVariant = Color(0xFF515866),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF0F2F6),
    surfaceContainerHigh = Color(0xFFE8EBF2),
    surfaceContainerHighest = Color(0xFFDFE3EC),
    outline = Color(0xFF8A92A3),
    outlineVariant = Color(0xFFD8DCE6),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val MiRadioTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.1).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp
    )
)

private val MiRadioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MiRadioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MiRadioTypography,
        shapes = MiRadioShapes,
        content = content
    )
}

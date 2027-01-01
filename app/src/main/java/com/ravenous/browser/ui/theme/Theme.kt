package com.ravenous.browser.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFFF1841),
    onPrimary = Color.White,
    secondary = Color(0xFFAEB5C4),
    onSecondary = Color(0xFF0D0F16),
    tertiary = Color(0xFFF6F8FC),
    background = Color(0xFF0D0F16),
    onBackground = Color(0xFFF6F8FC),
    surface = Color(0xFF121520),
    onSurface = Color(0xFFF6F8FC),
    surfaceVariant = Color(0xFF1F2433),
    onSurfaceVariant = Color(0xFFAEB5C4),
    surfaceTint = Color.Transparent,
    outline = Color(0x38FFFFFF)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFFF1841),
    onPrimary = Color.White,
    secondary = Color(0xFF565F70),
    onSecondary = Color.White,
    tertiary = Color(0xFF10151E),
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF10151E),
    surface = Color(0xFFF8FAFD),
    onSurface = Color(0xFF10151E),
    surfaceVariant = Color(0xFFE9EEF6),
    onSurfaceVariant = Color(0xFF565F70),
    surfaceTint = Color.Transparent,
    outline = Color(0x1A161B23)
)

@Composable
fun RavenousTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        darkTheme -> DarkColorScheme
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            dynamicLightColorScheme(context)
        }
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

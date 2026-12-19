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
    secondary = Color(0xFFB8B8C2),
    onSecondary = Color(0xFF121217),
    tertiary = Color(0xFFEFEFF2),
    background = Color(0xFF121217),
    onBackground = Color.White,
    surface = Color(0xFF121217),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF202026),
    onSurfaceVariant = Color(0xFFB8B8C2),
    surfaceTint = Color.Transparent,
    outline = Color(0xFF303038)
)

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40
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

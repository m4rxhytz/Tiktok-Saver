package com.clipsaver.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.clipsaver.app.model.AppThemeMode

private val ClipSaverDarkColorScheme = darkColorScheme(
    primary = Color(0xFFE11D5A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF3B1222),
    onPrimaryContainer = Color(0xFFFFD6E4),
    secondary = Color(0xFF25F4EE),
    onSecondary = Color(0xFF061B1A),
    secondaryContainer = Color(0xFF143133),
    onSecondaryContainer = Color(0xFFC2FDFB),
    background = Color(0xFF121214),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF1E1F22),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF26272B),
    onSurfaceVariant = Color(0xFF8E929B),
    outline = Color(0xFF34363C),
    error = Color(0xFFFF5A79),
    onError = Color(0xFF3B0612),
    errorContainer = Color(0xFF3F121D),
    onErrorContainer = Color(0xFFFFD6E0)
)

private val ClipSaverLightColorScheme = lightColorScheme(
    primary = Color(0xFFE11D5A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE4EC),
    onPrimaryContainer = Color(0xFF520822),
    secondary = Color(0xFF0891B2),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF164E63),
    background = Color(0xFFF8F8FA),
    onBackground = Color(0xFF121214),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF121214),
    surfaceVariant = Color(0xFFECEEF2),
    onSurfaceVariant = Color(0xFF5C6069),
    outline = Color(0xFFD0D4DC),
    error = Color(0xFFBE123C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF881337)
)

@Composable
fun ClipSaverTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }

    val colorScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (isDark) ClipSaverDarkColorScheme else ClipSaverLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

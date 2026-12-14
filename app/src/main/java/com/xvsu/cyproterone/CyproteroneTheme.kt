package com.xvsu.cyproterone

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Blue50 / Blue30 取自已打开的 ColorOS APK 的 res/values/colors.xml。
private val Light = lightColorScheme(
    primary = Color(0xFF0066FF), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FF), onPrimaryContainer = Color(0xFF002B70),
    surface = Color(0xFFF7F9FF), onSurface = Color(0xFF18202F),
    surfaceVariant = Color(0xFFE7EDF8), onSurfaceVariant = Color(0xFF49576D),
    outline = Color(0xFF73829A), outlineVariant = Color(0xFFD6DFEF),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF5C9DFF), onPrimary = Color(0xFF002B70),
    primaryContainer = Color(0xFF183D76), onPrimaryContainer = Color(0xFFDCE8FF),
    surface = Color(0xFF101722), onSurface = Color(0xFFE2E9F7),
    surfaceVariant = Color(0xFF253247), onSurfaceVariant = Color(0xFFBBC9DF),
    outlineVariant = Color(0xFF38465D),
)
@Composable
internal fun CyproteroneTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

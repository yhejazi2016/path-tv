package com.pathtv.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

val Emerald = Color(0xFF10B981)
val Bg = Color(0xFF0B0F17)
val Surface1 = Color(0xFF121826)
val Surface2 = Color(0xFF1A2232)

private val colors = darkColorScheme(
    primary = Emerald,
    onPrimary = Color.Black,
    secondary = Color(0xFF38BDF8),
    background = Bg,
    onBackground = Color(0xFFE8EDF5),
    surface = Bg,
    onSurface = Color(0xFFE8EDF5),
    surfaceVariant = Surface2,
    onSurfaceVariant = Color(0xFFA3ADBF),
    surfaceContainer = Surface1,
    surfaceContainerHigh = Surface2,
    surfaceContainerLow = Surface1,
    outline = Color(0x26FFFFFF),
    secondaryContainer = Color(0x3310B981),
    onSecondaryContainer = Emerald,
)

/** Dark theme, always right-to-left (the app is Arabic-only). */
@Composable
fun PathTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}

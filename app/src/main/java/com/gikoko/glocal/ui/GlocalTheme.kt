package com.gikoko.glocal.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Neon = Color(0xFF39FF88)
val Ink = Color(0xFF050806)
val Panel = Color(0xFF101813)

@Composable
fun GlocalTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Neon, secondary = Color(0xFF7CFFB1), background = Ink, surface = Panel, onPrimary = Ink, onBackground = Color(0xFFE9FFF0), onSurface = Color(0xFFE9FFF0)),
        content = content
    )
}

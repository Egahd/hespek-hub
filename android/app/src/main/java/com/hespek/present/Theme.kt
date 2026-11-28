package com.hespek.present

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object P {
    val Bg = Color(0xFF0F1A14)
    val Surface = Color(0xFF17261D)
    val SurfaceHi = Color(0xFF203427)
    val Leaf = Color(0xFF9BE3B0)
    val LeafDeep = Color(0xFF4FA56A)
    val Sun = Color(0xFFF2C46D)
    val Text = Color(0xFFEAF3EC)
    val Muted = Color(0xFF93A99A)
    val Soil = Color(0xFF7A5236)
}

@Composable
fun PresentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = P.Leaf,
            onPrimary = P.Bg,
            secondary = P.Sun,
            onSecondary = P.Bg,
            background = P.Bg,
            onBackground = P.Text,
            surface = P.Surface,
            onSurface = P.Text,
            surfaceVariant = P.SurfaceHi,
            onSurfaceVariant = P.Muted,
        ),
        content = content,
    )
}

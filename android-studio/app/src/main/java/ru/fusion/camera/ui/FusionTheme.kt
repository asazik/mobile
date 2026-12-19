package ru.fusion.camera.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Deep = Color(0xFF111914)
private val Panel = Color(0xFF1B261F)
private val PanelRaised = Color(0xFF26332A)
private val Lime = Color(0xFFB8F36B)
private val TextMain = Color(0xFFF1F5ED)
private val TextMuted = Color(0xFFA6B2A5)
private val Error = Color(0xFFF1786C)

@Composable
fun FusionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Lime,
            onPrimary = Deep,
            secondary = Color(0xFF80C884),
            onSecondary = Deep,
            background = Deep,
            onBackground = TextMain,
            surface = Panel,
            onSurface = TextMain,
            surfaceVariant = PanelRaised,
            onSurfaceVariant = TextMuted,
            error = Error,
            onError = Deep,
            outline = Color(0xFF405044),
        ),
        shapes = androidx.compose.material3.Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}

package app.ytf.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF0B0B0C)
val Panel = Color(0xFF161618)
val Line = Color(0xFF2A2A2E)
val Paper = Color(0xFFF4F1EA)
val Mute = Color(0xFF9A968C)
val Signal = Color(0xFFE23B2F)
val Good = Color(0xFF3DDC97)

private val Colors = darkColorScheme(
    primary = Signal,
    onPrimary = Paper,
    background = Ink,
    onBackground = Paper,
    surface = Panel,
    onSurface = Paper,
    secondary = Good,
    onSecondary = Ink,
)

@Composable
fun YtfTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Colors,
        content = content,
    )
}

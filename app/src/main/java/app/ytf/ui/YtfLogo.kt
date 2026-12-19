package app.ytf.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ytf.ui.theme.Paper
import app.ytf.ui.theme.Signal

@Composable
fun YtfLogo(
    modifier: Modifier = Modifier,
    markWidth: Dp = 34.dp,
    markHeight: Dp = 24.dp,
    wordSize: TextUnit = 22.sp,
    showWord: Boolean = true,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(
            modifier = Modifier
                .width(markWidth)
                .height(markHeight),
        ) {
            val radius = size.height * 0.28f
            drawRoundRect(
                color = Signal,
                cornerRadius = CornerRadius(radius, radius),
            )
            val play = Path().apply {
                moveTo(size.width * 0.38f, size.height * 0.26f)
                lineTo(size.width * 0.38f, size.height * 0.74f)
                lineTo(size.width * 0.72f, size.height * 0.50f)
                close()
            }
            drawPath(play, Paper)
        }
        if (showWord) {
            Text(
                text = "YTF",
                color = Paper,
                fontSize = wordSize,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
            )
        }
    }
}

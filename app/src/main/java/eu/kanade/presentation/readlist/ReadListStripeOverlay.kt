package eu.kanade.presentation.readlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val READ_LIST_PRESET_COLORS: List<Int> = listOf(
    0xFF4CAF50.toInt(), // Green (default)
    0xFF2196F3.toInt(), // Blue
    0xFFF44336.toInt(), // Red
    0xFFFF9800.toInt(), // Orange
    0xFF9C27B0.toInt(), // Purple
    0xFF009688.toInt(), // Teal
    0xFFE91E63.toInt(), // Pink
    0xFFFFC107.toInt(), // Amber
    0xFF607D8B.toInt(), // Blue Grey
    0xFF795548.toInt(), // Brown
)

@Composable
fun BoxScope.ReadListColorStripe(
    colorArgb: Int,
    stripeWidth: Dp = 10.dp,
    startOffset: Dp = 6.dp,
) {
    Box(
        modifier = Modifier
            .align(Alignment.CenterStart)
            .padding(start = startOffset)
            .width(stripeWidth)
            .fillMaxHeight()
            .background(Color(colorArgb)),
    )
}

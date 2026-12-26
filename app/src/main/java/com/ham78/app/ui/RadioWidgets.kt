package com.ham78.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ham78.app.ui.theme.Connected
import com.ham78.app.ui.theme.Divider
import com.ham78.app.ui.theme.PttTransmitting

/** UDP 回包的新鲜度，不是射频强度。 */
fun linkLevel(
    lastInboundMs: Long,
    isOnline: Boolean,
    staleMs: Long = 15_000L,
    now: Long = System.currentTimeMillis()
): Float {
    if (!isOnline || lastInboundMs <= 0L || staleMs <= 0L) return 0f
    val age = (now - lastInboundMs).coerceAtLeast(0L)
    return (1f - age.toFloat() / staleMs).coerceIn(0f, 1f)
}

@Composable
fun MiniSMeter(level: Float, transmitting: Boolean, modifier: Modifier = Modifier) {
    val count = 6
    val lit = if (transmitting) count else (level * count).toInt().coerceIn(0, count)
    Canvas(modifier.size(32.dp, 14.dp).semantics { contentDescription = "链路新鲜度 $lit / $count" }) {
        val step = size.width / count
        repeat(count) { i ->
            val x = (i + 0.5f) * step
            val color = when {
                i >= lit -> Divider
                transmitting -> PttTransmitting
                else -> Connected
            }
            drawLine(
                color, Offset(x, size.height - 1.5.dp.toPx()),
                Offset(x, size.height * (0.78f - 0.13f * i)),
                strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round
            )
        }
    }
}

/** 语音的实际 PCM 包络随气泡宽度伸缩，保留右侧时长和编码的空间。 */
@Composable
fun EnvelopeBars(bars: List<Float>, modifier: Modifier = Modifier) {
    val brush = Brush.horizontalGradient(listOf(Color(0xFF9238C4), Color(0xFFB351D4)))
    Canvas(modifier) {
        if (bars.isEmpty()) return@Canvas
        val step = size.width / bars.size
        val stroke = minOf(2.6.dp.toPx(), step * 0.56f)
        bars.forEachIndexed { i, amplitude ->
            val x = step * (i + 0.5f)
            val h = (size.height - stroke) * (0.08f + 0.42f * amplitude.coerceIn(0f, 1f))
            drawLine(
                brush, Offset(x, size.height / 2f - h), Offset(x, size.height / 2f + h),
                strokeWidth = stroke, cap = StrokeCap.Round
            )
        }
    }
}

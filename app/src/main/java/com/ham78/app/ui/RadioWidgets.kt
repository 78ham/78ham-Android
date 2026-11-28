package com.ham78.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ham78.app.ui.theme.BrandPurple
import com.ham78.app.ui.theme.Error

/**
 * 电台语汇的三个小部件。
 *
 * 设计原则：全部是"叠加层"，塞进现有布局的既有高度里，
 * 不新增整行、不挤占消息区、不改变任何手势。
 */

/**
 * 链路新鲜度 → 0..1。
 *
 * 注意语义：这不是射频信号强度。本 App 没有射频前端，能拿到的真实指标是
 * "距上一次收到服务器数据包有多久"（UdpClient.lastInboundMs，心跳 2 秒一次）。
 * 超过 [staleMs] 没有包，说明链路事实上已经断了。
 */
fun linkLevel(lastInboundMs: Long, isOnline: Boolean, staleMs: Long = 15_000L): Float {
    if (!isOnline || lastInboundMs <= 0L) return 0f
    val age = (System.currentTimeMillis() - lastInboundMs).coerceAtLeast(0L)
    val fresh = 1f - (age.toFloat() / staleMs.toFloat())
    return fresh.coerceIn(0f, 1f)
}

/**
 * 9 段 LED 链路条，高 11dp 左右，横向 ~48dp。
 *
 * 用来替换顶栏里那行纯文字，净增高度 0。发射时整条打到红色，
 * 让"我在占用信道"这个状态在余光里就能看见。
 */
@Composable
fun MiniSMeter(
    level: Float,
    transmitting: Boolean,
    modifier: Modifier = Modifier
) {
    val segments = 9
    val lit = if (transmitting) segments else (level * segments).toInt().coerceIn(0, segments)
    Row(
        modifier = modifier.height(11.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(1.5.dp)
    ) {
        for (i in 0 until segments) {
            val on = i < lit
            // 高度做递增，像真的表头而不是一排等高等方块
            val h = (3 + i * 1.0f).dp
            val color = when {
                !on -> Color(0xFF1D3B2C)
                transmitting -> Error
                i >= segments - 2 -> Error        // 接近满格用红色提醒
                else -> Color(0xFF7CFFB2)
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color)
            )
        }
    }
}

/**
 * 语音包络条：把一段 PCM 的 RMS 曲线画成 N 根柱子。
 *
 * 替代原来气泡里固定 3 根柱子的动画 —— 宽度基本不变，
 * 但用户能看出"这句话哪里停顿、哪里说得重"。
 */
@Composable
fun EnvelopeBars(
    bars: List<Float>,
    color: Color,
    modifier: Modifier = Modifier,
    barWidth: Dp = 2.5.dp,
    barGap: Dp = 2.dp,
    height: Dp = 16.dp
) {
    val data = bars.ifEmpty { listOf(0.3f, 0.6f, 0.4f, 0.7f, 0.5f) }
    Row(
        modifier = modifier.height(height),
        horizontalArrangement = Arrangement.spacedBy(barGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        data.forEach { v ->
            val h = (height.value * (0.25f + v.coerceIn(0f, 1f) * 0.75f)).dp
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height(h)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color.copy(alpha = 0.55f + v.coerceIn(0f, 1f) * 0.45f))
            )
        }
    }
}

/**
 * 发射载波：按下 PTT 时从按钮向外扩散的同心圆。
 *
 * 只表达"信号正在辐射出去"这一件事，不做花活：
 * 松开立刻消失，不占布局，不拦截触摸（没有 pointerInput）。
 */
@Composable
fun CarrierRipples(
    transmitting: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    rings: Int = 2
) {
    if (!transmitting) return
    val transition = rememberInfiniteTransition(label = "carrier")
    Box(modifier) {
        for (i in 0 until rings) {
            val p by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1300, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                    initialStartOffset = StartOffset(i * 420)
                ),
                label = "ring$i"
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 0.88f + p * 0.62f
                        scaleY = scaleX
                        alpha = (1f - p) * 0.5f
                    }
                    .clip(CircleShape)
                    .border(1.5.dp, color, CircleShape)
            )
        }
    }
}

/** 默认的品牌色，供调用方在非主题上下文里用 */
val RadioAccent: Color = BrandPurple

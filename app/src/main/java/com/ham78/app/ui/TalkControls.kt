package com.ham78.app.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ham78.app.R
import com.ham78.app.ui.theme.*

/** 只由按下的一方结束这次通话。按键失焦、手指移出或组件消失都等同松开。 */
@Composable
internal fun Modifier.holdToTalk(
    enabled: Boolean,
    onPress: () -> Boolean,
    onRelease: () -> Unit
): Modifier {
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    val haptic = LocalHapticFeedback.current
    var held by remember { mutableStateOf(false) }
    fun begin(): Boolean {
        if (!enabled || held || !press()) return false
        held = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }
    fun end() {
        if (!held) return
        held = false
        release()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    DisposableEffect(enabled) { onDispose { end() } }
    return this
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if (!enabled) disabled()
        }
        .onFocusChanged { if (!it.hasFocus) end() }
        .onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            if (!enabled || event.keyCode !in talkKeys) return@onPreviewKeyEvent false
            when (event.action) {
                KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) begin()
                KeyEvent.ACTION_UP -> end()
            }
            true
        }
        .focusable(enabled)
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val first = awaitFirstDown()
                first.consume()
                if (begin()) {
                    try {
                        // 只有最初按下的手指拥有发射权，其他手指不能接续这次长按。
                        while (true) {
                            val touch = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                            if (!touch.pressed) {
                                touch.consume()
                                break
                            }
                            val point = touch.position
                            if (touch.isConsumed || point.x < 0 || point.x >= size.width ||
                                point.y < 0 || point.y >= size.height) break
                            if (awaitPointerEvent(PointerEventPass.Final).changes.any {
                                    it.id == first.id && it.isConsumed
                                }) break
                        }
                    } finally {
                        end()
                    }
                }
            }
        }
}

private val talkKeys = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE)

@Composable
internal fun TalkKey(
    connected: Boolean,
    transmitting: Boolean,
    hasMicrophone: Boolean,
    onRequestMicrophone: () -> Unit,
    onPress: () -> Boolean,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    channel: String? = null,
    signal: String? = null
) {
    val needsPermission = connected && !hasMicrophone && signal == null
    val color = if (connected) TextOnPrimary else TextSecondary
    val label = when {
        !connected -> stringResource(R.string.disconnected)
        signal != null -> "发送中"
        needsPermission -> "启用麦克风"
        transmitting -> stringResource(R.string.ptt_talking)
        else -> stringResource(R.string.ptt_talk)
    }
    val largeText = LocalDensity.current.fontScale > 1.3f
    val tall = !compact && channel == null
    val brush = when {
        !connected -> SolidColor(SurfaceElevated)
        transmitting || signal != null -> TransmitGradient
        else -> TalkGradient
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = if (tall) 76.dp else 56.dp)
            .clip(CircleShape).background(brush)
            .then(if (needsPermission) Modifier.clickable(role = Role.Button, onClick = onRequestMicrophone)
                else Modifier.holdToTalk(connected && signal == null, onPress, onRelease))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (tall && !largeText) {
            Icon(Icons.Rounded.Wifi, null, Modifier.size(33.dp).rotate(-90f), tint = color)
            Spacer(Modifier.weight(1f))
        }
        Icon(
            when {
                signal != null -> Icons.Rounded.GraphicEq
                connected && hasMicrophone -> Icons.Rounded.Mic
                else -> Icons.Rounded.MicOff
            },
            null, modifier = Modifier.size(if (tall) 40.dp else 24.dp), tint = color
        )
        Spacer(Modifier.width(8.dp))
        if (channel != null && !transmitting && connected && !needsPermission && !largeText) {
            Text(
                channel, color = color, fontWeight = FontWeight.Medium, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text("  ·  ", color = color)
        }
        Text(
            text = label, color = color, maxLines = 1, fontWeight = FontWeight.Bold,
            fontSize = when { largeText -> 16.sp; tall -> 25.sp; channel == null -> 20.sp; else -> 16.sp },
            overflow = TextOverflow.Ellipsis
        )
        if (tall && !largeText) {
            Spacer(Modifier.weight(1f))
            Icon(Icons.Rounded.Wifi, null, Modifier.size(33.dp).rotate(90f), tint = color)
        }
    }
}

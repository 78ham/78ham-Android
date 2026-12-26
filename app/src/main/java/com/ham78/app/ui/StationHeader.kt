package com.ham78.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ham78.app.R
import com.ham78.app.network.ConnectionState
import com.ham78.app.network.ServerConnection
import com.ham78.app.ui.theme.*
import kotlinx.coroutines.delay

internal const val LOBBY_NAME = "公共大厅"

internal fun channelName(server: ServerConnection?): String = when {
    server == null -> "未连接"
    !server.isOnline && server.connectionState != ConnectionState.RECONNECTING -> server.statusText
    server.currentRoomId == 0 -> LOBBY_NAME
    else -> server.currentGroupName.ifBlank { "频道 ${server.currentRoomId}" }
}

internal enum class Destination(val title: String, val active: ImageVector, val idle: ImageVector) {
    TALK("对讲", Icons.Rounded.Mic, Icons.Outlined.Mic),
    CHANNELS("频道", Icons.Rounded.Groups, Icons.Outlined.Groups),
    SERVERS("服务器", Icons.Rounded.Storage, Icons.Outlined.Storage)
}

@Composable
internal fun RadioNavigation(current: Destination, compact: Boolean, onSelect: (Destination) -> Unit) {
    Column(Modifier.background(Surface).navigationBarsPadding()) {
        HorizontalDivider(color = Divider)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            Destination.entries.forEach { destination ->
                val selected = destination == current
                val ink = if (selected) BrandPurple else Color(0xFF605C69)
                Column(
                    Modifier.weight(1f).selectable(
                        selected, role = Role.Tab, onClick = { onSelect(destination) }
                    ).heightIn(min = if (compact) 54.dp else 74.dp)
                        .padding(top = if (compact) 4.dp else 8.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(if (selected) destination.active else destination.idle, null,
                        Modifier.size(if (compact) 22.dp else 26.dp), tint = ink)
                    Text(
                        destination.title, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp, lineHeight = 19.sp, color = ink
                    )
                    Spacer(Modifier.height(if (compact) 2.dp else 5.dp))
                    Box(Modifier.size(34.dp, 4.dp).clip(CircleShape)
                        .background(if (selected) BrandViolet else Color.Transparent))
                }
            }
        }
    }
}

@Composable
internal fun DetailHeader(title: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Background).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = TextPrimary)
            }
            Text(title, fontSize = 20.sp, color = TextPrimary, fontWeight = FontWeight.Bold)
        }
        HorizontalDivider(color = Divider)
    }
}

@Composable
internal fun StationHeader(
    server: ServerConnection?,
    transmitting: Boolean,
    speaker: String?,
    compact: Boolean,
    showStatus: Boolean,
    tuning: Boolean,
    onOpenChannels: () -> Unit,
    onOpenMembers: () -> Unit,
    onSettings: () -> Unit,
    signal: String? = null
) {
    val online = server?.isOnline == true
    val density = LocalDensity.current
    val statusTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val tight = compact || density.fontScale > 1.35f
    val margin = if (tight) 12.dp else 20.dp
    Box(Modifier.fillMaxWidth().background(Background)) {
        RadioSky((if (tight) 78.dp else 152.dp) + statusTop)
        Column(Modifier.statusBarsPadding()) {
            if (!tight) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 84.dp)
                        .padding(start = margin, end = 10.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrandLockup(Modifier.weight(1f))
                    SettingsIcon(onSettings)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = margin, end = if (tight) 4.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .clickable(
                            role = Role.Button, onClickLabel = if (online) "切换频道" else "前往服务器",
                            onClick = onOpenChannels
                        ).heightIn(min = if (tight) 58.dp else 74.dp).padding(vertical = 5.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            channelName(server), fontSize = if (tight) 18.sp else 30.sp,
                            lineHeight = if (tight) 24.sp else 38.sp,
                            fontWeight = FontWeight.Bold, color = TextPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(if (tight) 22.dp else 30.dp),
                            tint = Color(0xFF4A285D))
                    }
                    val detail = buildAnnotatedString {
                        if (!showStatus && (transmitting || signal != null)) {
                            withStyle(SpanStyle(color = PttTransmitting, fontWeight = FontWeight.Bold)) {
                                append(if (signal != null) "正在发送 $signal" else "正在发射 · 松开结束")
                            }
                        } else if (!showStatus && server?.connectionState == ConnectionState.RECONNECTING) {
                            append("正在重新连接")
                        } else if (!showStatus && speaker != null) {
                            append("接收 · $speaker")
                        } else if (server == null) {
                            append("选择服务器")
                        } else {
                            if (server.callsign.isNotBlank()) {
                                withStyle(SpanStyle(color = BrandPurple, fontWeight = FontWeight.Bold)) {
                                    append(server.callsign)
                                }
                                if (server.name.isNotBlank()) append("  ·  ")
                            }
                            append(server.name)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!tight) {
                            Icon(Icons.Rounded.Link, null, Modifier.size(20.dp).rotate(-45f), tint = TextSecondary)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            detail, color = TextSecondary, fontWeight = FontWeight.Medium,
                            fontSize = if (tight) 12.sp else 15.sp, lineHeight = if (tight) 17.sp else 22.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (online) {
                    Box(
                        Modifier.align(if (tight) Alignment.CenterVertically else Alignment.Top)
                            .heightIn(min = 48.dp).clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = "查看在线设备", onClick = onOpenMembers),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            Modifier.clip(CircleShape).background(SurfaceElevated)
                                .padding(horizontal = if (tight) 9.dp else 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (!tight) {
                                Icon(Icons.Rounded.Groups, null, Modifier.size(19.dp), tint = BrandPurple)
                            }
                            Text(
                                "${server?.onlineCount} 在线", color = BrandPurple,
                                fontSize = if (tight) 13.sp else 15.sp, fontWeight = FontWeight.Bold, maxLines = 1
                            )
                            if (!tight) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = BrandPurple)
                        }
                    }
                }
                if (tight) SettingsIcon(onSettings)
            }
            if (showStatus) {
                HorizontalDivider(Modifier.padding(horizontal = margin), color = Divider)
                StatusLine(server, transmitting || signal != null, speaker, tuning, tight, signal)
            }
            HorizontalDivider(Modifier.padding(horizontal = if (tight) 0.dp else margin), color = Divider)
        }
    }
}

@Composable
private fun SettingsIcon(onSettings: () -> Unit) {
    IconButton(onClick = onSettings) {
        Icon(Icons.Outlined.Settings, stringResource(R.string.settings), Modifier.size(26.dp), tint = Color(0xFF502365))
    }
}

@Composable
private fun StatusLine(
    server: ServerConnection?, transmitting: Boolean, speaker: String?, tuning: Boolean, compact: Boolean, signal: String?
) {
    val online = server?.isOnline == true
    val state = when {
        signal != null -> "正在发送 · $signal"
        transmitting -> "正在发射 · 松开结束"
        tuning -> "正在切换频道"
        speaker != null -> if (online && !compact) "已连接 · 正在接收 · $speaker" else "正在接收 · $speaker"
        online -> stringResource(R.string.connected)
        server?.connectionState == ConnectionState.RECONNECTING -> "正在重新连接"
        server?.connectionState == ConnectionState.CONNECTING -> stringResource(R.string.connecting)
        else -> "尚未连接服务器"
    }
    val tint = when {
        transmitting -> PttTransmitting
        online -> Color(0xFF079767)
        else -> TextSecondary
    }
    Row(
        modifier = Modifier.fillMaxWidth().background(if (transmitting) Color(0xFFFFE5EC) else Color.Transparent)
            .padding(horizontal = if (compact) 14.dp else 21.dp)
            .heightIn(min = if (compact) 32.dp else 42.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(tint))
        Spacer(Modifier.width(10.dp))
        Text(
            state,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = if (transmitting) tint else TextSecondary,
            fontSize = if (compact) 13.sp else 15.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (transmitting) {
            TransmissionTimer()
        } else if (online) {
            MiniSMeter(linkLevel(server.lastInboundMs, true), false, Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun TransmissionTimer() {
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val started = android.os.SystemClock.elapsedRealtime()
        while (true) {
            delay(1_000L)
            seconds = ((android.os.SystemClock.elapsedRealtime() - started) / 1000).toInt()
        }
    }
    Text("%02d:%02d".format(seconds / 60, seconds % 60), color = PttTransmitting,
        fontSize = 14.sp, fontWeight = FontWeight.Bold)
}

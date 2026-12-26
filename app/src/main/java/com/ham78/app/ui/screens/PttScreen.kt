package com.ham78.app.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.ham78.app.R
import com.ham78.app.audio.VoiceClipStore
import com.ham78.app.network.DevModel
import com.ham78.app.network.MessageStore.MessageType
import com.ham78.app.network.MessageStore.TextMessage
import com.ham78.app.network.ServerConnection
import com.ham78.app.ui.EnvelopeBars
import com.ham78.app.ui.TalkKey
import com.ham78.app.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun PttScreen(
    activeServer: ServerConnection?,
    isTransmitting: Boolean,
    messages: List<TextMessage>,
    onSendMessage: suspend (String) -> Boolean,
    onSendLocation: () -> Unit,
    onPressPtt: () -> Boolean,
    onReleasePtt: () -> Unit,
    hasMicrophone: Boolean,
    onRequestMicrophone: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenListen: () -> Unit,
    onReplayVoice: (String) -> Unit,
    playingVoiceClipId: String?,
    listenLines: List<String> = emptyList(),
    liveLines: List<String> = emptyList(),
    compact: Boolean = false,
    multiServer: Boolean = false,
    signal: String? = null
) {
    val online = activeServer?.isOnline == true
    var typing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(activeServer?.serverId, activeServer?.currentRoomId) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val lastId = messages.lastOrNull()?.id
    // 最新消息总在反向列表的第 0 项。跟随底部时，连发、键盘和实时条都不会挤走新消息。
    // 上翻查历史时由稳定消息 ID 锚定位置，自己发送或显式点击才跳回底部。
    var followLatest by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to list.firstVisibleItemIndex }.collect { (scrolling, index) ->
            if (scrolling) followLatest = index == 0
        }
    }
    LaunchedEffect(lastId) {
        if (messages.isNotEmpty() && (followLatest || messages.last().isSelf)) {
            list.scrollToItem(0)
            followLatest = true
        }
    }
    fun send() {
        val text = draft.trim()
        if (sending || text.isEmpty() || !online) return
        sending = true
        scope.launch {
            try {
                if (onSendMessage(text)) {
                    if (draft.trim() == text) draft = ""
                } else {
                    Toast.makeText(context, "发送失败，已保留输入内容", Toast.LENGTH_SHORT).show()
                }
            } finally {
                sending = false
            }
        }
    }
    BackHandler(enabled = typing) { typing = false }
    val history: @Composable (Modifier, Boolean) -> Unit = { modifier, short ->
        Column(modifier) {
            if (!short && (liveLines.isNotEmpty() || listenLines.isNotEmpty())) {
                val info = if (liveLines.isNotEmpty()) liveLines.joinToString("  ·  ")
                    else "同时收听  " + listenLines.joinToString("  ·  ")
                Row(
                    Modifier.fillMaxWidth().background(SurfaceCard).clickable(
                        role = Role.Button, onClickLabel = "查看收听频道", onClick = onOpenListen
                    ).heightIn(min = 48.dp).padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Headphones, null, Modifier.size(18.dp), tint = BrandPurple)
                    Spacer(Modifier.width(8.dp))
                    Text(info, Modifier.weight(1f), fontSize = 13.sp, color = BrandPurple,
                        maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ChevronRight, null, tint = BrandPurple)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (messages.isEmpty()) {
                    EmptyConversation(online, onOpenServers, compact)
                } else {
                    LazyColumn(
                        state = list, reverseLayout = true,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = if (compact) 14.dp else 18.dp,
                            vertical = if (compact) 12.dp else 18.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 11.dp else 16.dp, Alignment.Top)
                    ) {
                        items(messages.asReversed(), key = { it.id }) { message ->
                            MessageBubble(
                                message, onReplayVoice, playingVoiceClipId,
                                showServer = multiServer || message.serverId != activeServer?.serverId
                            )
                        }
                    }
                    if (!followLatest && list.canScrollBackward) {
                        FilledTonalIconButton(
                            onClick = {
                                scope.launch {
                                    list.animateScrollToItem(0)
                                    followLatest = true
                                }
                            },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
                        ) { Icon(Icons.Rounded.KeyboardArrowDown, "跳到最新消息") }
                    }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideBySide = maxWidth >= 480.dp && maxHeight < 300.dp && !typing
        val small = maxHeight < 210.dp && !sideBySide
        val minimal = maxHeight < 113.dp || small
        val controls: @Composable () -> Unit = {
            fun startTyping() { typing = true }
            if (typing && online) {
                MessageEditor(
                    draft, sending, onChange = { draft = it }, onSend = ::send,
                    onVoiceMode = { typing = false }, onTools = onOpenTools
                )
            } else if (minimal && online) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MoreActions(!isTransmitting, onOpenTools, ::startTyping, onSendLocation)
                    TalkKey(
                        true, isTransmitting, hasMicrophone, onRequestMicrophone,
                        onPressPtt, onReleasePtt, Modifier.weight(1f), compact = true, signal = signal
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                        .padding(top = 6.dp, bottom = if (compact) 7.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
                ) {
                    if (online) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ComposerAction(Icons.Outlined.GridView, "工具", !isTransmitting, onOpenTools)
                            ComposerAction(Icons.Outlined.Keyboard, "文字", !isTransmitting, ::startTyping)
                            ComposerAction(Icons.Outlined.LocationOn, "位置", !isTransmitting, onSendLocation)
                        }
                    } else if (messages.isNotEmpty()) {
                        TextButton(onClick = onOpenServers, modifier = Modifier.fillMaxWidth()) {
                            Text("前往服务器")
                            Icon(Icons.Rounded.ChevronRight, null)
                        }
                    }
                    if (online || !minimal) {
                        TalkKey(
                            online, isTransmitting, hasMicrophone, onRequestMicrophone,
                            onPressPtt, onReleasePtt, compact = compact, signal = signal
                        )
                    }
                }
            }
        }
        if (sideBySide && online) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                history(Modifier.weight(1f).fillMaxHeight(), true)
                VerticalDivider()
                Box(Modifier.fillMaxWidth(0.46f)) { controls() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                history(Modifier.weight(1f).fillMaxWidth(), small)
                controls()
            }
        }
    }
}

@Composable
private fun MoreActions(
    enabled: Boolean, tools: () -> Unit, keyboard: () -> Unit, location: () -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) {
            Icon(Icons.Rounded.MoreHoriz, "更多操作", tint = BrandPurple)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf("工具" to tools, "文字" to keyboard, "位置" to location).forEach { (title, action) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { open = false; action() })
            }
        }
    }
}

@Composable
private fun EmptyConversation(online: Boolean, onOpenServers: () -> Unit, compact: Boolean) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (!compact) {
            Box(Modifier.size(72.dp).clip(CircleShape).background(SurfaceElevated),
                contentAlignment = Alignment.Center) {
                Icon(
                    if (online) Icons.Outlined.GraphicEq else Icons.Outlined.CellTower,
                    null, Modifier.size(36.dp), tint = BrandPurple
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        Text(
            if (online) "等待第一条通联" else "连接后即可对讲",
            color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        if (online) {
            Text("按住下方话键说话，松开结束", fontSize = 14.sp, color = TextSecondary)
        } else {
            FilledTonalButton(onClick = onOpenServers, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("前往服务器")
                Icon(Icons.Rounded.ChevronRight, null)
            }
        }
    }
}

@Composable
private fun RowScope.ComposerAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val tint = if (enabled) Color(0xFF51216D) else TextSecondary
    BoxWithConstraints(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(SurfaceElevated)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        val showIcon = maxWidth >= 32.dp + 32.dp * LocalDensity.current.fontScale
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showIcon) {
                Icon(icon, null, Modifier.size(23.dp), tint = tint)
                Spacer(Modifier.width(7.dp))
            }
            Text(label, color = tint, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
        }
    }
}

@Composable
private fun MessageEditor(
    draft: String, sending: Boolean, onChange: (String) -> Unit,
    onSend: () -> Unit, onVoiceMode: () -> Unit, onTools: () -> Unit
) {
    val focus = remember { FocusRequester() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onVoiceMode) { Icon(Icons.Rounded.Mic, "返回对讲", tint = BrandPurple) }
        OutlinedTextField(
            value = draft, onValueChange = onChange,
            modifier = Modifier.weight(1f).focusRequester(focus),
            placeholder = { Text("输入消息", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            singleLine = true, shape = RoundedCornerShape(20.dp),
            trailingIcon = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 320) {{
                IconButton(onClick = onTools) { Icon(Icons.Outlined.GridView, "发送工具") }
            }} else null
        )
        FilledIconButton(onClick = onSend, enabled = draft.isNotBlank() && !sending) {
            Icon(Icons.AutoMirrored.Rounded.Send, "发送")
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
internal fun MessageBubble(
    message: TextMessage,
    onReplayVoice: (String) -> Unit,
    playingVoiceClipId: String?,
    showServer: Boolean
) {
    val self = message.isSelf
    val voice = message.type == MessageType.VOICE
    val envelope = remember(message.voiceClipId) {
        if (voice && message.voiceClipId.isNotBlank()) VoiceClipStore.get(message.voiceClipId)
            ?.let { VoiceClipStore.envelopeOf(it, 15) }
        else null
    }
    val canPlay = envelope != null
    val playing = canPlay && message.voiceClipId == playingVoiceClipId
    val time = message.timestamp.take(5)
    val meta = remember(message, showServer) {
        listOfNotNull(
            message.serverName.takeIf { showServer && it.isNotBlank() },
            DevModel.name(message.devModel).takeIf { !self && it.isNotBlank() },
            "DMR ${message.dmrId}".takeIf { !self && message.dmrId > 0 },
            message.mdcLabel?.takeIf { it.isNotBlank() }
        ).joinToString("  ·  ")
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (self) Alignment.End else Alignment.Start) {
        if (!self) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    message.callsign.ifEmpty { "未知呼号" } + if (message.ssid > 0) "-${message.ssid}" else "",
                    Modifier.weight(1f, fill = false), fontSize = 16.sp, lineHeight = 21.sp,
                    fontWeight = FontWeight.Bold, color = BrandPurple, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(10.dp))
                Text(time, fontSize = 14.sp, lineHeight = 18.sp, color = TextSecondary, fontWeight = FontWeight.Medium)
            }
        }
        if (meta.isNotEmpty()) {
            Text(meta, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        if (!self || meta.isNotEmpty()) Spacer(Modifier.height(5.dp))
        Box(
            Modifier.widthIn(max = if (voice) 266.dp else 310.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(if (self) MessageGradient else SolidColor(Color(0xFFF2E9FB)))
                .then(
                    if (canPlay) Modifier.clickable(
                        role = Role.Button, onClickLabel = if (playing) "停止回放" else "回放语音"
                    ) { onReplayVoice(message.voiceClipId) } else Modifier
                ).padding(horizontal = 14.dp, vertical = if (voice) 8.dp else 10.dp)
        ) {
            when (message.type) {
                MessageType.VOICE -> VoiceClip(message, envelope, playing)
                MessageType.LOCATION -> LocationBubbleContent(message.content, self)
                MessageType.TEXT -> Text(
                    message.content, color = if (self) TextOnPrimary else TextPrimary,
                    fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium
                )
            }
        }
        if (self) {
            Text(time, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp, end = 4.dp))
        }
    }
}

@Composable
private fun VoiceClip(message: TextMessage, envelope: List<Float>?, playing: Boolean) {
    val seconds = (message.voiceDurationMs + 999) / 1000
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (envelope == null) {
            Icon(Icons.Outlined.History, null, tint = TextSecondary)
            Text("语音已过期", Modifier.weight(1f), fontSize = 14.sp, color = TextSecondary)
        } else {
            Box(Modifier.size(34.dp).clip(CircleShape).background(BrandViolet),
                contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    if (playing) "停止回放" else "回放语音", tint = Color.White)
            }
            Box(Modifier.weight(1f)) {
                EnvelopeBars(envelope, Modifier.widthIn(max = 108.dp).fillMaxWidth().height(26.dp))
            }
        }
        Text("$seconds″", color = Color(0xFF4B2065), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        if (LocalDensity.current.fontScale <= 1.45f) {
            Text(
                if (message.opus) stringResource(R.string.codec_opus) else stringResource(R.string.codec_g711), color = Color(0xFF5F3E74),
                fontSize = 12.sp, lineHeight = 16.sp,
                modifier = Modifier.clip(CircleShape).background(Color(0xFFE8D8F4))
                    .padding(vertical = 2.dp, horizontal = 8.dp)
            )
        }
    }
}

private val coordinatePattern = Regex("(-?\\d+(?:\\.\\d+)?)[,\\s，]+(-?\\d+(?:\\.\\d+)?)")

@Composable
private fun LocationBubbleContent(content: String, self: Boolean) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val point = remember(content) {
        coordinatePattern.find(content)?.destructured?.let { (lat, lng) -> "$lat, $lng" }
    }
    val ink = if (self) TextOnPrimary else BrandPurple
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.LocationOn, null, tint = ink)
            Text("位置分享", color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Text(point ?: content, color = ink, fontSize = 14.sp)
        if (point != null) {
            Row {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(point))
                    Toast.makeText(context, "已复制坐标", Toast.LENGTH_SHORT).show()
                }) { Text("复制", color = ink) }
                TextButton(onClick = {
                    val coords = point.replace(" ", "")
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, "geo:$coords?q=$coords".toUri()))
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(context, "未找到地图应用", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("地图", color = ink) }
            }
        }
    }
}

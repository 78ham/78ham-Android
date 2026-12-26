package com.ham78.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ham78.app.network.ApiClient
import com.ham78.app.network.LiveSpeaker
import com.ham78.app.network.ServerConnection
import com.ham78.app.ui.theme.Background
import com.ham78.app.ui.theme.BrandPurple
import com.ham78.app.ui.theme.Connected
import com.ham78.app.ui.theme.Divider
import com.ham78.app.ui.theme.SurfaceCard
import com.ham78.app.ui.theme.SurfaceElevated
import com.ham78.app.ui.theme.TextPrimary
import com.ham78.app.ui.theme.TextSecondary

internal fun List<ApiClient.RoomInfo>.matchingRooms(query: String): List<ApiClient.RoomInfo> {
    val q = query.trim()
    return if (q.isEmpty()) this else filter { it.name.contains(q, ignoreCase = true) || it.id.toString().contains(q) }
}

@Composable
fun ChannelScreen(
    serverConnections: List<ServerConnection>,
    roomLists: Map<String, List<ApiClient.RoomInfo>>,
    listenRooms: Map<String, Int>,
    loading: Set<String>,
    failures: Set<String>,
    onJoinRoom: (String, Int) -> Unit,
    onListen: (String, Int) -> Unit,
    onStopListen: (String) -> Unit,
    onRefresh: (String) -> Unit,
    liveSpeakers: List<LiveSpeaker>,
    onOpenGroup: (ServerConnection) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var collapsed by rememberSaveable { mutableStateOf(listOf<String>()) }
    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()
    var editing by remember { mutableStateOf(false) }
    val servers = serverConnections.filter { it.isOnline }.sortedByDescending { it.isActive }
    val visible = remember(roomLists, query) { roomLists.mapValues { it.value.matchingRooms(query) } }
    val count = servers.sumOf { visible[it.serverId].orEmpty().size }

    val emptyResult = query.isNotBlank() && count == 0 && loading.isEmpty() && failures.isEmpty()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    ) {
        item("title") {
            if (!editing && query.isBlank()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("频道", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 24.sp)
                        Text("${servers.size} 台服务器在线  ·  $count 个频道", color = TextSecondary, fontSize = 13.sp)
                    }
                    IconButton(onClick = { servers.forEach { onRefresh(it.serverId) } }, enabled = servers.isNotEmpty()) {
                        Icon(Icons.Rounded.Refresh, "刷新全部频道")
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (servers.isNotEmpty()) {
                OutlinedTextField(
                    value = query, onValueChange = {
                        query = it
                        listState.requestScrollToItem(0)
                    },
                    modifier = Modifier.fillMaxWidth().onFocusChanged { editing = it.isFocused },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    shape = RoundedCornerShape(18.dp), singleLine = true,
                    placeholder = { Text("搜索频道名称或 ID", maxLines = 1, fontSize = 15.sp) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = if (query.isNotEmpty()) {{
                        IconButton(onClick = { query = ""; focus.clearFocus() }) { Icon(Icons.Rounded.Close, "清空搜索") }
                    }} else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = SurfaceCard, unfocusedBorderColor = Divider
                    )
                )
            }
            if (emptyResult) {
                Text("没有找到匹配的频道", Modifier.padding(top = 10.dp), fontSize = 14.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
        }
        if (servers.isEmpty()) {
            item {
                Text("连接服务器后即可选择频道", Modifier.fillMaxWidth().padding(vertical = 22.dp),
                    color = TextSecondary)
            }
        }
        servers.forEach { server ->
            val id = server.serverId
            val choices = visible[id].orEmpty()
            val searching = query.isNotBlank()
            if (searching && choices.isEmpty() && id !in loading && id !in failures) return@forEach
            val expanded = searching || id !in collapsed
            item("heading:$id") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !searching, role = Role.Button) {
                                collapsed = if (expanded) collapsed + id else collapsed - id
                            }.heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!searching) {
                            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                if (expanded) "收起" else "展开", tint = TextSecondary)
                        }
                        Text(
                            server.name, Modifier.weight(1f), color = TextPrimary, fontWeight = FontWeight.Bold,
                            fontSize = 15.sp, overflow = TextOverflow.Ellipsis, maxLines = 1
                        )
                    }
                    TextButton(onClick = { onOpenGroup(server) }) { Text("群组详情", fontSize = 13.sp) }
                    IconButton(onClick = { onRefresh(id) }, enabled = id !in loading) {
                        if (id in loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Refresh, "刷新${server.name}频道", tint = BrandPurple)
                    }
                }
                if (id in failures) RetryRooms { onRefresh(id) }
            }
            if (expanded) {
                items(choices, key = { "room:$id:${it.id}" }) { room ->
                    val current = server.isActive && server.currentRoomId == room.id
                    val listening = listenRooms[id] == room.id
                    RoomRow(
                        room = room, current = current, listening = listening,
                        speaker = liveSpeakers.find { it.serverId == id && it.roomId == room.id },
                        onSelect = {
                            focus.clearFocus()
                            onJoinRoom(id, room.id)
                        },
                        onListen = if (server.isActive) null else ({
                            if (listening) onStopListen(id) else onListen(id, room.id)
                        })
                    )
                }
            }
        }
    }
}

@Composable
private fun RoomRow(
    room: ApiClient.RoomInfo,
    current: Boolean,
    listening: Boolean = false,
    speaker: LiveSpeaker? = null,
    onSelect: () -> Unit,
    onListen: (() -> Unit)? = null
) {
    val ink = if (current) BrandPurple else TextPrimary
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(16.dp))
            .background(if (current) SurfaceElevated else if (listening) SurfaceCard else Background)
            .clickable(role = Role.Button, onClickLabel = "加入${room.name}", onClick = onSelect)
            .heightIn(min = 66.dp).padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (current) BrandPurple else SurfaceCard),
            contentAlignment = Alignment.Center) {
            Icon(
                if (current) Icons.Rounded.Mic else if (listening) Icons.Outlined.Headphones else Icons.Outlined.Groups,
                null, Modifier.size(22.dp), tint = if (current) Background else BrandPurple
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(room.name.ifBlank { "频道 ${room.id}" }, color = ink, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
            Text(
                "ID ${room.id}" + if (room.memberCount > 0) "  ·  ${room.memberCount} 位成员" else "",
                color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (speaker != null) {
                Text("${speaker.callsign} 正在说话", color = Connected, fontSize = 13.sp, maxLines = 1)
            }
        }
        when {
            current -> Text("当前", color = BrandPurple, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp), fontSize = 14.sp)
            onListen != null -> TextButton(onClick = onListen) {
                Text(if (listening) "停听" else "只听", fontSize = 14.sp)
            }
            else -> Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary)
        }
    }
}

@Composable
private fun RetryRooms(onRetry: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("频道加载失败", Modifier.weight(1f), color = TextSecondary)
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelPickerSheet(
    serverName: String,
    rooms: List<ApiClient.RoomInfo>,
    currentRoomId: Int,
    isLoading: Boolean,
    failed: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
    onOpenAll: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Background
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("切换频道", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Text(serverName, Modifier.padding(vertical = 6.dp), fontSize = 14.sp,
                color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (failed) RetryRooms(onRetry)
            if (isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 440.dp)) {
                items(rooms, key = { it.id }) { room ->
                    val current = room.id == currentRoomId
                    RoomRow(room, current, onSelect = { if (current) onDismiss() else onPick(room.id) })
                }
            }
            HorizontalDivider(color = Divider)
            TextButton(onClick = onOpenAll, modifier = Modifier.fillMaxWidth()) { Text("查看全部频道") }
        }
    }
}

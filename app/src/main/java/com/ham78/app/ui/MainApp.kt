package com.ham78.app.ui

import android.Manifest
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ham78.app.data.ServerConfig
import com.ham78.app.data.SettingsRepository
import com.ham78.app.network.*
import com.ham78.app.service.TalkService
import com.ham78.app.ui.screens.*
import com.ham78.app.ui.theme.Background
import com.ham78.app.ui.theme.BrandPurple
import com.ham78.app.ui.theme.TextPrimary
import com.ham78.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed class Detail(val title: String) {
    data object Settings : Detail("设置")
    data object Devices : Detail("我的设备")
    data object Monitor : Detail("实时监听")
    data class Group(val host: String, val id: Int, val name: String) : Detail("群组详情")
    data class At(val device: ApiClient.ManagedDevice) : Detail("AT 指令")
    data class DeviceSettings(val device: ApiClient.ManagedDevice) : Detail("设备设置")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainApp(
    talkService: TalkService,
    hasMicrophone: Boolean,
    onRequestMicrophone: () -> Unit,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val repository = remember { SettingsRepository(context) }
    val settings by repository.settings.collectAsState()
    val servers by talkService.serverConnections.collectAsState()
    val activeId by talkService.activeServerId.collectAsState()
    val transmitting by talkService.transmittingState.collectAsState()
    val signal by talkService.sendingSignal.collectAsState()
    val speakers by talkService.liveSpeakers.collectAsState()
    val listen by talkService.listenRooms.collectAsState()
    var selected by rememberSaveable { mutableStateOf(Destination.TALK) }
    var stack by remember { mutableStateOf<List<Detail>>(emptyList()) }
    val detail = stack.lastOrNull()
    val stateHolder = rememberSaveableStateHolder()
    var showRooms by remember(activeId) { mutableStateOf(false) }
    var showMembers by remember(activeId) { mutableStateOf(false) }
    var showTools by remember(activeId) { mutableStateOf(false) }
    var requestedLocation by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var tuning by remember { mutableStateOf(false) }
    var rooms by remember { mutableStateOf<Map<String, List<ApiClient.RoomInfo>>>(emptyMap()) }
    var loading by remember { mutableStateOf(setOf<String>()) }
    var failures by remember { mutableStateOf(setOf<String>()) }
    val rawServer = servers.find { it.serverId == activeId }
    val active = if (rawServer != null && rawServer.currentGroupName.isBlank()) {
        val title = rooms[activeId]?.find { it.id == rawServer.currentRoomId }?.name.orEmpty()
        rawServer.copy(currentGroupName = title)
    } else rawServer
    val online = active?.isOnline == true
    var confirmLocation by remember(activeId, active?.currentRoomId) { mutableStateOf(false) }
    val host = active?.serverHost.orEmpty()
    val keyboard = WindowInsets.isImeVisible
    val live = speakers.values.filter { it.serverId == activeId || it.serverId in listen }
    val speaker = live.firstOrNull { it.serverId == activeId } ?: live.firstOrNull()

    fun note(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun go(tab: Destination) {
        stack = emptyList()
        selected = tab
    }
    fun back() {
        if (stack.isNotEmpty()) stack = stack.dropLast(1) else selected = Destination.TALK
    }
    BackHandler(detail != null || selected != Destination.TALK) { back() }

    fun loadRooms(id: String) {
        if (id in loading) return
        loading += id
        failures -= id
        scope.launch {
            try {
                val result = talkService.loadRoomList(id)
                if (talkService.serverConnections.value.none { it.serverId == id && it.isOnline }) return@launch
                result.fold(onSuccess = { list ->
                    val lobby = ApiClient.RoomInfo(id = 0, name = LOBBY_NAME)
                    val all = (if (list.none { it.id == 0 }) listOf(lobby) + list else list)
                    rooms += id to all.distinctBy { it.id }
                }, onFailure = { failures += id })
            } finally {
                loading -= id
            }
        }
    }
    val connectedIds = servers.filter { it.isOnline }.map { it.serverId }.toSet()
    LaunchedEffect(connectedIds) {
        rooms = rooms.filterKeys { it in connectedIds }
        failures = failures.intersect(connectedIds)
        connectedIds.filterNot { it in rooms }.forEach { loadRooms(it) }
    }
    fun tune(id: String, room: Int, receiveOnly: Boolean = false) {
        if (tuning) return
        if (transmitting || signal != null) {
            note(if (transmitting) "请先松开话键" else "请等待信号发送完成")
            return
        }
        tuning = true
        scope.launch {
            try {
                val ok = if (receiveOnly) talkService.listenRoom(id, room) else talkService.joinRoom(id, room)
                if (!ok) note("换台失败，请检查连接后重试")
                else if (!receiveOnly) {
                    showRooms = false
                    go(Destination.TALK)
                }
            } finally {
                tuning = false
            }
        }
    }
    fun connect(config: ServerConfig) {
        scope.launch {
            if (!talkService.connectToServer(config)) note("连接失败，请检查地址和账号")
        }
    }
    fun press(): Boolean {
        if (tuning || !online || transmitting || !hasMicrophone) return false
        val ok = talkService.startTransmitting()
        if (!ok) note("未能发射，请检查麦克风和连接")
        return ok
    }
    fun showAccountPage(page: Detail) {
        if (online) stack = stack + page else note("请先连接服务器")
    }

    var avatarTick by remember { mutableIntStateOf(0) }
    val localAvatar = remember(avatarTick) { avatarFile(context).takeIf { it.isFile && it.length() > 0 } }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val data = withContext(Dispatchers.IO) {
                runCatching {
                    val file = compressJpeg(context, uri, avatarFile(context))
                    "data:image/jpeg;base64," + Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                }.getOrNull()
            }
            if (data == null) {
                note("图片读取失败")
            } else {
                avatarTick++
                val user = active?.userInfo
                if (online && user != null && ApiClient.updateAvatar(host, user, data).isFailure) {
                    note("头像已保存在本机，服务器更新失败")
                }
            }
        }
    }
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val target = requestedLocation
        requestedLocation = null
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true && target != null) {
            scope.launch { talkService.uploadLocation(target.first, target.second) }
        } else note("未获得精确位置权限，没有发送位置")
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .imePadding()
    ) {
        val compact = maxHeight < 740.dp || LocalDensity.current.fontScale > 1.25f
        val isTalk = selected == Destination.TALK
        val veryShort = maxHeight < 480.dp
        Scaffold(
            modifier = Modifier.widthIn(max = 720.dp).align(Alignment.TopCenter),
            contentWindowInsets = WindowInsets(0),
            containerColor = Background,
            topBar = {
                if (detail != null) {
                    DetailHeader(detail.title, ::back)
                } else if (!keyboard || maxHeight >= (if (isTalk) 190.dp else 320.dp)) {
                    StationHeader(
                        active ?: servers.firstOrNull { it.connectionState == ConnectionState.CONNECTING },
                        transmitting, speaker?.callsign, compact || !isTalk || keyboard,
                        showStatus = isTalk && !veryShort && !keyboard, tuning = tuning,
                        onOpenChannels = {
                            if (online) {
                                if (activeId !in rooms) loadRooms(activeId)
                                showRooms = true
                            } else go(Destination.SERVERS)
                        },
                        onOpenMembers = { showMembers = true },
                        onSettings = { stack = listOf(Detail.Settings) }, signal = signal
                    )
                } else {
                    Spacer(Modifier.statusBarsPadding())
                }
            },
            bottomBar = {
                if (!keyboard && detail == null) {
                    Column(Modifier.fillMaxWidth()) {
                        if (!isTalk && online && !veryShort) {
                            TalkKey(
                                online, transmitting, hasMicrophone, onRequestMicrophone,
                                ::press, talkService::stopTransmitting,
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                compact = true, channel = channelName(active), signal = signal
                            )
                        }
                        RadioNavigation(selected, compact, ::go)
                    }
                } else if (!keyboard) Spacer(Modifier.navigationBarsPadding())
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                val names = rooms[activeId].orEmpty().associate { it.id to it.name } + (0 to LOBBY_NAME)
                when (detail) {
                    Detail.Settings -> stateHolder.SaveableStateProvider("settings") {
                        SettingsScreen(
                            active = active, onLogout = onLogout, avatarUrl = active?.userInfo?.avatar.orEmpty(),
                            localAvatar = localAvatar, onChangeAvatar = { avatarPicker.launch("image/*") },
                            onOpenDevices = { showAccountPage(Detail.Devices) },
                            onOpenGroup = {
                                if (active == null) note("请先连接服务器")
                                else showAccountPage(Detail.Group(host, active.currentRoomId, channelName(active)))
                            },
                            onOpenMonitor = { showAccountPage(Detail.Monitor) }
                        )
                    }
                    Detail.Devices -> MyDevicesScreen(
                        host, names, onOpenAt = { stack = stack + Detail.At(it) },
                        onOpenSettings = { stack = stack + Detail.DeviceSettings(it) }
                    )
                    is Detail.At -> DeviceAtScreen(host, detail.device)
                    is Detail.DeviceSettings -> DeviceSettingsScreen(host, detail.device)
                    is Detail.Group -> GroupDetailScreen(detail.host, detail.id, detail.name)
                    Detail.Monitor -> MonitorScreen(
                        host, ApiClient.getTokenForServer(host), active?.callsign.orEmpty(), active?.currentRoomId ?: 0,
                        onJoin = { tune(activeId, it) }
                    )
                    null -> stateHolder.SaveableStateProvider(selected.name) {
                        when (selected) {
                            Destination.TALK -> {
                                val messages by talkService.textMessages.collectAsState()
                                val playing by talkService.playingVoiceClipId.collectAsState()
                                PttScreen(
                                    activeServer = active, isTransmitting = transmitting, messages = messages,
                                    onSendMessage = talkService::sendTextMessageToActive,
                                    onSendLocation = { confirmLocation = true }, onPressPtt = ::press,
                                    onReleasePtt = talkService::stopTransmitting,
                                    hasMicrophone = hasMicrophone, onRequestMicrophone = onRequestMicrophone,
                                    onOpenTools = { showTools = true }, onOpenServers = { go(Destination.SERVERS) },
                                    onOpenListen = { go(Destination.CHANNELS) },
                                    onReplayVoice = talkService::replayVoice, playingVoiceClipId = playing,
                                    listenLines = listen.map { (id, room) ->
                                        val name = servers.find { it.serverId == id }?.name.orEmpty()
                                        val title = rooms[id]?.find { it.id == room }?.name ?: "频道 $room"
                                        "$name · $title"
                                    },
                                    liveLines = live.map { it.describe(rooms[it.serverId].orEmpty()) },
                                    compact = compact, multiServer = servers.size > 1, signal = signal
                                )
                            }
                            Destination.CHANNELS -> ChannelScreen(
                                serverConnections = servers, roomLists = rooms, listenRooms = listen,
                                onJoinRoom = { id, room -> tune(id, room) },
                                onListen = { id, room -> tune(id, room, true) },
                                onStopListen = { id ->
                                    scope.launch { if (!talkService.stopListening(id)) note("停听失败，请重试") }
                                },
                                onRefresh = ::loadRooms, liveSpeakers = speakers.values.toList(),
                                loading = loading, failures = failures,
                                onOpenGroup = {
                                    stack = listOf(Detail.Group(it.serverHost, it.currentRoomId, channelName(it)))
                                }
                            )
                            Destination.SERVERS -> ServerScreen(
                                serverConnections = servers, savedServers = settings.servers, activeServerId = activeId,
                                onConnect = ::connect, onDisconnect = { id ->
                                    scope.launch { talkService.disconnectFromServer(id) }
                                },
                                onSwitchActive = { id ->
                                    servers.find { it.serverId == id }?.let { tune(id, it.currentRoomId) }
                                },
                                onAddServer = { config ->
                                    repository.addServer(config)
                                    connect(config)
                                },
                                onRemoveServer = repository::removeServer
                            )
                        }
                    }
                }
            }
        }
    }
    if (online) {
        if (showRooms) ChannelPickerSheet(
            serverName = active.name, rooms = rooms[activeId].orEmpty(), currentRoomId = active.currentRoomId,
            isLoading = activeId in loading, failed = activeId in failures, onRetry = { loadRooms(activeId) },
            onDismiss = { showRooms = false }, onPick = { tune(activeId, it) },
            onOpenAll = { showRooms = false; go(Destination.CHANNELS) }
        )
        if (showMembers) MemberSheet(active, { showMembers = false }) {
            showMembers = false
            stack = listOf(Detail.Group(host, active.currentRoomId, channelName(active)))
        }
        if (showTools) TransmitToolsDialog(
            talkService, channelName(active), hasMicrophone, onRequestMicrophone,
            onDismiss = { showTools = false }
        )
        if (confirmLocation) AlertDialog(
            onDismissRequest = { confirmLocation = false },
            title = { Text("分享当前位置？") },
            text = { Text("将精确位置发送到「${channelName(active)}」，该频道的成员可以查看坐标。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLocation = false
                    requestedLocation = activeId to active.currentRoomId
                    locationPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.ACCESS_FINE_LOCATION))
                }) { Text("发送位置") }
            },
            dismissButton = { TextButton(onClick = { confirmLocation = false }) { Text("取消") } }
        )
    }
}

private fun LiveSpeaker.describe(rooms: List<ApiClient.RoomInfo>): String {
    val room = rooms.firstOrNull { it.id == roomId }?.name ?: "频道 $roomId"
    return listOfNotNull(
        room, DevModel.who(callsign, ssid, devModel), "${(durationMs + 999) / 1000}″",
        if (opus) "Opus" else "G.711", "DMR $dmrId".takeIf { dmrId > 0 }, mdcLabel.ifBlank { null }
    ).joinToString(" · ")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemberSheet(server: ServerConnection, onDismiss: () -> Unit, onDetails: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Background) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 18.dp)) {
            Text(channelName(server), fontSize = 21.sp, color = TextPrimary, fontWeight = FontWeight.Bold)
            Text("${server.onlineCount} 台设备在线", color = TextSecondary, modifier = Modifier.padding(vertical = 8.dp))
            LazyColumn(Modifier.heightIn(max = 400.dp).weight(1f, fill = false)) {
                items(server.onlineDevices) { device ->
                    Text(
                        DevModel.who(device.callsign, device.ssid, device.devModel) +
                            if (device.dmrId != 0) "   DMR ${device.dmrId}" else "",
                        color = TextPrimary, fontSize = 15.sp,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
                    )
                }
            }
            TextButton(onClick = onDetails, modifier = Modifier.fillMaxWidth()) {
                Text("查看群组详情", color = BrandPurple)
            }
        }
    }
}

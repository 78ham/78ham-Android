package com.ham78.app.network

import com.ham78.app.util.AppLog
import com.ham78.app.data.ServerConfig
import com.ham78.app.audio.AudioManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 多服务器连接管理器
 * 支持同时连接多个服务器，管理活跃服务器切换
 */
class MultiServerManager(private val audioManagerFactory: (UdpClient) -> AudioManager) {

    companion object {
        private const val TAG = "MultiServerManager"
        private const val VOICE_SESSION_GAP_MS = 1200L
        private const val REFRESH_INTERVAL_MS = 5000L

        /** 同一发送者位置包入库的最小间隔（毫秒）：防止坐标刷屏 */
        private const val LOC_THROTTLE_MS = 60_000L

        /** 单段语音会话 PCM 上限：8kHz/16bit ≈ 16KB/秒，60 秒 ≈ 960KB。
         *  连续讲话不设上限时，30 分钟能占近 30MB，多服务器并发直接 OOM。 */
        private const val MAX_SESSION_PCM_BYTES = 16_000 * 60
    }

    private val _transmittingState = MutableStateFlow(false)
    val transmittingState: StateFlow<Boolean> = _transmittingState.asStateFlow()

    private val _sendingSignal = MutableStateFlow<String?>(null)
    val sendingSignal: StateFlow<String?> = _sendingSignal.asStateFlow()

    private val _receivingState = MutableStateFlow(false)
    val receivingState: StateFlow<Boolean> = _receivingState.asStateFlow()

    // 每台服务器同时只有一个人在说话。身份没变时不写这份状态，避免每个语音包都刷新界面
    private val _liveSpeakers = MutableStateFlow<Map<String, LiveSpeaker>>(emptyMap())
    val liveSpeakers: StateFlow<Map<String, LiveSpeaker>> = _liveSpeakers.asStateFlow()

    private val _playingVoiceClipId = MutableStateFlow<String?>(null)
    val playingVoiceClipId: StateFlow<String?> = _playingVoiceClipId.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var audioStateJob: Job? = null
    private val tuning = Mutex()

    data class ServerResources(
        val udpClient: UdpClient,
        val audioManager: AudioManager,
        var refreshJob: Job? = null,
        var linkJob: Job? = null,
        var voiceSessionJob: Job? = null,
        var loginToken: String = "",
        var userInfo: ApiClient.UserInfo? = null,
        @Volatile var deviceData: ApiClient.DeviceData? = null
    )

    private val connections = java.util.concurrent.ConcurrentHashMap<String, ServerResources>()
    private val connectionStates = java.util.concurrent.ConcurrentHashMap<String, ServerConnection>()
    // 同一服务器的连接与断开必须始终拿同一把锁，断开时不能删除仍有等待者的锁。
    private val connectMutexes = Array(32) { Mutex() }
    private fun connectionMutex(id: String) = connectMutexes[id.hashCode() and (connectMutexes.size - 1)]

    /** 一段已结束语音会话的快照：在 voiceLock 内产出，回调一律在锁外执行 */
    private class VoiceFlush(
        val callsign: String,
        val ssid: Int,
        val devModel: Int,
        val dmrId: Int,
        val opus: Boolean,
        val mdcLabel: String,
        val pcm: ByteArray
    )

    // 当前音频编码，新连接与已有连接共用
    @Volatile
    private var currentCodec = com.ham78.app.data.AudioCodec.G711
    @Volatile
    private var currentVolume = 100
    @Volatile
    private var currentGain = 1.0f

    /** 应用新的音频编码到所有连接（含后续新建的连接） */
    fun setAudioCodec(codec: com.ham78.app.data.AudioCodec) {
        if (currentCodec == codec) return
        currentCodec = codec
        connections.values.forEach { it.audioManager.setCodec(codec) }
        AppLog.d(TAG, "Audio codec switched to $codec for ${connections.size} connections")
    }

    /** 应用新的音量到所有连接 */
    fun setAudioVolume(volume: Int) {
        currentVolume = volume
        connections.values.forEach { it.audioManager.setVolume(volume) }
    }

    /** 应用新的音频增益到所有连接 */
    fun setAudioGain(gain: Float) {
        currentGain = gain
        connections.values.forEach { it.audioManager.setGain(gain) }
    }

    private val _serverConnections = MutableStateFlow<List<ServerConnection>>(emptyList())
    val serverConnections: StateFlow<List<ServerConnection>> = _serverConnections.asStateFlow()

    // 收听中的房间：serverId → 房间 ID。收听=只收不播，与"当前房间"（可发可收）并存；
    // 所有已收听房间的语音都会解码播放和计入消息流，不只限当前选中服务器
    private val _listenRooms = MutableStateFlow<Map<String, Int>>(emptyMap())
    val listenRooms: StateFlow<Map<String, Int>> = _listenRooms.asStateFlow()

    private val _activeServerId = MutableStateFlow("")
    val activeServerId: StateFlow<String> = _activeServerId.asStateFlow()

    var onTextMessageReceived: ((serverId: String, callsign: String, ssid: Int, content: String, timestamp: String, devModel: Int, dmrId: Int) -> Unit)? = null
    var onVoiceReceived: ((serverId: String, callsign: String, ssid: Int, clipId: String, durationMs: Long, devModel: Int, dmrId: Int, opus: Boolean, mdcLabel: String) -> Unit)? = null

    internal fun preferOnStartup(server: ServerConfig) {
        _activeServerId.compareAndSet("", server.id.ifEmpty { "${server.host}:${server.port}" })
    }

    fun getActiveConnection(): ServerResources? {
        val activeId = _activeServerId.value
        return if (activeId.isNotEmpty()) connections[activeId] else null
    }

    fun getActiveServerConnection(): ServerConnection? {
        val activeId = _activeServerId.value
        return if (activeId.isNotEmpty()) connectionStates[activeId] else null
    }

    fun getConnection(serverId: String): ServerResources? = connections[serverId]

    suspend fun connectToServer(config: ServerConfig, preferredSsid: Int = 179): Boolean = withContext(Dispatchers.IO) {
        val serverId = config.id.ifEmpty { "${config.host}:${config.port}" }
        // 同一服务器同时只允许一个连接流程（自动重连/手动点击/服务启动可能并发触发）
        connectionMutex(serverId).withLock {
            if (connectionStates[serverId]?.isOnline == true) return@withLock true
            try {
                connectToServerLocked(serverId, config, preferredSsid.coerceIn(1, 255))
            } catch (e: CancellationException) {
                withContext(NonCancellable) { disconnectLocked(serverId) }
                throw e
            }
        }
    }

    private suspend fun connectToServerLocked(serverId: String, config: ServerConfig, preferredSsid: Int): Boolean {
        if (connections.containsKey(serverId)) {
            disconnectLocked(serverId)
        }

        AppLog.d(TAG, "Connecting to server: ${config.name} (${config.host}:${config.port})")

        val udpClient = UdpClient()
        val audioManager = audioManagerFactory(udpClient)
        audioManager.setCodec(currentCodec)
        audioManager.setVolume(currentVolume)
        audioManager.setGain(currentGain)
        val resources = ServerResources(udpClient = udpClient, audioManager = audioManager)

        // 先发布完整身份。否则 UDP 初始 DISCONNECTED 可能把首个连接覆盖为空 ID。
        connections[serverId] = resources
        connectionStates[serverId] = ServerConnection(
            serverId = serverId,
            name = config.displayName,
            serverHost = config.host,
            serverPort = config.port,
            ssid = preferredSsid,
            connectionState = ConnectionState.CONNECTING
        )
        setupPacketListener(serverId, resources)
        emitState()

        // 密码登录优先。OIDC 只留下 token，没有密码，用 token 直接取用户信息
        val loginResult = if (config.password.isEmpty() && !config.authToken.isNullOrEmpty()) {
            ApiClient.setTokenForServer(config.host, config.authToken)
            ApiClient.getUserInfo(config.host)
        } else {
            ApiClient.login(config.host, config.username, config.password)
        }
        return loginResult.fold(
            onSuccess = { userInfo ->
                resources.loginToken = ApiClient.getTokenForServer(config.host)
                resources.userInfo = userInfo

                updateState(serverId) {
                    it.copy(
                        isLoggedIn = true,
                        callsign = userInfo.callsign,
                        dmrId = userInfo.dmrId,
                        userInfo = userInfo,
                        connectionState = ConnectionState.CONNECTING
                    )
                }

                var deviceData: ApiClient.DeviceData? = null
                try {
                    // 按设置中的 SSID 查设备，服务器有返回值时以实际设备为准。
                    val deviceResult = ApiClient.getDevice(config.host, userInfo.callsign, preferredSsid)
                    deviceResult.getOrNull()?.let { device ->
                        resources.deviceData = device
                        deviceData = device
                        updateState(serverId) {
                            it.copy(deviceData = device, ssid = device.ssid)
                        }
                    }
                } catch (e: Exception) {
                    AppLog.w(TAG, "Failed to load device data: ${e.message}")
                }

                if (connections[serverId] !== resources || !scope.isActive) return@fold false
                val device = deviceData ?: resources.deviceData
                val serverHost = userInfo.server?.takeIf { it.isNotBlank() } ?: config.udpHost
                val port = userInfo.serverUdpPort?.takeIf { it in 1..65535 }
                    ?: userInfo.serverPort?.takeIf { it in 1..65535 } ?: config.port
                val ssid = device?.ssid?.takeIf { it in 1..255 } ?: preferredSsid
                val devModel = device?.devModel ?: 101
                val dmrId = device?.dmrId ?: userInfo.dmrId

                // DNS 解析 + socket 创建涉及网络操作，必须在 IO 线程执行，
                // 否则从主线程协程（UI 点击）发起时会抛 NetworkOnMainThreadException
                val success = withContext(Dispatchers.IO) {
                    udpClient.connect(
                        serverHost = serverHost, port = port,
                        id = dmrId, call = userInfo.callsign,
                        ssidVal = ssid, devModelVal = devModel
                    )
                }

                if (connections[serverId] !== resources || !scope.isActive) {
                    udpClient.release()
                    return@fold false
                }
                if (success) {
                    val lastRoomId = device?.groupId ?: 0
                    if (lastRoomId > 0) {
                        withContext(Dispatchers.IO) { udpClient.sendJoinRoom(lastRoomId) }
                    }
                    updateState(serverId) {
                        it.copy(connectionState = ConnectionState.CONNECTED, currentRoomId = lastRoomId)
                    }
                    if (_activeServerId.compareAndSet("", serverId) || _activeServerId.value == serverId) {
                        watchActiveAudioStates()
                    }
                    // 只在 UDP 已连接后开始收集，避免初始断开状态与登录争写。
                    resources.linkJob = scope.launch {
                        udpClient.connectionState.collect { state ->
                            if (connections[serverId] !== resources) return@collect
                            if (state != ConnectionState.CONNECTED && resources.audioManager.isTransmitting()) {
                                resources.audioManager.stopTransmitting()
                            }
                            updateState(serverId) {
                                it.copy(connectionState = state, lastInboundMs = udpClient.lastInboundMs)
                            }
                            emitState()
                        }
                    }
                    startRefreshData(serverId, resources, config.host, userInfo)
                    emitState()
                    true
                } else {
                    AppLog.e(TAG, "UDP connect failed for ${config.host}:$port")
                    disconnectLocked(serverId)
                    false
                }
            },
            onFailure = { error ->
                AppLog.e(TAG, "Login failed for ${config.host}: ${error.message}")
                disconnectLocked(serverId)
                false
            }
        )
    }

    suspend fun disconnectFromServer(serverId: String) = withContext(Dispatchers.IO) {
        connectionMutex(serverId).withLock {
            withContext(NonCancellable) { disconnectLocked(serverId) }
        }
    }

    private suspend fun disconnectLocked(serverId: String) {
        // 先从 connections 摘除：静默监护协程下一轮检查 `connections[id] !== resources`
        // 就会自行 break。随后 cancelAndJoin 等它真正退出，最后才释放资源，
        // 避免协程还在 flush 时 AudioManager 已被 release。
        val resources = connections.remove(serverId) ?: return
        resources.linkJob?.cancelAndJoin()
        resources.refreshJob?.cancelAndJoin()
        resources.voiceSessionJob?.cancelAndJoin()
        resources.udpClient.release()
        resources.audioManager.release()
        connectionStates[serverId]?.serverHost?.takeIf { it.isNotEmpty() }?.let {
            ApiClient.clearTokenForServer(it)
        }
        connectionStates.remove(serverId)
        _listenRooms.update { it - serverId }   // 断开的服务器不再有收听记录
        clearLiveSpeaker(serverId)

        if (_activeServerId.value == serverId) {
            _activeServerId.value = connectionStates.values.firstOrNull {
                it.isOnline && it.serverId !in _listenRooms.value
            }?.serverId.orEmpty()
            watchActiveAudioStates()
        }

        emitState()
        AppLog.d(TAG, "Disconnected from server: $serverId")
    }

    /**
     * 切换选中（活跃）服务器：语音收发只跟随选中服务器。
     */
    @Synchronized
    private fun switchActiveServer(serverId: String) {
        if (connectionStates[serverId]?.isOnline != true || serverId in _listenRooms.value) return
        val oldActive = _activeServerId.value
        if (oldActive.isNotEmpty() && oldActive != serverId) {
            if (isActivelyTransmitting()) return
            connections[oldActive]?.audioManager?.clearReceivingState()
            connections[oldActive]?.audioManager?.stopClip()
        }

        _activeServerId.value = serverId
        watchActiveAudioStates()

        // isActive 由 emitState 统一按 activeId 重算，无需逐个 copy
        emitState()
        AppLog.d(TAG, "Switched active server to: $serverId")
    }

    /**
     * 收发状态只跟随当前选中（活跃）连接：
     * 同一时间只与选中服务器加入的房间通话。
     */
    private fun watchActiveAudioStates() {
        audioStateJob?.cancel()
        val activeId = _activeServerId.value
        val am = connections[activeId]?.audioManager
        if (am == null) {
            _transmittingState.value = false
            _receivingState.value = false
            _playingVoiceClipId.value = null
            return
        }
        _transmittingState.value = am.isTransmitting.value
        _receivingState.value = am.isReceiving.value
        _playingVoiceClipId.value = am.currentPlayingClipId.value
        audioStateJob = scope.launch {
            launch { am.isTransmitting.collect { _transmittingState.value = it } }
            launch { am.isReceiving.collect { _receivingState.value = it } }
            launch { am.currentPlayingClipId.collect { _playingVoiceClipId.value = it } }
        }
    }

    fun sendAudioData(audioData: ByteArray, isOpus: Boolean = false) {
        val activeId = _activeServerId.value
        if (activeId.isEmpty()) return
        connections[activeId]?.udpClient?.sendAudioData(audioData, isOpus)
    }

    /** 锁定发送目标直到信号结束，避免与麦克风、另一段信号或换台交错。 */
    suspend fun transmitPcmToActive(pcm: ByteArray, target: ServerConnection, label: String? = null): Boolean {
        if (!tuning.tryLock()) return false
        try {
            val active = getActiveServerConnection() ?: return false
            if (active.serverId != target.serverId || active.currentRoomId != target.currentRoomId) return false
            val resources = connections[active.serverId] ?: return false
            if (!resources.udpClient.isConnected() || active.serverId in _listenRooms.value ||
                resources.audioManager.isTransmitting()) return false
            _sendingSignal.value = label
            return resources.audioManager.transmitPcm(pcm)
        } finally {
            _sendingSignal.value = null
            tuning.unlock()
        }
    }

    fun replayVoiceClip(pcm: ByteArray, clipId: String = "") {
        getActiveConnection()?.audioManager?.playClip(pcm, clipId)
    }

    fun stopVoiceClip() {
        getActiveConnection()?.audioManager?.stopClip()
    }

    suspend fun sendTextMessage(serverId: String, callsign: String, text: String, ssid: Int = 179, dmrId: Int = 0): Boolean {
        val resources = connections[serverId] ?: run {
            AppLog.e(TAG, "sendTextMessage: no connection for serverId=$serverId")
            return false
        }
        val udp = resources.udpClient
        if (!udp.isConnected()) {
            AppLog.e(TAG, "sendTextMessage: UDP not connected for serverId=$serverId")
            return false
        }
        val devModel = resources.deviceData?.devModel ?: 101
        val packet = Nrl21Protocol.createTextPacket(callsign, text, "text", ssid, devModel, dmrId)
        // UDP 发包是网络操作，必须在 IO 线程执行，否则主线程调用会抛 NetworkOnMainThreadException
        val sent = withContext(Dispatchers.IO) { udp.sendPacket(packet) }
        if (!sent) {
            AppLog.e(TAG, "sendTextMessage: sendPacket failed for serverId=$serverId")
        }
        return sent
    }

    suspend fun sendLocation(
        serverId: String, roomId: Int, callsign: String, latitude: Double, longitude: Double,
        ssid: Int = 179, dmrId: Int = 0
    ): Boolean = withContext(Dispatchers.IO) {
        if (!tuning.tryLock()) return@withContext false
        try {
            // 定位和授权可能耗时，发包前再次验证用户确认的目标。
            val target = getActiveServerConnection() ?: return@withContext false
            if (target.serverId != serverId || target.currentRoomId != roomId || !target.isOnline) {
                return@withContext false
            }
            val udp = connections[serverId]?.udpClient ?: return@withContext false
            val packet = Nrl21Protocol.createLocationPacket(callsign, latitude, longitude, ssid, 101, dmrId)
            udp.isConnected() && udp.sendPacket(packet)
        } finally {
            tuning.unlock()
        }
    }

    /**
     * 每台服务器只有一条 UDP 连接。「只听」只能使用另一台服务器，否则会重定向
     * 正在使用的发射链路。提交成功前保持原来的发送目标、频道名和在线名单。
     */
    suspend fun joinRoom(serverId: String, roomId: Int, asListen: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            if (!tuning.tryLock()) return@withContext false
            try {
                val resources = connections[serverId] ?: return@withContext false
                val state = connectionStates[serverId] ?: return@withContext false
                if (roomId < 0 || !resources.udpClient.isConnected() || isActivelyTransmitting() ||
                    (asListen && serverId == _activeServerId.value)) return@withContext false

                val device = resources.deviceData
                if (!asListen && device != null && device.id > 0 && device.groupId != roomId) {
                    val updated = ApiClient.updateDevice(state.serverHost, device, roomId)
                    if (updated.getOrNull() != true) return@withContext false
                }
                if (connections[serverId] !== resources || !resources.udpClient.sendJoinRoom(roomId)) {
                    return@withContext false
                }
                clearLiveSpeaker(serverId)
                if (asListen) {
                    _listenRooms.update { it + (serverId to roomId) }
                } else {
                    _listenRooms.update { it - serverId }
                    resources.deviceData = device?.copy(groupId = roomId)
                    updateState(serverId) { it.inRoom(roomId).copy(deviceData = resources.deviceData) }
                    switchActiveServer(serverId)
                    if (state.currentRoomId != roomId) {
                        resources.userInfo?.let { startRefreshData(serverId, resources, state.serverHost, it) }
                    }
                }
                emitState()
                true
            } finally {
                tuning.unlock()
            }
        }

    suspend fun stopListening(serverId: String): Boolean = withContext(Dispatchers.IO) {
        tuning.withLock {
            if (serverId !in _listenRooms.value) return@withLock true
            val originalRoom = connectionStates[serverId]?.currentRoomId ?: return@withLock false
            if (connections[serverId]?.udpClient?.sendJoinRoom(originalRoom) != true) return@withLock false
            _listenRooms.update { it - serverId }
            clearLiveSpeaker(serverId)
            true
        }
    }

    suspend fun loadRoomList(serverId: String): Result<List<ApiClient.RoomInfo>> {
        val state = connectionStates[serverId] ?: return Result.failure(IllegalStateException("服务器未连接"))
        return ApiClient.getRoomList(state.serverHost)
    }

    /**
     * 开始发射：语音只发送到当前选中（活跃）服务器加入的房间。
     */
    fun startTransmitting(): Boolean {
        if (!tuning.tryLock()) return false
        try {
            val activeId = _activeServerId.value
            if (activeId.isEmpty() || activeId in _listenRooms.value) return false
            val resources = connections[activeId] ?: return false
            if (connectionStates[activeId]?.isOnline != true || !resources.udpClient.isConnected()) return false
            return resources.audioManager.startTransmitting()
        } finally {
            tuning.unlock()
        }
    }

    fun stopTransmitting() {
        val activeId = _activeServerId.value
        if (activeId.isEmpty()) return
        connections[activeId]?.audioManager?.stopTransmitting()
    }

    fun isTransmitting(): Boolean = _transmittingState.value
    fun isReceiving(): Boolean = _receivingState.value

    /**
     * 活跃连接此刻是否真的在发射（直接问 AudioManager，不经过 StateFlow）。
     *
     * _transmittingState 是靠 collect 异步同步过来的，按键刚松开的瞬间
     * 它可能还没更新，用它判断会漏掉尾音。这里直接读源头，拿到的是真值。
     */
    fun isActivelyTransmitting(): Boolean =
        getActiveConnection()?.audioManager?.isTransmitting() == true

    fun release() {
        // 服务销毁不能在主线程等 HTTP 轮询或登录超时。先停止收发，再取消监护协程。
        scope.cancel()
        connections.values.forEach {
            it.udpClient.release()
            it.audioManager.release()
        }
        connections.clear()
        connectionStates.clear()
    }

    private fun setupPacketListener(serverId: String, resources: ServerResources) {
        val voiceLock = Any()
        var sessionCallsign = ""
        var sessionSsid = 0
        var sessionDevModel = 0
        var sessionDmrId = 0
        var sessionOpus = false
        var sessionMdcLabel = ""
        var sessionMdc: com.ham78.app.audio.Mdc1200Decoder? = null
        var sessionDurationMs = 0L
        val sessionPcm = java.io.ByteArrayOutputStream()
        // 最后一个语音包时间戳；0 表示无进行中的会话
        val lastVoicePacketTime = java.util.concurrent.atomic.AtomicLong(0)

        // [loc] 位置包节流：桌面端等客户端按固定周期广播坐标，逐条入库会刷屏。
        // 同一发送者 60 秒内只记一条（小程序对 loc 直接丢弃，这里保留低频展示）。
        var lastLocCallSign = ""
        var lastLocSsid = -1
        var lastLocAt = 0L

        // 锁内只做状态裁剪与拷贝，返回快照；回调一律在锁外执行。
        // 原实现直接在 synchronized(voiceLock) 里调 clearLiveSpeaker / VoiceClipStore.put /
        // onVoiceReceived（进而写 MessageStore、刷新 UI），锁内重活 + 反向回调，
        // 容易与 UI 线程形成锁顺序反转，是 ANR/死锁的温床。
        fun takeVoiceSessionLocked(): VoiceFlush? {
            if (sessionCallsign.isEmpty()) return null
            val flush = VoiceFlush(
                sessionCallsign, sessionSsid, sessionDevModel, sessionDmrId,
                sessionOpus, sessionMdcLabel, sessionPcm.toByteArray()
            )
            sessionPcm.reset()
            sessionCallsign = ""
            sessionSsid = 0
            sessionDevModel = 0
            sessionDmrId = 0
            sessionOpus = false
            sessionMdcLabel = ""
            sessionMdc = null
            sessionDurationMs = 0
            lastVoicePacketTime.set(0)
            return flush
        }

        /** 会话快照落库与回调：必须在 voiceLock 之外调用 */
        fun deliverVoiceSession(flush: VoiceFlush) {
            clearLiveSpeaker(serverId)

            var clipId = ""
            var durationMs = 0L
            if (flush.pcm.isNotEmpty()) {
                clipId = java.util.UUID.randomUUID().toString()
                com.ham78.app.audio.VoiceClipStore.put(clipId, flush.pcm)
                durationMs = com.ham78.app.audio.VoiceClipStore.durationMs(flush.pcm)
            }
            onVoiceReceived?.invoke(
                serverId, flush.callsign, flush.ssid, clipId, durationMs,
                flush.devModel, flush.dmrId, flush.opus, flush.mdcLabel
            )
        }

        // 静默超时监护：单一协程定期检查，替代原"每包取消并重启延迟协程"的防抖
        // （语音每秒可达 50 包，原实现每秒约 100 次协程调度；现在仅每 600ms 一次检查）。
        // 会话 flush 后若连接已移除则自动退出，避免空转协程累积。
        resources.voiceSessionJob = scope.launch {
            while (isActive) {
                delay(VOICE_SESSION_GAP_MS / 2)
                if (connections[serverId] !== resources) break
                val last = lastVoicePacketTime.get()
                if (last > 0 && System.currentTimeMillis() - last >= VOICE_SESSION_GAP_MS) {
                    val flush = synchronized(voiceLock) { takeVoiceSessionLocked() }
                    flush?.let { deliverVoiceSession(it) }
                }
            }
        }

        resources.udpClient.packetListener = object : UdpClient.PacketListener {
            override fun onPacketReceived(packet: Nrl21Protocol.Packet) {
                if (connections[serverId] !== resources) return
                if (connectionStates[serverId]?.lastInboundMs == 0L) {
                    updateState(serverId) { it.copy(lastInboundMs = resources.udpClient.lastInboundMs) }
                    emitState()
                }
                when (packet.type) {
                    Nrl21Protocol.TYPE_VOICE, Nrl21Protocol.TYPE_OPUS -> {
                        // 每个语音包只解码一次：解码结果同时用于播放和会话缓存，
                        // 原来活跃服务器每个包解两次（Opus 解码较重，白费一半 CPU）
                        val pcm = resources.audioManager.decodeToPcm(packet.data, packet.type)

                        // 多房间收听：每个连接只播放自己收听/所在的房间的语音，
                        // 不再要求"必须是当前选中服务器"（原单房间策略的限制）
                        val listeningThisServer =
                            serverId == _activeServerId.value ||
                            _listenRooms.value[serverId] != null
                        if (listeningThisServer) {
                            resources.audioManager.handleReceivedPcm(pcm, packet.callSign)
                        }

                        // 解码已在锁外执行：Opus 解码较重，避免阻塞 flush 检查与会话拼接
                        var shownDuration = 0L
                        var shownDmr = 0
                        var shownOpus = false
                        var shownMdc = ""
                        var flushToDeliver: VoiceFlush? = null
                        synchronized(voiceLock) {
                            if (sessionCallsign.isNotEmpty() &&
                                (packet.callSign != sessionCallsign || packet.ssid != sessionSsid)) {
                                flushToDeliver = takeVoiceSessionLocked()
                            }
                            if (sessionCallsign.isEmpty()) {
                                sessionCallsign = packet.callSign
                                sessionSsid = packet.ssid
                                sessionDevModel = packet.devModel
                                sessionOpus = packet.type == Nrl21Protocol.TYPE_OPUS
                                sessionMdc = com.ham78.app.audio.Mdc1200Decoder()
                                sessionDurationMs = 0
                            }
                            if (sessionDmrId == 0 && packet.dmrId != 0) sessionDmrId = packet.dmrId
                            pcm?.let {
                                sessionPcm.write(it)
                                // 8kHz 16bit：每 16 字节是 1 毫秒。Opus 解出来也已降到 8kHz
                                if (it.size >= 16) sessionDurationMs += it.size / 16
                                // 信令多在开头或结尾，解出来就留在这次通话上
                                val label = sessionMdc?.feedPcm16Le(it)
                                if (!label.isNullOrEmpty()) sessionMdcLabel = label
                            }
                            // 先取展示值，再判断是否超长分段：flush 会把计时清零
                            shownDuration = sessionDurationMs
                            shownDmr = sessionDmrId
                            shownOpus = sessionOpus
                            shownMdc = sessionMdcLabel
                            if (sessionPcm.size() >= MAX_SESSION_PCM_BYTES) {
                                // 单段封顶 60 秒：先落一段，后续同呼号包自然开新段
                                flushToDeliver = takeVoiceSessionLocked()
                            }
                        }
                        // 回调在锁外：写 MessageStore / 通知 UI 不再阻塞语音线程
                        flushToDeliver?.let { deliverVoiceSession(it) }
                        lastVoicePacketTime.set(System.currentTimeMillis())
                        if (listeningThisServer) noteLiveSpeaker(serverId, packet, shownDuration, shownDmr, shownOpus, shownMdc)
                    }
                    Nrl21Protocol.TYPE_TEXT -> {
                        val textContent = Nrl21Protocol.TextContent.parse(packet.data)

                        // 位置包：按发送者节流入库，避免坐标刷屏
                        if (textContent.subType == "loc") {
                            val now = System.currentTimeMillis()
                            synchronized(voiceLock) {
                                if (packet.callSign != lastLocCallSign ||
                                    packet.ssid != lastLocSsid ||
                                    now - lastLocAt > LOC_THROTTLE_MS
                                ) {
                                    lastLocCallSign = packet.callSign
                                    lastLocSsid = packet.ssid
                                    lastLocAt = now
                                    val timestamp = com.ham78.app.util.TimeFormat.hhmmss()
                                    onTextMessageReceived?.invoke(
                                        serverId, packet.callSign, packet.ssid,
                                        "[loc]${textContent.body}", timestamp, packet.devModel, packet.dmrId
                                    )
                                }
                            }
                            return
                        }

                        val timestamp = com.ham78.app.util.TimeFormat.hhmmss()
                        onTextMessageReceived?.invoke(
                            serverId, packet.callSign, packet.ssid, textContent.body, timestamp, packet.devModel, packet.dmrId
                        )
                    }
                }
            }

            override fun onError(error: String) {
                AppLog.e(TAG, "Server $serverId error: $error")
            }

            override fun onConnectionLost() {
                AppLog.w(TAG, "Server $serverId connection lost")
                updateState(serverId) { it.copy(connectionState = ConnectionState.RECONNECTING) }
                emitState()
            }
        }
    }

    private fun startRefreshData(serverId: String, resources: ServerResources, serverHost: String, userInfo: ApiClient.UserInfo) {
        resources.refreshJob?.cancel()
        resources.refreshJob = scope.launch {
            while (isActive) {
                refreshServerData(serverId, resources, serverHost, userInfo)
                delay(REFRESH_INTERVAL_MS)
            }
        }
    }

    private suspend fun refreshServerData(serverId: String, resources: ServerResources, serverHost: String, userInfo: ApiClient.UserInfo) {
        try {
            // 链路新鲜度先更新：即使下面 API 超时，顶部指示条也要继续反映
            // "最近一次收到 UDP 包" 的真实时间，否则网络断了界面还显示满格
            updateState(serverId) { it.copy(lastInboundMs = resources.udpClient.lastInboundMs) }
            val previous = resources.deviceData
            val ssid = previous?.ssid ?: connectionStates[serverId]?.ssid ?: 179
            val deviceResult = ApiClient.getDevice(serverHost, userInfo.callsign, ssid)
            deviceResult.getOrNull()?.let { device ->
                // 网络请求期间可能已经换台，旧轮询不得把新频道和名单覆盖回去。
                if (tuning.isLocked || connections[serverId] !== resources || resources.deviceData !== previous) return
                resources.deviceData = device
                updateState(serverId) { it.inRoom(device.groupId).copy(deviceData = device) }
                val groupResult = ApiClient.getGroup(serverHost, device.groupId)
                groupResult.getOrNull()?.let { group ->
                    if (connections[serverId] !== resources || resources.deviceData !== device) return
                    val devices = group.devmap.values
                        .filter { it.isOnline }
                        .map { OnlineDevice(it.callsign, it.ssid, it.devModel, it.dmrId) }
                        .sortedBy { it.callsign }
                    updateState(serverId) {
                        if (it.currentRoomId != device.groupId) return@updateState it
                        it.copy(
                            onlineCount = group.onlineCount,
                            currentGroupName = group.name.ifEmpty { if (device.groupId == 0) "公共大厅" else "" },
                            onlineDevices = devices
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "Refresh failed for $serverId: ${e.message}")
        } finally {
            // 长时间发送信号时不覆盖房间，但仍需发布链路更新时间。
            if (connections[serverId] === resources) emitState()
        }
    }

    // 同一个人连续说话时，时长最多 200ms 推一次界面。语音包每秒几十个，不能每个都刷
    private val speakerUiAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * 语音包里的呼号和设备型号就是正在说话的人。
     * 自己的回声不算。时长用已经解码的 PCM 累计，语音条按这个变长。
     */
    private fun noteLiveSpeaker(
        serverId: String,
        packet: Nrl21Protocol.Packet,
        durationMs: Long,
        dmrId: Int,
        opus: Boolean,
        mdcLabel: String
    ) {
        val mine = connectionStates[serverId] ?: return
        if (packet.callSign.equals(mine.callsign, ignoreCase = true) && packet.ssid == mine.ssid) return
        val roomId = _listenRooms.value[serverId] ?: mine.currentRoomId
        val now = System.currentTimeMillis()
        _liveSpeakers.update { current ->
            val prev = current[serverId]
            val same = prev != null &&
                prev.callsign == packet.callSign &&
                prev.ssid == packet.ssid &&
                prev.roomId == roomId &&
                prev.devModel == packet.devModel &&
                prev.opus == opus &&
                prev.dmrId == dmrId &&
                prev.mdcLabel == mdcLabel
            if (same && now - (speakerUiAt[serverId] ?: 0L) < 200L) {
                current
            } else {
                speakerUiAt[serverId] = now
                current + (serverId to LiveSpeaker(
                    serverId, roomId, packet.callSign, packet.ssid, packet.devModel,
                    durationMs, opus, dmrId, mdcLabel
                ))
            }
        }
    }

    private fun clearLiveSpeaker(serverId: String) {
        speakerUiAt.remove(serverId)
        _liveSpeakers.update { current ->
            if (serverId !in current) current else current - serverId
        }
    }

    // 轮询、UDP 状态、换台都在不同协程上做 copy，读改写必须串行。
    @Synchronized
    private fun updateState(serverId: String, update: (ServerConnection) -> ServerConnection) {
        val current = connectionStates[serverId] ?: return
        connectionStates[serverId] = update(current)
    }

    @Synchronized
    private fun emitState() {
        val activeId = _activeServerId.value
        // 增量更新：状态没变的条目直接复用旧对象，只给 isActive 变化的做 copy；
        // 整体与上一份相等时不再赋值，避免每次心跳/joinRoom 都触发下游重组。
        val list = connectionStates.values.map { state ->
            val isActive = state.serverId == activeId
            if (state.isActive == isActive) state else state.copy(isActive = isActive)
        }
        if (_serverConnections.value != list) {
            _serverConnections.value = list
        }
    }
}

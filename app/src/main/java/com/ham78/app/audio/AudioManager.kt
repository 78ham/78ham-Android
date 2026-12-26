package com.ham78.app.audio

import android.content.Context
import com.ham78.app.util.AppLog
import com.ham78.app.data.AudioCodec
import com.ham78.app.network.Nrl21Protocol
import com.ham78.app.network.UdpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 音频管理器
 * 协调录音、编码、发送和接收、播放的完整音频流程
 */
class AudioManager(private val context: Context, private val udpClient: UdpClient) {

    companion object {
        private const val TAG = "AudioManager"
        private const val RECEIVE_TIMEOUT_MS = 3000L
    }

    private val recorder = AudioRecorder(context)
    private val player = AudioPlayer(context)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val g711Codec = G711Codec()
    // 按需初始化：默认 G711 时不必做 Opus 初始化开销
    private val opusCodec by lazy { OpusCodec() }

    // 设置线程写、录音/接收线程读，必须保证可见性
    @Volatile
    private var codec = AudioCodec.G711

    private val _isTransmitting = MutableStateFlow(false)
    val isTransmitting: StateFlow<Boolean> = _isTransmitting.asStateFlow()

    private val _isReceiving = MutableStateFlow(false)
    val isReceiving: StateFlow<Boolean> = _isReceiving.asStateFlow()

    val currentPlayingClipId: StateFlow<String?> = player.currentPlayingClipId

    private val _lastReceivedCallsign = MutableStateFlow<String>("")
    val lastReceivedCallsign: StateFlow<String> = _lastReceivedCallsign.asStateFlow()

    // 接收线程写、超时监护协程读，必须保证可见性
    @Volatile
    private var lastAudioTime = 0L
    private var receiveTimeoutJob: Job? = null
    private var playerReady = false

    private val recordListener = object : AudioRecorder.AudioDataListener {
        override fun onAudioData(pcmData: ByteArray) {
            if (_isTransmitting.value && pcmData.isNotEmpty()) sendFrame(pcmData, codec)
        }

        override fun onError(error: String) {
            AppLog.e(TAG, "Record error: $error")
            _isTransmitting.value = false
        }
    }

    // 麦克风和发送工具使用相同的 20ms 帧边界，Opus 必须重采样，不能拼两帧冒充 16k。
    private fun sendFrame(pcm: ByteArray, format: AudioCodec): Boolean {
        val encoded = when (format) {
            AudioCodec.G711 -> g711Codec.encodePcmToAlaw(pcm)
            AudioCodec.OPUS -> opusCodec.encode(RadioFrames.to16k(pcm))
        }
        return encoded.isNotEmpty() && udpClient.sendAudioData(encoded, format == AudioCodec.OPUS)
    }

    init {
        recorder.audioDataListener = recordListener
    }

    fun setCodec(newCodec: AudioCodec) {
        codec = newCodec
    }

    fun setVolume(volume: Int) {
        player.setVolume(volume / 100f)
    }

    fun setGain(gain: Float) {
        player.setGain(gain)
    }

    fun preparePlayer() {
        if (!playerReady) {
            playerReady = player.startPlayback()
        }
    }

    fun startTransmitting(): Boolean {
        if (_isTransmitting.value) return true

        player.stopClip()
        player.pausePlayback()

        val success = recorder.startRecording()
        if (success) {
            _isTransmitting.value = true
            AppLog.d(TAG, "Started transmitting")
        } else {
            AppLog.e(TAG, "Failed to start recording")
            player.ensurePlayerReady()
        }
        return success
    }

    /** 此刻是否正在发射（同步真值，不经过 StateFlow 的异步同步） */
    fun isTransmitting(): Boolean = _isTransmitting.value

    fun stopTransmitting() {
        _isTransmitting.value = false
        recorder.stopRecording()

        player.ensurePlayerReady()

        AppLog.d(TAG, "Stopped transmitting")
    }

    /** 整段信号使用开始发射时的编码，避免中途修改设置后混用两种帧格式。 */
    suspend fun transmitPcm(pcm8k: ByteArray): Boolean {
        if (_isTransmitting.value) return false
        val format = codec
        return RadioFrames.sendPaced(pcm8k) { frame -> sendFrame(frame, format) }
    }

    /**
     * 播放一个已解码的接收语音帧，并维护 RX 状态与超时监护。
     * 语音包的解码在 MultiServerManager 统一做（每包一次），这里只管播放。
     */
    fun handleReceivedPcm(pcmData: ByteArray?, callsign: String) {
        if (_isTransmitting.value) return

        _lastReceivedCallsign.value = callsign
        _isReceiving.value = true
        lastAudioTime = System.currentTimeMillis()

        // 语音包每秒多达 50 个：仅在无活动监护协程时启动，
        // 动态计算剩余超时毫秒，保证在静默恰好达到阈值时立即解除 RX 高亮
        if (receiveTimeoutJob?.isActive != true) {
            receiveTimeoutJob = scope.launch {
                while (isActive) {
                    val elapsed = System.currentTimeMillis() - lastAudioTime
                    val remaining = RECEIVE_TIMEOUT_MS - elapsed
                    if (remaining <= 0) {
                        _isReceiving.value = false
                        break
                    }
                    delay(remaining)
                }
            }
        }

        if (pcmData != null && pcmData.isNotEmpty()) {
            player.playAudio(pcmData)
        }
    }

    /**
     * 将一帧网络语音数据解码为 PCM（8kHz/16bit/单声道小端）。
     * Opus 网络包是 16kHz 编码的（与小程序/桌面端一致），解码后降采样到 8kHz，
     * 与 G.711 分支共用同一套 8kHz 播放器/回放缓存。
     * 用于语音回放时缓存会话音频，不依赖是否为活跃服务器。
     */
    fun decodeToPcm(data: ByteArray, type: Int): ByteArray? {
        return when (type) {
            Nrl21Protocol.TYPE_VOICE -> g711Codec.decodeAlawToPcm(data)
            Nrl21Protocol.TYPE_OPUS -> downsample16kTo8k(opusCodec.decode(data))
            else -> null
        }
    }

    /** 16kHz → 8kHz 降采样（取第偶数个样本，Opus 解码输出每帧 320 样本 → 160） */
    private fun downsample16kTo8k(src: ByteArray): ByteArray {
        val sampleCount = src.size / 2
        if (sampleCount == 0) return ByteArray(0)
        val out = ByteArray(sampleCount / 2 * 2)
        for (i in 0 until sampleCount / 2) {
            out[i * 2] = src[i * 4]
            out[i * 2 + 1] = src[i * 4 + 1]
        }
        return out
    }

    /** 回放一段已缓存的 PCM 语音（语音回放） */
    fun playClip(pcm: ByteArray, clipId: String = "") {
        if (_isTransmitting.value) return
        player.playClip(pcm, clipId)
    }

    fun stopClip() {
        player.stopClip()
    }

    fun clearReceivingState() {
        receiveTimeoutJob?.cancel()
        receiveTimeoutJob = null
        _isReceiving.value = false
    }

    fun release() {
        receiveTimeoutJob?.cancel()
        recorder.release()
        player.release()
        scope.cancel()
    }
}

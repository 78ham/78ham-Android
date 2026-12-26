package com.ham78.app.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.ham78.app.util.AppLog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 音频录音器
 * 使用 AudioRecord 实时录制麦克风音频并按 20ms 帧切分回调
 */
class AudioRecorder(private val context: Context) {

    companion object {
        private const val TAG = "AudioRecorder"

        const val SAMPLE_RATE = 8000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        const val FRAME_MS = 20
        const val SAMPLES_PER_FRAME = SAMPLE_RATE * FRAME_MS / 1000
        const val BYTES_PER_FRAME = SAMPLES_PER_FRAME * 2

        private const val BUFFER_FRAMES = 8

        private fun getBufferSize(): Int {
            return AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
                .coerceAtLeast(BYTES_PER_FRAME * BUFFER_FRAMES)
        }
    }

    private var audioRecord: AudioRecord? = null

    private val isRecording = AtomicBoolean(false)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var recordJob: Job? = null

    private val _isRecordingState = MutableStateFlow(false)
    val isRecordingState: StateFlow<Boolean> = _isRecordingState.asStateFlow()

    interface AudioDataListener {
        fun onAudioData(pcmData: ByteArray)
        fun onError(error: String)
    }

    var audioDataListener: AudioDataListener? = null

    @Synchronized
    fun startRecording(): Boolean {
        if (isRecording.get()) return true

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            audioDataListener?.onError("没有录音权限")
            return false
        }

        return try {
            val bufferSize = getBufferSize()

            val device = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )

            audioRecord = device
            if (device.state != AudioRecord.STATE_INITIALIZED) {
                AppLog.e(TAG, "AudioRecord初始化失败")
                audioRecord?.release()
                audioRecord = null
                return false
            }

            device.startRecording()
            check(device.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "未能打开麦克风" }
            isRecording.set(true)
            _isRecordingState.value = true

            recordJob = scope.launch(Dispatchers.IO + CoroutineName("AudioRecorder")) {
                recordingLoop(device)
            }

            AppLog.d(TAG, "Recording started")
            true
        } catch (e: Exception) {
            stopRecording()
            AppLog.e(TAG, "Start recording failed", e)
            audioDataListener?.onError("启动录音失败: ${e.message}")
            false
        }
    }

    @Synchronized
    fun stopRecording() {
        isRecording.set(false)
        _isRecordingState.value = false

        recordJob?.cancel()
        recordJob = null

        val device = audioRecord
        audioRecord = null
        try {
            if (device?.recordingState == AudioRecord.RECORDSTATE_RECORDING) device.stop()
        } catch (e: IllegalStateException) {
            AppLog.e(TAG, "Stop recording error", e)
        } finally {
            device?.release()
        }
    }

    private suspend fun recordingLoop(device: AudioRecord) {
        // 一个 read 对应一帧，短读时继续填满。只访问本次启动的录音对象。
        val frame = ByteArray(BYTES_PER_FRAME)
        var offset = 0
        try {
            while (currentCoroutineContext().isActive && isRecording.get()) {
                val read = device.read(frame, offset, frame.size - offset)
                if (!currentCoroutineContext().isActive || !isRecording.get()) break
                check(read > 0) { "读取麦克风失败 ($read)" }
                offset += read
                if (offset == frame.size) {
                    audioDataListener?.onAudioData(frame)
                    offset = 0
                }
            }
        } catch (e: Exception) {
            synchronized(this) {
                if (audioRecord === device) {
                    stopRecording()
                    audioDataListener?.onError("录音错误: ${e.message}")
                }
            }
        }
    }

    fun isRecording(): Boolean = isRecording.get()

    fun release() {
        stopRecording()
        scope.cancel()
    }
}

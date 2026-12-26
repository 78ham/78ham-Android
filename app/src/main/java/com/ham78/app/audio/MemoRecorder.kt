package com.ham78.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.ham78.app.util.AppLog
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager

/*
 * 录音回放：录制一段本机语音，经编码后直接发射到当前频道。
 * 与 PTT 讲话的区别：先录完整段再发送，适合"想清楚再发"或避开现场噪音。
 *
 * 采样参数与 AudioRecorder 完全一致（8kHz/16bit/单声道），录出来的 PCM
 * 可以直接走 AudioManager.transmitPcm 编码发射。
 *
 * 调用示例（TalkService 内）：
 *   val memo = MemoRecorder(context)
 *   memo.start()
 *   delay(10_000)                 // 录 10 秒，或由用户点击"完成"提前结束
 *   val pcm = memo.stopAndTake()  // 拿到 PCM；null = 没录上
 *   if (pcm != null) multiServerManager.transmitPcmToActive(pcm, target)
 */
class MemoRecorder(private val context: Context) {

    companion object {
        private const val TAG = "MemoRecorder"
        private const val MAX_MS = 60_000   // 最长 60 秒：语音信道是共享资源，防止误留录音占用频道
    }

    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null

    @Volatile
    private var isRecording = false
    private val buffer = java.io.ByteArrayOutputStream()

    /** 开始录音；已有录音在进行时先丢弃旧录音重新开始 */
    fun start(): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) return false
        if (isRecording) stopInternal()

        return try {
            val minBuf = AudioRecord.getMinBufferSize(
                AudioRecorder.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                AudioRecorder.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf.coerceAtLeast(AudioRecorder.BYTES_PER_FRAME * 5)
            )
            audioRecord = record
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                AppLog.e(TAG, "AudioRecord 初始化失败")
                audioRecord?.release()
                audioRecord = null
                return false
            }

            buffer.reset()
            isRecording = true
            record.startRecording()

            recordThread = Thread({
                recordingLoop(record)
            }, "MemoRecorder").apply { start() }
            true
        } catch (e: Exception) {
            AppLog.e(TAG, "启动录音失败", e)
            stopInternal()
            false
        }
    }

    /**
     * 停止录音并返回已录的 PCM 数据。
     * null = 没录上任何内容（未开始过 / 权限丢失 / 录满前出错）。
     */
    fun stopAndTake(): ByteArray? {
        stopInternal()
        val pcm = buffer.toByteArray()
        buffer.reset()
        return pcm.takeIf { it.isNotEmpty() }
    }

    /** 丢弃当前录音并停止 */
    fun cancel() {
        stopInternal()
        buffer.reset()
    }

    // --- 内部：录音循环与资源清理 ---

    private fun recordingLoop(record: AudioRecord) {
        val chunk = ByteArray(AudioRecorder.BYTES_PER_FRAME)
        val started = android.os.SystemClock.elapsedRealtime()
        val byteLimit = MAX_MS * AudioRecorder.SAMPLE_RATE * 2 / 1000
        try {
            while (isRecording && buffer.size() < byteLimit &&
                android.os.SystemClock.elapsedRealtime() - started < MAX_MS) {
                val read = record.read(chunk, 0, minOf(chunk.size, byteLimit - buffer.size()))
                if (read <= 0) break
                buffer.write(chunk, 0, read)
            }
        } catch (e: IllegalStateException) {
            AppLog.w(TAG, "录音已停止", e)
        } finally {
            // 到达上限也立即释放麦克风。只保留内存中的录音，交给用户发送或丢弃。
            releaseRecord(record)
        }
    }

    @Synchronized
    private fun releaseRecord(record: AudioRecord) {
        if (audioRecord !== record) return
        isRecording = false
        audioRecord = null
        try { record.stop() } catch (_: IllegalStateException) {}
        record.release()
    }

    private fun stopInternal() {
        isRecording = false
        audioRecord?.let { releaseRecord(it) }
        try { recordThread?.join(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        recordThread = null
    }
}

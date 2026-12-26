package com.ham78.app.audio

import kotlinx.coroutines.delay

/** 输入始终是 8 kHz、单声道、16 bit 小端 PCM。一个输入帧对应一个 20 ms 网络包。 */
internal object RadioFrames {
    private const val NANOS_PER_MS = 1_000_000L
    private const val FRAME_BYTES = AudioRecorder.BYTES_PER_FRAME

    fun to16k(input: ByteArray): ByteArray {
        val count = input.size / 2
        fun sample(i: Int) = (input[2 * i + 1].toInt() shl 8) or (input[2 * i].toInt() and 0xff)
        val result = ByteArray(count * 4)
        for (i in 0 until count) {
            val current = sample(i)
            val next = if (i + 1 < count) sample(i + 1) else current
            val between = (current + next) / 2
            result[i * 4] = current.toByte()
            result[i * 4 + 1] = (current shr 8).toByte()
            result[i * 4 + 2] = between.toByte()
            result[i * 4 + 3] = (between shr 8).toByte()
        }
        return result
    }

    /** 使用单调时钟对齐首帧。delay(Long) 的单位是毫秒，向上取整避免提前发包。 */
    internal fun waitMillis(frame: Int, elapsedNs: Long): Long {
        val remaining = frame.toLong() * AudioRecorder.FRAME_MS * NANOS_PER_MS - elapsedNs
        return if (remaining <= 0) 0 else (remaining + NANOS_PER_MS - 1) / NANOS_PER_MS
    }

    suspend fun sendPaced(pcm: ByteArray, send: (ByteArray) -> Boolean): Boolean {
        if (pcm.isEmpty()) return false
        val start = System.nanoTime()
        for (offset in pcm.indices step FRAME_BYTES) {
            delay(waitMillis(offset / FRAME_BYTES, System.nanoTime() - start))
            val frame = ByteArray(FRAME_BYTES)
            pcm.copyInto(frame, startIndex = offset, endIndex = minOf(pcm.size, offset + FRAME_BYTES))
            if (!send(frame)) return false
        }
        return true
    }
}

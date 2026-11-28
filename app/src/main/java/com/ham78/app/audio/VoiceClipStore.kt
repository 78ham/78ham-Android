package com.ham78.app.audio

/**
 * 语音回放缓存
 *
 * 保存最近收到的语音会话解码后的 PCM 数据（8kHz / 16bit / 单声道），
 * 供消息界面点击"语音"气泡时重新播放。采用 LRU 上限避免内存膨胀。
 */
object VoiceClipStore {

    private const val MAX_CLIPS = 60

    // 8000 采样率 * 2 字节 = 每秒 16000 字节
    private const val BYTES_PER_SECOND = 16000

    private val clips = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>): Boolean {
            return size > MAX_CLIPS
        }
    }

    @Synchronized
    fun put(id: String, pcm: ByteArray) {
        if (id.isEmpty() || pcm.isEmpty()) return
        clips[id] = pcm
    }

    @Synchronized
    fun get(id: String): ByteArray? = clips[id]

    @Synchronized
    fun clear() = clips.clear()

    /** 根据 PCM 长度估算时长（毫秒） */
    fun durationMs(pcm: ByteArray): Long = pcm.size.toLong() * 1000 / BYTES_PER_SECOND

    /**
     * 把整段 PCM 压成 [points] 个 0..1 的包络点，供消息气泡画成音轨条。
     *
     * 只算 RMS 不求频谱：语音气泡只需要"哪儿说得响、哪儿是静音"，
     * FFT 的收益看不出来，代价是主线程卡顿。60 秒音频约 1ms 扫完，
     * 调用方用 remember(clipId) 缓存一次即可。
     */
    fun envelopeOf(pcm: ByteArray, points: Int = 14): List<Float> {
        if (points <= 0) return emptyList()
        if (pcm.size < 4) return List(points) { 0.15f }

        val samples = pcm.size / 2
        val out = FloatArray(points)
        var peak = 0f
        for (p in 0 until points) {
            val from = samples * p / points
            val to = (samples * (p + 1) / points).coerceAtMost(samples)
            if (to <= from) continue
            var sum = 0.0
            for (i in from until to) {
                val off = i * 2
                // 小端 int16
                val v = ((pcm[off + 1].toInt() shl 8) or (pcm[off].toInt() and 0xFF)).toShort().toFloat() / 32768f
                sum += (v * v).toDouble()
            }
            val rms = kotlin.math.sqrt(sum / (to - from)).toFloat()
            out[p] = rms
            if (rms > peak) peak = rms
        }
        // 归一化：安静的录音也能看出起伏，否则整条都是 1px
        if (peak > 0.0001f) {
            for (p in out.indices) out[p] = (out[p] / peak).coerceIn(0f, 1f)
        }
        return out.toList()
    }
}

package com.ham78.app

import com.ham78.app.audio.*
import com.ham78.app.network.Nrl21Protocol
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RadioAudioTest {
    @Test fun convertsNanosecondsToMillisecondsAndSkipsMissedWaits() {
        assertEquals(20L, RadioFrames.waitMillis(1, 0L))
        assertEquals(15L, RadioFrames.waitMillis(1, 5_100_000L))
        assertEquals(1L, RadioFrames.waitMillis(1, 19_999_999L))
        assertEquals(0L, RadioFrames.waitMillis(10, 230_000_000L))
        assertEquals(20L, RadioFrames.waitMillis(1800, 35_980_000_000L))
    }

    @Test fun dtmfSendsAllTwentyFramesWithinTimeout() = runBlocking {
        val pcm = DtmfEncoder.encode("15")
        var packets = 0
        val start = System.nanoTime()
        val sent = withTimeout(3_000) {
            RadioFrames.sendPaced(pcm) {
                assertEquals(320, it.size)
                packets++
                true
            }
        }
        assertTrue(sent)
        assertEquals(20, packets)
        assertTrue((System.nanoTime() - start) >= 370_000_000)
    }

    @Test fun padsTheLastFrameAndStopsOnTransportFailure() = runBlocking {
        val frames = mutableListOf<ByteArray>()
        assertTrue(RadioFrames.sendPaced(ByteArray(322) { 12 }) { frames.add(it) })
        assertEquals(2, frames.size)
        assertEquals(320, frames.last().size)
        assertTrue(frames.last().drop(2).all { it == 0.toByte() })
        var attempts = 0
        assertFalse(RadioFrames.sendPaced(ByteArray(640)) { attempts++; false })
        assertEquals(1, attempts)
        assertFalse(RadioFrames.sendPaced(ByteArray(0)) { true })
    }

    @Test fun opusAndG711RepresentTheSameTwentyMilliseconds() {
        val pcm = ByteArray(320) { (it % 128).toByte() }
        val wide = RadioFrames.to16k(pcm)
        val opus = OpusCodec()
        val g711 = G711Codec()
        assertEquals(640, wide.size)
        assertEquals(640, opus.decode(opus.encode(wide)).size)
        assertEquals(320, g711.decodeAlawToPcm(g711.encodePcmToAlaw(pcm)).size)
        assertEquals(20L, VoiceClipStore.durationMs(pcm))
        assertEquals(15, VoiceClipStore.envelopeOf(pcm, 15).size)
        for (i in 0 until 160) {
            assertEquals(pcm[2*i], wide[4*i])
            assertEquals(pcm[2*i+1], wide[4*i+1])
        }
    }

    @Test fun signedPcmInterpolationDoesNotWrap() {
        val bytes = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(-10_000).putShort(10_000).putShort(20_000).array()
        val up = ByteBuffer.wrap(RadioFrames.to16k(bytes)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf(-10_000, 0, 10_000, 15_000, 20_000, 20_000), List(6) { up.short.toInt() })
    }

    @Test fun robot36PacesTheFullFrameIncludingTheHeader() {
        val pixels = IntArray(320 * 240) { 0xffc74be1.toInt() }
        val pcm = SstvEncoder.encodeRobot36(pixels, 320, 240)
        assertEquals(36_910L, VoiceClipStore.durationMs(pcm))
        assertEquals(1846, (pcm.size + 319) / 320)
    }

    @Test fun textAndCallsignSurvivePacketRoundTrip() {
        val bytes = Nrl21Protocol.createTextPacket("BG4ABC", "收到，73！", ssid = 211, dmrId = 4600101)
        val packet = requireNotNull(Nrl21Protocol.decodePacket(bytes))
        assertEquals("BG4ABC", packet.callSign)
        assertEquals(211, packet.ssid)
        assertEquals(4600101, packet.dmrId)
        assertEquals("收到，73！", Nrl21Protocol.TextContent.parse(packet.data).body)
    }
}

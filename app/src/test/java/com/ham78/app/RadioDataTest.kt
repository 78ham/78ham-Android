package com.ham78.app

import com.google.gson.Gson
import com.ham78.app.data.*
import com.ham78.app.network.*
import com.ham78.app.ui.channelName
import com.ham78.app.ui.linkLevel
import com.ham78.app.ui.screens.matchingRooms
import org.junit.Assert.*
import org.junit.Test

class RadioDataTest {
    @Test fun normalizesLoginAddressWithoutLosingExplicitProtocolOrPort() {
        assertEquals("example.org", serverAddress("  example.org/  "))
        assertEquals("http://10.0.2.2:17801", serverAddress("http://10.0.2.2:17801/"))
        assertEquals("example.org", ServerConfig(host = "https://example.org:8080/api").udpHost)
        assertEquals("2001:db8::1", ServerConfig(host = "https://[2001:db8::1]:8080").udpHost)
        assertEquals("radio.local", ServerConfig(host = "radio.local:8080").udpHost)
    }

    @Test fun rejectsInvalidServerAndPort() {
        listOf("", "   ", "https://", "a b", "file:///tmp", "http://example.org:65536",
            "https://a@b", "radio.org/?query", "host#tag").forEach {
            assertNull(it, serverAddress(it))
        }
        listOf("", "0", "-1", "65536", "999999999999").forEach { assertNull(it, serverPort(it)) }
        assertEquals(1, serverPort("1"))
        assertEquals(65535, serverPort("65535"))
    }

    @Test fun handlesLegacyLoginsAndOidcOnlyAccounts() {
        assertFalse(UserSettings().hasSavedLogin)
        assertTrue(UserSettings(username = "user", password = "demo").hasSavedLogin)
        assertTrue(UserSettings(servers = listOf(ServerConfig(authToken = "demo"))).hasSavedLogin)
        assertFalse(UserSettings(servers = listOf(ServerConfig(authToken = ""))).hasSavedLogin)
    }

    @Test fun signOutPreservesPreferencesAndAddressesButCannotSignInAutomatically() {
        val account = UserSettings(
            username = "user", password = "demo", autoConnect = true, callsign = "BG4ABC", dmrId = 1,
            codec = AudioCodec.OPUS, volume = 74, ssid = 42,
            servers = listOf(
                ServerConfig("a", host = "one", username = "user", password = "demo"),
                ServerConfig("b", host = "two", authToken = "demo")
            )
        )
        val result = account.signedOut()
        assertFalse(result.hasSavedLogin)
        assertFalse(result.autoConnect)
        assertTrue(result.password.isEmpty())
        assertTrue(result.servers.all { it.authToken == null && it.password.isEmpty() })
        assertEquals(listOf("one", "two"), result.servers.map { it.host })
        assertEquals(74, result.volume)
        assertEquals(42, result.ssid)
        assertEquals(AudioCodec.OPUS, result.codec)
    }

    @Test fun linkIndicatorUsesFreshnessAndNeverShowsOfflineTraffic() {
        assertEquals(1f, linkLevel(100, true, 100, 100), 0f)
        assertEquals(0.5f, linkLevel(100, true, 100, 150), 0f)
        assertEquals(0f, linkLevel(100, true, 100, 210), 0f)
        assertEquals(1f, linkLevel(150, true, 100, 100), 0f)
        assertEquals(0f, linkLevel(100, false, 100, 101), 0f)
        assertEquals(0f, linkLevel(0, true, 100, 1), 0f)
        assertEquals(0f, linkLevel(100, true, 0, 100), 0f)
    }

    @Test fun roomChangeClearsPreviousMetadataUntilNextRefresh() {
        val before = ServerConnection(
            serverId = "one", currentGroupName = "测试频道", currentRoomId = 3,
            connectionState = ConnectionState.CONNECTED, onlineCount = 1,
            onlineDevices = listOf(OnlineDevice("BG4ABC", 7, 101))
        )
        assertSame(before, before.inRoom(3))
        val after = before.inRoom(5)
        assertEquals("频道 5", channelName(after))
        assertEquals(0, after.onlineCount)
        assertTrue(after.onlineDevices.isEmpty())
        assertEquals("公共大厅", channelName(after.inRoom(0)))
        assertEquals("未连接", channelName(null))
    }

    @Test fun channelSearchTrimsNameOrIdAndIgnoresCase() {
        val rooms = listOf(
            ApiClient.RoomInfo(0, "公共大厅"),
            ApiClient.RoomInfo(101, "华东联播"),
            ApiClient.RoomInfo(205, "SSTV")
        )
        assertEquals(rooms, rooms.matchingRooms("  "))
        assertEquals(101, rooms.matchingRooms(" 联播 ").single().id)
        assertEquals(205, rooms.matchingRooms(" 205").single().id)
        assertEquals(205, rooms.matchingRooms("sstv").single().id)
        assertTrue(rooms.matchingRooms("unknown").isEmpty())
    }

    @Test fun startupTargetFollowsSelectionEvenWhenAnotherServerConnectsFirst() {
        val main = ServerConfig(id = "first", host = "primary", username = "one", password = "demo")
        val other = ServerConfig(id = "second", host = "backup", authToken = "demo")
        val settings = UserSettings(serverAddress = "primary", preferredServerId = "second")
        assertEquals(other, settings.initialServer(listOf(main, other)))
        assertEquals(other, settings.initialServer(listOf(other, main)))
        assertEquals(main, settings.initialServer(listOf(main, other.copy(authToken = null))))
        assertEquals(main, settings.copy(preferredServerId = "").initialServer(listOf(other, main)))
        assertNull(settings.initialServer(emptyList()))
        assertEquals("", settings.signedOut().preferredServerId)
    }

    @Test fun acceptsLegacyReleaseMessageKeysAndWritesStableNames() {
        val gson = Gson()
        val json = """{"a":"1","b":"home","c":"江苏站","d":"BG4ABC","e":179,"j":"收到","k":"12:08:13","l":250,"n":"e","o":"audio","p":1400}"""
        val msg = gson.fromJson(json, MessageStore.TextMessage::class.java)
        assertEquals("BG4ABC", msg.callsign)
        assertEquals(179, msg.ssid)
        assertEquals("收到", msg.content)
        assertEquals(MessageStore.MessageType.VOICE, msg.type)
        assertEquals(1400L, msg.voiceDurationMs)
        val stable = gson.toJsonTree(msg).asJsonObject
        assertEquals("VOICE", stable.get("type").asString)
        assertTrue(stable.has("voiceClipId"))
        assertFalse(stable.has("o"))
        assertEquals(msg, gson.fromJson(stable, MessageStore.TextMessage::class.java))
    }
}

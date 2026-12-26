package com.ham78.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ham78.app.R
import com.ham78.app.audio.VoiceClipStore
import com.ham78.app.network.ApiClient
import com.ham78.app.network.ConnectionState
import com.ham78.app.network.MessageStore
import com.ham78.app.network.ServerConnection
import com.ham78.app.ui.screens.*
import com.ham78.app.ui.theme.HamTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RadioUiTest {
    @get:Rule val ui = createComposeRule()

    private val active = ServerConnection(
        serverId = "a", name = "江苏站", callsign = "BG4HAM", currentGroupName = "华东联播",
        currentRoomId = 101, isActive = true, connectionState = ConnectionState.CONNECTED
    )
    private var pressed = 0
    private var released = 0
    private val button get() = ui.onNodeWithTag("ptt")

    private fun installTalkButton(
        connected: State<Boolean> = mutableStateOf(true),
        visible: State<Boolean> = mutableStateOf(true),
        accept: Boolean = true
    ) {
        ui.setContent {
            HamTheme {
                var transmitting by remember { mutableStateOf(false) }
                if (visible.value) TalkKey(
                    connected.value, transmitting, hasMicrophone = true, onRequestMicrophone = {},
                    onPress = { pressed++; transmitting = accept; accept },
                    onRelease = { released++; transmitting = false },
                    modifier = Modifier.testTag("ptt")
                ) else Text("已离开")
            }
        }
    }

    @Test fun releasesOnceOnLiftAndOnCancellation() {
        installTalkButton()
        button.performTouchInput { down(center) }
        ui.onNodeWithText("松开结束").assertIsDisplayed()
        button.performTouchInput { up() }
        ui.onNodeWithText("按住说话").assertIsDisplayed()
        button.performTouchInput { down(center); cancel() }
        ui.runOnIdle {
            assertEquals(2, pressed)
            assertEquals(2, released)
        }
    }

    @Test fun draggingOutsideStopsBeforeFingerIsLifted() {
        installTalkButton()
        button.performTouchInput {
            down(center)
            moveTo(Offset(-100f, center.y))
        }
        ui.runOnIdle { assertEquals(1, released) }
        button.performTouchInput { up() }
        ui.runOnIdle { assertEquals(1, released) }
    }

    @Test fun droppingConnectionEndsHoldAndRejectsNewPresses() {
        val online = mutableStateOf(true)
        installTalkButton(connected = online)
        button.performTouchInput { down(center) }
        ui.runOnIdle { online.value = false }
        ui.onNodeWithText("未连接").assertIsNotEnabled()
        button.performTouchInput { up(); click() }
        ui.runOnIdle {
            assertEquals(1, pressed)
            assertEquals(1, released)
        }
    }

    @Test fun leavingScreenStopsHeldMicrophone() {
        val visible = mutableStateOf(true)
        installTalkButton(visible = visible)
        button.performTouchInput { down(center) }
        ui.runOnIdle { visible.value = false }
        ui.onNodeWithText("已离开").assertIsDisplayed()
        ui.onRoot().performTouchInput { up() }
        ui.runOnIdle { assertEquals(1, released) }
    }

    @Test fun aSecondFingerCannotHoldTheMicrophoneOpen() {
        installTalkButton()
        button.performTouchInput {
            down(0, center)
            down(1, center + Offset(12f, 0f))
            up(0)
        }
        ui.runOnIdle { assertEquals(1, released) }
        button.performTouchInput { up(1) }
        ui.runOnIdle { assertEquals(1, pressed); assertEquals(1, released) }
    }

    @Test fun compactScreenKeepsTalkAndTextAccessible() {
        ui.setContent {
            HamTheme {
                Box(Modifier.size(240.dp, 145.dp)) {
                    PttScreen(active, false, emptyList(), { true }, {}, { true }, {}, true, {},
                        {}, {}, {}, {}, null, compact = true)
                }
            }
        }
        ui.onNodeWithText("按住说话").assertIsDisplayed()
        ui.onNodeWithContentDescription("更多操作").performClick()
        ui.onNodeWithText("文字").performClick()
        ui.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    @Test fun batchOfNewMessagesKeepsLatestVisible() {
        val messages = mutableStateOf(emptyList<MessageStore.TextMessage>())
        ui.setContent {
            HamTheme {
                PttScreen(active, false, messages.value, { true }, {}, { true }, {}, true, {},
                    {}, {}, {}, {}, null, compact = true)
            }
        }
        fun batch(count: Int) = (1..count).map {
            MessageStore.TextMessage(id = it.toString(), serverId = "a", callsign = "BG4ABC",
                content = "通联记录 $it", timestamp = "12:10:03")
        }
        ui.runOnIdle { messages.value = batch(12) }
        ui.onNodeWithText("通联记录 12").assertIsDisplayed()
        ui.runOnIdle { messages.value = batch(18) }
        ui.onNodeWithText("通联记录 18").assertIsDisplayed()
    }

    @Test fun unsuccessfulPressNeverReleasesSomeoneElsesTransmission() {
        installTalkButton(accept = false)
        button.performTouchInput { click() }
        ui.runOnIdle {
            assertEquals(1, pressed)
            assertEquals(0, released)
        }
    }

    @Test fun microphonePermissionClickDoesNotTransmit() {
        var requested = 0
        ui.setContent {
            HamTheme {
                TalkKey(true, false, false, { requested++ }, { pressed++; true }, { released++ })
            }
        }
        ui.onNodeWithText("启用麦克风").performClick()
        ui.runOnIdle {
            assertEquals(1, requested)
            assertEquals(0, pressed)
            assertEquals(0, released)
        }
    }

    @Test fun textFailureKeepsDraftAndSuccessClearsIt() {
        var success = false
        var last = ""
        ui.setContent {
            HamTheme {
                PttScreen(
                    active, false, emptyList(), onSendMessage = { last = it; success },
                    onSendLocation = {}, onPressPtt = { true }, onReleasePtt = {}, hasMicrophone = true,
                    onRequestMicrophone = {}, onOpenTools = {}, onOpenServers = {}, onOpenListen = {},
                    onReplayVoice = {}, playingVoiceClipId = null, compact = true
                )
            }
        }
        ui.onNodeWithText("文字").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("CQ")
        ui.onNodeWithContentDescription("发送").performClick()
        ui.onNode(hasSetTextAction()).assertTextContains("CQ")
        ui.runOnIdle { assertEquals("CQ", last); success = true }
        ui.onNodeWithContentDescription("发送").performClick()
        ui.onNodeWithText("CQ").assertDoesNotExist()
    }

    @Test fun onlyCachedVoiceCanBeReplayed() {
        val clip = MessageStore.TextMessage(
            id = "1", callsign = "BG4ABC", timestamp = "12:08:00",
            type = MessageStore.MessageType.VOICE, voiceDurationMs = 1500, voiceClipId = "available"
        )
        var replayed = ""
        VoiceClipStore.put("available", ByteArray(320))
        ui.setContent {
            HamTheme {
                Column {
                    MessageBubble(clip, { replayed = it }, null, false)
                    MessageBubble(clip.copy(id = "2", voiceClipId = "missing"), {}, null, false)
                }
            }
        }
        ui.onNodeWithText("语音已过期").assertIsDisplayed()
        ui.onNodeWithContentDescription("回放语音").performClick()
        ui.runOnIdle { assertEquals("available", replayed) }
        VoiceClipStore.clear()
    }

    @Test fun sameRoomNumberOnSecondServerCanBeSelectedOrListenedTo() {
        var joined = ""
        var listened = ""
        ui.setContent {
            HamTheme {
                ChannelScreen(
                    listOf(active, active.copy(serverId = "b", name = "广东站", isActive = false)),
                    mapOf("a" to listOf(ApiClient.RoomInfo(101, "华东联播")),
                        "b" to listOf(ApiClient.RoomInfo(101, "珠江夜话"))),
                    emptyMap(), emptySet(), emptySet(),
                    onJoinRoom = { id, room -> joined = "$id/$room" },
                    onListen = { id, room -> listened = "$id/$room" },
                    onStopListen = {}, onRefresh = {}, liveSpeakers = emptyList(), onOpenGroup = {}
                )
            }
        }
        ui.onNodeWithText("当前").assertExists()
        ui.onNodeWithText("只听").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals("b/101", listened)
            assertEquals("", joined)
        }
        ui.onNodeWithText("珠江夜话").performClick()
        ui.runOnIdle { assertEquals("b/101", joined) }
        ui.onNode(hasSetTextAction()).performTextInput("不存在")
        ui.onNodeWithText("没有找到匹配的频道").assertIsDisplayed()
        ui.onNodeWithContentDescription("清空搜索").performClick()
        ui.onNodeWithText("华东联播").assertExists()
    }

    @Test fun pickerDecodesAndFitsAnImageWithoutStretchingIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = "android.resource://${context.packageName}/${R.drawable.radio_sky}".toUri()
        val bitmap = sampledBitmap(context, uri)
        try {
            val frame = robot36Frame(bitmap)
            assertEquals(320, frame.width)
            assertEquals(240, frame.height)
            assertEquals(android.graphics.Color.BLACK, frame.getPixel(160, 0))
            assertNotEquals(android.graphics.Color.BLACK, frame.getPixel(160, 120))
            frame.recycle()
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun sendingSignalLocksTheMicrophoneUntilItFinishes() {
        ui.setContent {
            HamTheme {
                TalkKey(true, false, true, {}, { pressed++; true }, { released++ }, signal = "SSTV")
            }
        }
        ui.onNodeWithText("发送中").assertIsNotEnabled().performTouchInput { click() }
        ui.runOnIdle { assertEquals(0, pressed) }
    }

    @Test fun offlinePageOffersDirectServerNavigation() {
        var opened = false
        ui.setContent {
            HamTheme {
                PttScreen(null, false, emptyList(), { false }, {}, { false }, {}, false, {}, {},
                    { opened = true }, {}, {}, null, compact = true)
            }
        }
        ui.onNodeWithText("未连接").assertIsNotEnabled()
        ui.onNodeWithText("前往服务器").performClick()
        ui.runOnIdle { assertTrue(opened) }
    }
}

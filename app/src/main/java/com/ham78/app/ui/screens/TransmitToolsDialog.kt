package com.ham78.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.ham78.app.R
import com.ham78.app.service.TalkService
import com.ham78.app.ui.hamFieldColors
import com.ham78.app.ui.sampledBitmap
import com.ham78.app.ui.theme.Background
import com.ham78.app.ui.theme.BrandBlue
import com.ham78.app.ui.theme.BrandCyan
import com.ham78.app.ui.theme.BrandPurple
import com.ham78.app.ui.theme.PttTransmitting
import com.ham78.app.ui.theme.SurfaceCard
import com.ham78.app.ui.theme.SurfaceElevated
import com.ham78.app.ui.theme.TextOnPrimary
import com.ham78.app.ui.theme.TextPrimary
import com.ham78.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ToolTab(val label: String) {
    CW("CW"), DTMF("DTMF"), SSTV("SSTV"), TTS("播报"), MEMO("录音")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransmitToolsDialog(
    talkService: TalkService,
    channel: String,
    hasMicrophone: Boolean,
    onRequestMicrophone: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(ToolTab.CW) }

    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = Background,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("发送工具", color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("发送到「$channel」", color = TextSecondary, fontSize = 14.sp)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭") }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ToolTab.entries.forEach { tab ->
                    val active = selectedTab == tab
                    Text(
                        tab.label,
                        Modifier.widthIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (active) BrandPurple else SurfaceElevated)
                            .selectable(active, role = Role.Tab) { selectedTab = tab }
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp,
                        maxLines = 1, textAlign = TextAlign.Center,
                        color = if (active) TextOnPrimary else BrandPurple
                    )
                }
            }
            when (selectedTab) {
                ToolTab.CW -> CwToolPanel(talkService)
                ToolTab.DTMF -> DtmfToolPanel(talkService)
                ToolTab.SSTV -> SstvToolPanel(talkService)
                ToolTab.TTS -> TtsToolPanel(talkService)
                ToolTab.MEMO -> if (hasMicrophone) MemoToolPanel(talkService) else {
                    Button(onClick = onRequestMicrophone, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("启用麦克风")
                    }
                }
            }
        }
    }
}

// --- CW 面板 ---

@Composable
private fun CwToolPanel(talkService: TalkService) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var wpm by remember { mutableIntStateOf(15) }
    var sending by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it.uppercase() },
        label = { Text("CW 文本（A-Z 0-9 标点）") },
        modifier = Modifier.fillMaxWidth(),
        colors = hamFieldColors()
    )

    Text("速度: $wpm WPM", fontSize = 13.sp, color = TextSecondary)
    androidx.compose.material3.Slider(
        value = wpm.toFloat(),
        onValueChange = { wpm = it.toInt() },
        valueRange = 5f..35f,
        steps = 29   // 5..35 每 1WPM 一档
    )

    SendButton(
        enabled = text.isNotBlank() && !sending,
        sending = sending,
        label = "发送 CW",
        color = BrandCyan
    ) {
        scope.launch {
            sending = true
            talkService.sendCw(text.trim(), wpm)
            sending = false
        }
    }
}

// --- DTMF 面板 ---

@Composable
private fun DtmfToolPanel(talkService: TalkService) {
    val scope = rememberCoroutineScope()
    var digits by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = digits,
        onValueChange = { digits = it.uppercase().filter { c -> c in "0123456789ABCD*#" } },
        label = { Text("DTMF 数字（0-9 * # A-D）") },
        modifier = Modifier.fillMaxWidth(),
        colors = hamFieldColors()
    )

    Text("常用于中继台控制命令，如 *1234 连接节点", fontSize = 12.sp, color = TextSecondary)

    SendButton(
        enabled = digits.isNotBlank() && !sending,
        sending = sending,
        label = "发送 DTMF",
        color = BrandBlue
    ) {
        scope.launch {
            sending = true
            talkService.sendDtmf(digits.trim())
            sending = false
        }
    }
}

/** 等比放入 Robot36 的 4:3 画幅，收发双方看到与预览相同的完整图像。 */
internal fun robot36Frame(source: Bitmap): Bitmap {
    val frame = createBitmap(320, 240)
    val ratio = minOf(320f / source.width, 240f / source.height)
    val dx = (320f - source.width * ratio) / 2
    val dy = (240f - source.height * ratio) / 2
    Canvas(frame).apply {
        drawColor(android.graphics.Color.BLACK)
        drawBitmap(source, null, RectF(dx, dy, 320f - dx, 240f - dy), Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return frame
}


@Composable
private fun SstvToolPanel(talkService: TalkService) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var sending by remember { mutableStateOf(false) }
    var pickedBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    // 选取本地图片，生成与发射画面一致的预览。
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                sending = true
                val scaled = withContext(Dispatchers.IO) {
                    runCatching {
                        val source = sampledBitmap(context, uri)
                        try { robot36Frame(source) } finally { source.recycle() }
                    }.getOrNull()
                }
                if (scaled != null) pickedBitmap = scaled
                else android.widget.Toast.makeText(
                    context, "无法读取这张图片", android.widget.Toast.LENGTH_SHORT
                ).show()
                sending = false
            }
        }
    }

    Text(
        "Robot36 制式：36 秒传一张 320×240 彩色图，接收方需 SSTV 解码软件",
        fontSize = 12.sp,
        color = TextSecondary
    )

    if (pickedBitmap != null) {
        // 预览选中的图片
        androidx.compose.foundation.Image(
            bitmap = pickedBitmap!!.asImageBitmap(),
            contentDescription = "待发送图片预览",
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(Background, RoundedCornerShape(8.dp))
        )
    }

    // 注意 enabled 不能依赖 pickedBitmap：
    // 没选图时按钮要是禁用的，用户就永远点不开选图对话框（死锁）。
    // 选完图后再多一个独立的"发送"按钮。
    SendButton(
        enabled = !sending,
        sending = sending,
        label = if (pickedBitmap == null) "选择图片" else "重新选择图片",
        color = BrandPurple,
        action = { pickImage.launch("image/*") }
    )

    // 选图只预览，用户明确点击后才占用频道。
    if (pickedBitmap != null) {
        Spacer(modifier = Modifier.height(8.dp))
        SendButton(
            enabled = !sending,
            sending = sending,
            label = "发送图片（36 秒）",
            color = BrandCyan
        ) {
            scope.launch {
                sending = true
                val pixels = IntArray(320 * 240)
                pickedBitmap!!.getPixels(pixels, 0, 320, 0, 0, 320, 240)
                talkService.sendSstv(pixels)
                sending = false
            }
        }
    }
}

// --- TTS 播报面板 ---

@Composable
private fun TtsToolPanel(talkService: TalkService) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("播报文字") },
        modifier = Modifier.fillMaxWidth(),
        minLines = 2,
        colors = hamFieldColors()
    )

    SendButton(
        enabled = text.isNotBlank() && !sending,
        sending = sending,
        label = "合成并发送",
        color = BrandPurple
    ) {
        scope.launch {
            sending = true
            talkService.sendTts(text.trim())
            sending = false
        }
    }
}

// --- 录音面板 ---

@Composable
private fun MemoToolPanel(talkService: TalkService) {
    val scope = rememberCoroutineScope()
    val isRecording by talkService.isMemoRecording.collectAsState()
    val seconds by talkService.memoRecordSeconds.collectAsState()
    var sending by remember { mutableStateOf(false) }

    DisposableEffect(talkService) {
        onDispose { if (talkService.isMemoRecording.value) talkService.cancelMemoRecording() }
    }

    if (!isRecording && !sending) {
        Button(
            onClick = { scope.launch { talkService.startMemoRecording() } },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PttTransmitting, contentColor = TextOnPrimary
            )
        ) {
            Text("开始录音（最长 60 秒）", fontWeight = FontWeight.Bold)
        }
    } else if (isRecording) {
        // 录音中：计时 + 完成/取消
        Text(
            if (seconds >= 60) "已录满 60 秒" else "正在录音  ${seconds}s / 60s",
            color = PttTransmitting,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        sending = true
                        talkService.stopMemoRecordingAndSend()
                        sending = false
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = BrandPurple)
            ) {
                Text(if (sending) "发送中..." else "完成并发送")
            }
            OutlinedButton(
                onClick = { talkService.cancelMemoRecording() },
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.cancel), color = TextSecondary)
            }
        }
    }

    if (sending) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = BrandPurple)
            Spacer(modifier = Modifier.width(8.dp))
            Text("正在发射...", fontSize = 13.sp, color = TextSecondary)
        }
    }
}

// --- 公共小组件 ---

/** 统一的发送按钮：sending 时显示进度圈禁用点击 */
@Composable
private fun SendButton(
    enabled: Boolean,
    sending: Boolean,
    label: String,
    color: Color,
    action: (() -> Unit)? = null
) {
    Button(
        onClick = { action?.invoke() },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = TextOnPrimary,
            disabledContainerColor = SurfaceCard,
            disabledContentColor = TextSecondary
        )
    ) {
        if (sending) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = TextOnPrimary
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(label, fontWeight = FontWeight.Bold)
    }
}

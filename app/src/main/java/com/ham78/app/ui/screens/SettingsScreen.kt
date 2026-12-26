package com.ham78.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ham78.app.R
import com.ham78.app.data.AudioCodec
import com.ham78.app.data.BroadcastSchedule
import com.ham78.app.data.RogerBeepStyle
import com.ham78.app.data.ScheduleMode
import com.ham78.app.data.SettingsRepository
import com.ham78.app.network.ServerConnection
import com.ham78.app.ui.UserAvatar
import com.ham78.app.ui.hamFieldColors
import com.ham78.app.ui.theme.*
import com.ham78.app.ui.theme.Divider
import com.ham78.app.ui.theme.Error

/** 从包信息读取版本名：单一来源（build.gradle 的 versionName），界面不再手写字符串 */
private fun appVersionName(context: android.content.Context): String = try {
    "版本 ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}"
} catch (_: Exception) {
    ""
}

/**
 * 设置界面（内嵌在主页中）
 * @param onLogout 退出登录：清凭据 → 停服务 → 回登录页（由 MainApp 传入并已实现跳转）
 */
@Composable
fun SettingsScreen(
    active: ServerConnection?,
    onLogout: () -> Unit,
    avatarUrl: String = "",
    localAvatar: java.io.File? = null,
    onChangeAvatar: (() -> Unit)? = null,
    onOpenDevices: (() -> Unit)? = null,
    onOpenGroup: (() -> Unit)? = null,
    onOpenMonitor: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val settingsRepository = remember { SettingsRepository(context) }
    val appVersionName = remember { appVersionName(context) }
    val settings by settingsRepository.settings.collectAsState()
    val scrollState = rememberScrollState()
    val callsign = active?.callsign?.ifBlank { null } ?: settings.callsign
    val dmrId = active?.dmrId ?: settings.dmrId
    var confirmLogout by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<BroadcastSchedule?>(null) }

    var ssid by rememberSaveable(settings.ssid) { mutableStateOf(settings.ssid.toString()) }
    var codec by rememberSaveable(settings.codec) { mutableStateOf(settings.codec) }
    var volume by rememberSaveable(settings.volume) { mutableStateOf(settings.volume) }
    var gain by rememberSaveable(settings.gain) { mutableStateOf(settings.gain) }
    var screenOffPtt by rememberSaveable(settings.screenOffPtt) { mutableStateOf(settings.screenOffPtt) }
    var autoConnect by rememberSaveable(settings.autoConnect) { mutableStateOf(settings.autoConnect) }
    var pttKeyCode by rememberSaveable(settings.pttKeyCode) { mutableStateOf(settings.pttKeyCode.toString()) }
    var rogerBeep by rememberSaveable(settings.rogerBeep) { mutableStateOf(settings.rogerBeep) }

    // 定时播报任务列表（增删改直接落库，不走底部"保存设置"）
    val schedules = settings.broadcastSchedules
    var showScheduleEditor by remember { mutableStateOf(false) }
    var editingSchedule by remember { mutableStateOf<BroadcastSchedule?>(null) }

    val validSsid = ssid.toIntOrNull() in 1..255
    val validKey = pttKeyCode.toIntOrNull() in 1..65535
    val changed = ssid != settings.ssid.toString() || codec != settings.codec ||
        volume != settings.volume || gain != settings.gain || screenOffPtt != settings.screenOffPtt ||
        autoConnect != settings.autoConnect || pttKeyCode != settings.pttKeyCode.toString() ||
        rogerBeep != settings.rogerBeep

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scrollState).padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            if (onChangeAvatar != null || onOpenDevices != null) {
                SettingsSection(title = "账号") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = onChangeAvatar != null) { onChangeAvatar?.invoke() },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(url = avatarUrl, localFile = localAvatar, size = 48.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(callsign.ifEmpty { "未登录" }, color = TextPrimary, fontWeight = FontWeight.Bold,
                                fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(active?.name ?: "未连接服务器", color = TextSecondary, fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("更换头像", fontSize = 14.sp, color = BrandPurple)
                    }
                    HorizontalDivider(color = Divider)
                    if (onOpenDevices != null) {
                        SettingsLink("我的设备", "设备参数和 AT 指令", onOpenDevices)
                    }
                    if (onOpenGroup != null) {
                        SettingsLink("群组详情", "当前频道里的全部设备", onOpenGroup)
                    }
                    if (onOpenMonitor != null) {
                        SettingsLink("实时监听", "查看各频道的发话人并选择收听", onOpenMonitor)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // 设备信息
            SettingsSection(title = stringResource(R.string.device_info)) {
                if (callsign.isNotEmpty() && dmrId != 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.callsign), fontSize = 12.sp, color = TextSecondary)
                            Text(
                                callsign,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = BrandPurple
                            )
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text(stringResource(R.string.dmr_id), fontSize = 12.sp, color = TextSecondary)
                            Text(
                                dmrId.toString(),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = BrandPurple
                            )
                        }
                    }
                } else {
                    Text(
                        "登录后自动获取呼号和 DMR ID",
                        fontSize = 14.sp,
                        color = TextSecondary
                    )
                }

                // SSID
                OutlinedTextField(
                    value = ssid,
                    onValueChange = { ssid = it.filter(Char::isDigit).take(3) },
                    isError = !validSsid,
                    colors = hamFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("SSID（默认 179）") },
                    supportingText = { Text(if (validSsid) "下次连接时使用" else "请输入 1 到 255 之间的数字") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    placeholder = { Text("179") }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 音频设置
            SettingsSection(title = "音频设置") {
                Text(stringResource(R.string.codec_format), fontSize = 14.sp, color = TextSecondary)
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioCodec.entries.forEach { item ->
                        Row(
                            Modifier.weight(1f).selectable(
                                selected = codec == item, role = Role.RadioButton, onClick = { codec = item }
                            ).heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = codec == item, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (item == AudioCodec.G711) stringResource(R.string.codec_g711) else stringResource(R.string.codec_opus), fontWeight = FontWeight.Medium)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(stringResource(R.string.volume, volume), fontSize = 14.sp, color = TextSecondary)
                Slider(
                    value = volume.toFloat(),
                    onValueChange = { volume = it.toInt() },
                    valueRange = 0f..100f,
                    modifier = Modifier.fillMaxWidth(),
                    colors = SliderDefaults.colors(
                        thumbColor = BrandPurple,
                        activeTrackColor = BrandPurple
                    )
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text("增益: ${"%.1f".format(gain)}x", fontSize = 14.sp, color = TextSecondary)
                Slider(
                    value = gain,
                    onValueChange = { gain = it },
                    valueRange = 0.5f..3.0f,
                    modifier = Modifier.fillMaxWidth(),
                    colors = SliderDefaults.colors(
                        thumbColor = BrandPurple,
                        activeTrackColor = BrandPurple
                    )
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 对讲设置
            SettingsSection(title = "对讲设置") {
                SettingSwitch(stringResource(R.string.screen_off_ptt), screenOffPtt) { screenOffPtt = it }
                SettingSwitch("自动连接", autoConnect) { autoConnect = it }
                SettingsLink(stringResource(R.string.keep_alive), "管理系统电池优化", onClick = {
                    try {
                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(context, "请在系统设置中管理电池优化", Toast.LENGTH_SHORT).show()
                    }
                })

                Spacer(modifier = Modifier.height(8.dp))

                Text(stringResource(R.string.ptt_key), fontSize = 14.sp, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = pttKeyCode,
                        onValueChange = { pttKeyCode = it.filter(Char::isDigit).take(5) },
                        colors = hamFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        isError = !validKey,
                        label = { Text("按键码") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
                Text(
                    if (validKey) "24 自动适配设备 · 25 音量减 · 262 专用键" else "请输入有效的按键码",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 尾音设置：松开 PTT 后自动追加的结束提示音
            SettingsSection(title = "尾音 (Roger Beep)") {
                Text("松开 PTT 后自动发送", fontSize = 13.sp, color = TextSecondary)
                RogerBeepStyle.entries.forEach { style ->
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).selectable(
                            selected = rogerBeep == style, role = Role.RadioButton, onClick = { rogerBeep = style }
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = rogerBeep == style, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Text(style.label, modifier = Modifier.align(Alignment.CenterVertically), fontSize = 14.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 定时播报任务：到点自动 TTS 播报（增删改即时生效，无需点保存）
            SettingsSection(title = "定时播报") {
                if (schedules.isEmpty()) {
                    Text("还没有任务。到点自动用语音播报设定文字。", fontSize = 13.sp, color = TextSecondary)
                } else {
                    schedules.forEach { schedule ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(schedule.name.ifEmpty { "未命名" }, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text(
                                    text = scheduleDescription(schedule),
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = schedule.content.take(20),
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    maxLines = 1
                                )
                            }
                            // 启用开关
                            Switch(
                                checked = schedule.enabled,
                                onCheckedChange = { enabled ->
                                    settingsRepository.updateSchedule(schedule.copy(enabled = enabled))
                                },
                                colors = SwitchDefaults.colors(checkedTrackColor = BrandPurple)
                            )
                            // 编辑
                            IconButton(onClick = {
                                editingSchedule = schedule
                                showScheduleEditor = true
                            }) {
                                Icon(Icons.Filled.Edit, contentDescription = "编辑", tint = TextSecondary)
                            }
                            // 删除
                            IconButton(onClick = {
                                deleting = schedule
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除", tint = Error)
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        editingSchedule = null   // null = 新建
                        showScheduleEditor = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("添加定时播报")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 关于
            SettingsSection(title = "关于") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Info,
                        contentDescription = null,
                        tint = BrandPurple,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text("78HAM 业余无线电对讲", fontWeight = FontWeight.Medium)
                        Text(appVersionName, fontSize = 12.sp, color = TextSecondary)
                    }
                }

                // 退出登录：只在已登录（有账号）时显示
                if (settings.hasSavedLogin) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { confirmLogout = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Error)
                    ) {
                        Text(stringResource(R.string.logout))
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

        }

        if (changed) {
            Button(
                onClick = {
                    settingsRepository.saveSettings(settings.copy(
                        ssid = ssid.toInt(), codec = codec, volume = volume, gain = gain,
                        screenOffPtt = screenOffPtt, pttKeyCode = pttKeyCode.toInt(),
                        autoConnect = autoConnect, rogerBeep = rogerBeep
                    ))
                    Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
                },
                enabled = validSsid && validKey,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 52.dp)
            ) {
                Text("保存设置", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录？") },
            text = { Text("将断开所有服务器并清除本机保存的登录凭据。服务器地址、通联记录和其他偏好设置会保留。") },
            confirmButton = { TextButton(onClick = { confirmLogout = false; onLogout() }) { Text(stringResource(R.string.logout), color = Error) } },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    deleting?.let { schedule ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除定时播报？") },
            text = { Text(schedule.name.ifBlank { schedule.content }) },
            confirmButton = {
                TextButton(onClick = { settingsRepository.removeSchedule(schedule.id); deleting = null }) {
                    Text("删除", color = Error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    // 定时播报编辑对话框（新建/编辑共用）
    if (showScheduleEditor) {
        ScheduleEditorDialog(
            existing = editingSchedule,
            onSave = { schedule ->
                settingsRepository.addSchedule(schedule)
                showScheduleEditor = false
            },
            onDismiss = { showScheduleEditor = false }
        )
    }
}

/** 定时播报列表里的一行描述：模式 + 时间 */
private fun scheduleDescription(schedule: BroadcastSchedule): String = when (schedule.mode) {
    ScheduleMode.EVERY_MINUTE -> "每分钟播报"
    ScheduleMode.EVERY_5_MIN -> "每 5 分钟播报"
    ScheduleMode.EVERY_15_MIN -> "每 15 分钟播报"
    ScheduleMode.DAILY -> "每天 %02d:%02d".format(schedule.hour, schedule.minute)
}

/**
 * 定时播报编辑对话框：名称、模式、时间（仅 DAILY）、播报文字。
 * existing = null 时是新建，给默认值。
 */
@Composable
private fun ScheduleEditorDialog(
    existing: BroadcastSchedule?,
    onSave: (BroadcastSchedule) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var mode by remember { mutableStateOf(existing?.mode ?: ScheduleMode.DAILY) }
    var hour by remember { mutableStateOf((existing?.hour ?: 12).toString()) }
    var minute by remember { mutableStateOf((existing?.minute ?: 0).toString()) }
    var content by remember { mutableStateOf(existing?.content ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text(if (existing == null) "添加定时播报" else "编辑定时播报", color = TextPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("任务名称") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = hamFieldColors()
                )

                // 播报模式选择
                Text("播报频率", fontSize = 13.sp, color = TextSecondary)
                Column {
                    ScheduleMode.entries.forEach { m ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = mode == m,
                                onClick = { mode = m }
                            )
                            Text(m.label, fontSize = 14.sp)
                        }
                    }
                }

                // DAILY 模式才显示时间输入
                if (mode == ScheduleMode.DAILY) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = hour,
                            onValueChange = { hour = it.filter { c -> c.isDigit() }.take(2) },
                            label = { Text("时 (0-23)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = hamFieldColors()
                        )
                        OutlinedTextField(
                            value = minute,
                            onValueChange = { minute = it.filter { c -> c.isDigit() }.take(2) },
                            label = { Text("分 (0-59)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = hamFieldColors()
                        )
                    }
                }

                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("播报文字") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    colors = hamFieldColors()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(BroadcastSchedule(
                        id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                        name = name.trim(),
                        mode = mode,
                        hour = hour.toIntOrNull()?.coerceIn(0, 23) ?: 12,
                        minute = minute.toIntOrNull()?.coerceIn(0, 59) ?: 0,
                        content = content.trim(),
                        enabled = existing?.enabled ?: true
                    ))
                },
                enabled = content.isNotBlank() && (mode != ScheduleMode.DAILY ||
                    (hour.toIntOrNull() in 0..23 && minute.toIntOrNull() in 0..59)),
                colors = ButtonDefaults.buttonColors(containerColor = BrandPurple)
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = TextSecondary) }
        }
    )
}

@Composable
private fun SettingSwitch(label: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), color = TextPrimary, fontWeight = FontWeight.Medium)
        Switch(enabled, onCheckedChange = null)
    }
}

@Composable
private fun SettingsLink(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = BrandPurple)
    }
}

@Composable
fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            fontSize = 16.sp,
            color = BrandPurple,
            fontWeight = FontWeight.Bold
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    }
}

package com.ham78.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ham78.app.R
import com.ham78.app.data.ServerConfig
import com.ham78.app.data.serverAddress
import com.ham78.app.data.serverPort
import com.ham78.app.network.ServerConnection
import com.ham78.app.ui.AccountField
import com.ham78.app.ui.HttpConfirmation
import com.ham78.app.ui.channelName
import com.ham78.app.ui.theme.Background
import com.ham78.app.ui.theme.BrandPurple
import com.ham78.app.ui.theme.Connected
import com.ham78.app.ui.theme.Connecting
import com.ham78.app.ui.theme.Divider
import com.ham78.app.ui.theme.Error
import com.ham78.app.ui.theme.SurfaceCard
import com.ham78.app.ui.theme.SurfaceElevated
import com.ham78.app.ui.theme.TextPrimary
import com.ham78.app.ui.theme.TextSecondary

@Composable
fun ServerScreen(
    serverConnections: List<ServerConnection>,
    savedServers: List<ServerConfig>,
    activeServerId: String,
    onConnect: (ServerConfig) -> Unit,
    onDisconnect: (String) -> Unit,
    onSwitchActive: (String) -> Unit,
    onAddServer: (ServerConfig) -> Unit,
    onRemoveServer: (String) -> Unit
) {
    var edit by remember { mutableStateOf<ServerConfig?>(null) }
    var removing by remember { mutableStateOf<ServerConfig?>(null) }
    val connectedIds = serverConnections.map { it.serverId }.toSet()
    val offline = savedServers.filterNot { it.id in connectedIds }
    val count = serverConnections.size + offline.size
    val online = serverConnections.count { it.isOnline }

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("服务器", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("已连接 $online / $count 台", color = TextSecondary, fontSize = 13.sp)
                }
                Button(onClick = { edit = ServerConfig() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.Add, "添加服务器", Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加")
                }
            }
        }
        if (count == 0) item {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 44.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Outlined.Dns, null, Modifier.size(52.dp), tint = BrandPurple)
                Spacer(Modifier.height(14.dp))
                Text("还没有服务器", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("添加登录地址和账号后即可选择频道", color = TextSecondary, fontSize = 14.sp)
            }
        }
        items(serverConnections.sortedByDescending { it.serverId == activeServerId }, key = { it.serverId }) { server ->
            val active = activeServerId == server.serverId && server.isOnline
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(if (active) SurfaceElevated else SurfaceCard)
                    .clickable(enabled = server.isOnline, role = Role.Button,
                        onClickLabel = "设为当前对讲服务器") { onSwitchActive(server.serverId) }
                    .padding(start = 16.dp, top = 10.dp, end = 10.dp, bottom = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(server.name, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${server.serverHost}  ·  UDP ${server.serverPort}", color = TextSecondary,
                            fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onDisconnect(server.serverId) }) {
                        Icon(Icons.Rounded.PowerSettingsNew, "断开", tint = Error)
                    }
                }
                Row(
                    Modifier.padding(top = 9.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val tint = if (server.isOnline) Connected else Connecting
                    Box(Modifier.size(9.dp).clip(CircleShape).background(tint))
                    Spacer(Modifier.width(7.dp))
                    Text(if (active) "当前对讲" else server.statusText,
                        color = tint, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (server.isOnline) {
                        Text("   ${server.callsign}  ·  ${server.onlineCount} 在线",
                            Modifier.weight(1f), color = TextSecondary, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (server.isOnline) {
                    HorizontalDivider(Modifier.padding(top = 12.dp, end = 6.dp, bottom = 8.dp), color = Divider)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Groups, null, tint = BrandPurple)
                        Text(channelName(server), Modifier.weight(1f).padding(start = 8.dp),
                            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Rounded.ChevronRight, null, tint = BrandPurple)
                    }
                }
            }
        }
        if (offline.isNotEmpty()) item {
            Text("已保存", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
        }
        items(offline, key = { it.id }) { config ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SurfaceCard)
                    .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "更新登录账号") {
                    edit = config
                }.heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
                    Text(config.displayName, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${config.host}  ·  UDP ${config.port}", fontSize = 12.sp,
                        color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { if (config.hasCredentials) onConnect(config) else edit = config }) {
                    Text(if (config.hasCredentials) "连接" else stringResource(R.string.login))
                }
                IconButton(onClick = { removing = config }) { Icon(Icons.Outlined.Delete, "删除", tint = Error) }
            }
        }
    }
    removing?.let { target ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除服务器？") },
            text = { Text("将从本机移除「${target.displayName}」和保存的登录信息。") },
            confirmButton = {
                TextButton(onClick = { onRemoveServer(target.id); removing = null }) { Text("删除", color = Error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    edit?.let { seed ->
        ServerEditor(seed, savedServers, onDismiss = { edit = null }) {
            edit = null
            onAddServer(it)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerEditor(
    seed: ServerConfig, saved: List<ServerConfig>,
    onDismiss: () -> Unit, onSubmit: (ServerConfig) -> Unit
) {
    val creating = seed.id.isEmpty()
    var label by remember { mutableStateOf(seed.name) }
    var host by remember { mutableStateOf(seed.host) }
    var portText by remember { mutableStateOf(seed.port.toString()) }
    var username by remember { mutableStateOf(seed.username) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<ServerConfig?>(null) }
    val address = serverAddress(host)
    val port = serverPort(portText)
    val duplicate = creating && saved.any { it.id == "$address:$port" }
    val valid = address != null && port != null && username.isNotBlank() && password.isNotEmpty() && !duplicate

    fun submit() {
        if (!valid) return
        val config = ServerConfig(
            id = if (creating) "$address:$port" else seed.id,
            name = label.trim().ifBlank { address }, host = address, port = port,
            username = username.trim(), password = password, autoConnect = true
        )
        if (address.startsWith("http://", ignoreCase = true)) confirm = config else onSubmit(config)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Background
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (creating) "添加服务器" else "更新登录账号",
                    Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
            }
            AccountField(label, { label = it }, "名称（选填）", Icons.AutoMirrored.Outlined.Label)
            AccountField(host, { host = it }, stringResource(R.string.server_address), Icons.Outlined.Storage,
                KeyboardType.Uri, enabled = creating, invalid = address == null)
            AccountField(portText, { portText = it.filter(Char::isDigit).take(5) }, stringResource(R.string.server_port),
                Icons.Outlined.Numbers, KeyboardType.Number, enabled = creating, invalid = port == null)
            val hint = when {
                address == null -> "请填写有效的服务器地址"
                port == null -> "端口范围为 1 至 65535"
                duplicate -> "此服务器已保存，请从服务器列表连接"
                else -> ""
            }
            if (hint.isNotEmpty()) Text(hint, color = Error, fontSize = 13.sp)
            AccountField(username, { username = it }, stringResource(R.string.username), Icons.Outlined.Person)
            AccountField(password, { password = it }, stringResource(R.string.password), Icons.Outlined.Lock,
                KeyboardType.Password, onDone = ::submit)
            Button(onClick = ::submit, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = valid) {
                Text(if (creating) "添加并连接" else "保存并连接", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    confirm?.let { target ->
        HttpConfirmation(target.host, onDismiss = { confirm = null }) {
            confirm = null
            onSubmit(target)
        }
    }
}

package com.ham78.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ham78.app.BuildConfig
import com.ham78.app.R
import com.ham78.app.data.ServerConfig
import com.ham78.app.data.SettingsRepository
import com.ham78.app.data.serverAddress
import com.ham78.app.network.ApiClient
import com.ham78.app.ui.screens.OidcWebScreen
import com.ham78.app.ui.screens.RegisterScreen
import com.ham78.app.ui.theme.Background
import com.ham78.app.ui.theme.BrandPurple
import com.ham78.app.ui.theme.Connected
import com.ham78.app.ui.theme.Error
import com.ham78.app.ui.theme.HamTheme
import com.ham78.app.ui.theme.TalkGradient
import com.ham78.app.ui.theme.TextPrimary
import com.ham78.app.ui.theme.TextSecondary
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class LoginActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        radioSystemBars()
        setContent {
            HamTheme {
                LoginScreen {
                    startActivity(Intent(this, MainActivity::class.java))
                    finish()
                }
            }
        }
    }
}

private enum class Entry { LOGIN, REGISTER, OIDC }

@Composable
internal fun LoginScreen(onEnter: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { SettingsRepository(context) }
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var ready by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var pending by remember { mutableStateOf<Entry?>(null) }
    var page by rememberSaveable { mutableStateOf(Entry.LOGIN) }
    var oidcButton by remember { mutableStateOf("") }
    val host = serverAddress(address)
    val canSubmit = host != null && username.isNotBlank() && password.isNotEmpty() && !busy && ready

    LaunchedEffect(Unit) {
        if (ready) return@LaunchedEffect
        repo.ready.first { it }
        val saved = repo.loadSettings()
        if (saved.autoConnect && saved.hasSavedLogin) {
            onEnter()
        } else {
            address = saved.serverAddress
            username = saved.username
            ready = true
        }
    }

    LaunchedEffect(host, ready) {
        oidcButton = ""
        if (!ready || host == null) return@LaunchedEffect
        delay(400)
        val config = ApiClient.getOidcConfig(host).getOrNull()
        if (config?.enabled == true) oidcButton = config.buttonName.ifBlank { "OIDC 登录" }
    }

    fun login(token: String? = null) {
        val target = host ?: return
        val account = username.trim()
        val secret = if (token == null) password else ""
        if (busy || (token == null && !canSubmit)) return
        busy = true
        error = ""
        status = ""
        scope.launch {
            try {
                val user = if (token == null) {
                    ApiClient.login(target, account, secret).getOrThrow()
                } else {
                    ApiClient.setTokenForServer(target, token)
                    ApiClient.getUserInfo(target).getOrThrow().also {
                        check(it.callsign.isNotBlank()) { "未获取到呼号" }
                    }
                }
                val current = repo.loadSettings()
                val config = ServerConfig(
                    id = "$target:60050", name = target, host = target, port = 60050,
                    username = if (token == null) account else user.username.ifBlank { user.callsign },
                    password = secret, authToken = token, autoConnect = true
                )
                withContext(Dispatchers.IO) {
                    repo.saveSettings(current.copy(
                        username = config.username, password = secret, serverAddress = target,
                        serverPort = config.port, callsign = user.callsign, dmrId = user.dmrId,
                        autoConnect = true, preferredServerId = config.id,
                        servers = listOf(config) + current.servers.filterNot { it.id == config.id }
                    ))
                }
                onEnter()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApiClient.clearTokenForServer(target)
                error = "登录失败，请检查服务器地址和账号。${e.message.orEmpty()}"
            } finally {
                busy = false
            }
        }
    }

    fun proceed(action: Entry, confirmed: Boolean = false) {
        val target = host ?: return
        if (busy) return
        if (!confirmed && target.startsWith("http://", ignoreCase = true)) {
            pending = action
        } else if (action == Entry.LOGIN) {
            login()
        } else {
            page = action
            error = ""
            status = ""
        }
    }

    if (!ready) {
        Box(Modifier.fillMaxSize().background(Background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    if (page != Entry.LOGIN && host != null) {
        BackHandler { page = Entry.LOGIN }
        Box(Modifier.fillMaxSize().background(Background).safeDrawingPadding()) {
            if (page == Entry.OIDC) {
                val base = if ("://" in host) host else "https://$host"
                OidcWebScreen(
                    url = "$base/user/oidc/login",
                    onToken = { page = Entry.LOGIN; login(it) },
                    onError = { page = Entry.LOGIN; error = it.ifBlank { "OIDC 登录失败" } },
                    onCancel = { page = Entry.LOGIN }
                )
            } else {
                RegisterScreen(host, onBack = { page = Entry.LOGIN }) {
                    page = Entry.LOGIN
                    status = it
                }
            }
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Background)) {
        val compact = maxHeight < 700.dp
        RadioSky(if (compact) 132.dp else 204.dp)
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 500.dp).fillMaxSize()
                .safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = if (compact) 18.dp else 26.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Spacer(Modifier.height(if (compact) 12.dp else 30.dp))
            BrandLockup(large = !compact)
            Spacer(Modifier.height(if (compact) 12.dp else 42.dp))
            Text("登录电台", color = TextPrimary, fontSize = if (compact) 23.sp else 30.sp,
                fontWeight = FontWeight.Bold)
            if (!compact) {
                Text("使用 NRL 账号连接服务器", color = TextSecondary, fontSize = 15.sp,
                    modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(if (compact) 10.dp else 24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp)) {
                AccountField(
                    address, { address = it; error = "" }, stringResource(R.string.server_address), Icons.Outlined.Storage,
                    KeyboardType.Uri, !busy, invalid = host == null && address.isNotBlank()
                )
                if (host == null && address.isNotBlank()) {
                    Text("请输入域名、IP 或完整 HTTP(S) 地址", color = Error, fontSize = 13.sp)
                }
                AccountField(username, { username = it; error = "" }, stringResource(R.string.username), Icons.Outlined.Person, enabled = !busy)
                AccountField(password, { password = it; error = "" }, stringResource(R.string.password), Icons.Outlined.Lock,
                    KeyboardType.Password, !busy, onDone = { if (canSubmit) proceed(Entry.LOGIN) })
            }
            if (error.isNotEmpty() || status.isNotEmpty()) {
                Text(error.ifBlank { status }, Modifier.padding(top = 12.dp), fontSize = 14.sp,
                    color = if (error.isNotEmpty()) Error else Connected)
            }
            Spacer(Modifier.height(if (compact) 14.dp else 24.dp))
            Button(
                onClick = { proceed(Entry.LOGIN) }, enabled = canSubmit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .then(if (canSubmit) Modifier.background(TalkGradient, CircleShape) else Modifier),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent, contentColor = Color.White,
                    disabledContainerColor = Color(0xFFE8DCF1), disabledContentColor = Color(0xFF715C80)
                )
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(if (busy) "正在连接…" else "登录并连接", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            if (oidcButton.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { proceed(Entry.OIDC) }, enabled = !busy && host != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                ) { Text(oidcButton, fontSize = 15.sp, color = BrandPurple) }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { proceed(Entry.REGISTER) }, enabled = !busy && host != null) { Text("注册账号") }
                TextButton(onClick = onEnter, enabled = !busy) { Text("稍后连接", color = TextSecondary) }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "78HAM  ${BuildConfig.VERSION_NAME}  ·  业余无线电对讲",
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 18.dp),
                color = TextSecondary, fontSize = 12.sp
            )
        }
    }
    pending?.let { action ->
        HttpConfirmation(address.trim(), onDismiss = { pending = null }) {
            pending = null
            proceed(action, confirmed = true)
        }
    }
}

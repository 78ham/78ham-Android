package com.ham78.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.ham78.app.network.ApiClient
import com.ham78.app.ui.AccountField
import com.ham78.app.ui.compressJpeg
import com.ham78.app.ui.theme.BrandPurple
import com.ham78.app.ui.theme.Error
import com.ham78.app.ui.theme.TextOnPrimary
import com.ham78.app.ui.theme.TextPrimary
import com.ham78.app.ui.theme.TextSecondary
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 应用内注册。执照照片和表单一并提交，成功后等管理员审核，不直接登录。
 */
@Composable
fun RegisterScreen(
    serverHost: String,
    onBack: () -> Unit,
    onSubmitted: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var callsign by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var mail by remember { mutableStateOf("") }
    var agreed by remember { mutableStateOf(false) }
    var license by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { compressJpeg(context, uri, File(context.cacheDir, "license.jpg")) }
            }
            license = result.getOrNull()
            error = result.exceptionOrNull()?.message.orEmpty()
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !busy) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回登录")
            }
            Column(Modifier.weight(1f)) {
                Text("注册账号", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(serverHost, color = TextSecondary, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            "请填写电台资料并上传操作证和执照。提交后需等待管理员审核。",
            color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp
        )
        AccountField(callsign, { callsign = it.uppercase() }, stringResource(R.string.callsign),
            Icons.Outlined.CellTower, enabled = !busy)
        AccountField(name, { name = it }, "姓名", Icons.Outlined.Person, enabled = !busy)
        AccountField(phone, { phone = it }, "手机号", Icons.Outlined.Phone, KeyboardType.Phone, !busy)
        AccountField(password, { password = it }, stringResource(R.string.password),
            Icons.Outlined.Lock, KeyboardType.Password, !busy)
        AccountField(address, { address = it }, "地址", Icons.Outlined.LocationOn, enabled = !busy)
        AccountField(mail, { mail = it }, "邮箱", Icons.Outlined.Email, KeyboardType.Email, !busy)
        OutlinedButton(onClick = { picker.launch("image/*") }, enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (license == null) "上传操作证和电台执照" else "已选择执照照片，点击更换")
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(agreed, enabled = !busy, role = Role.Checkbox) { agreed = it },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = agreed, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp))
            Text("我确认持有有效执照，并同意提交审核", color = TextSecondary, fontSize = 14.sp)
        }
        if (error.isNotEmpty()) Text(error, color = Error, fontSize = 13.sp)
        Button(
            onClick = {
                val photo = license
                val why = validate(callsign, name, phone, password, address, mail, photo, agreed)
                if (why != null) {
                    error = why
                    return@Button
                }
                if (photo == null) return@Button
                busy = true
                error = ""
                scope.launch {
                    val result = ApiClient.register(
                        serverHost,
                        mapOf(
                            "callsign" to callsign.trim(),
                            "name" to name.trim(),
                            "phone" to phone.trim(),
                            "password" to password,
                            "address" to address.trim(),
                            "mail" to mail.trim()
                        ),
                        photo
                    )
                    busy = false
                    result.fold(
                        onSuccess = { onSubmitted(it) },
                        onFailure = { error = it.message ?: "注册失败" }
                    )
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = BrandPurple, contentColor = TextOnPrimary)
        ) { Text(if (busy) "提交中..." else "提交注册") }
        Spacer(Modifier.height(8.dp))
    }
}

private fun validate(
    callsign: String,
    name: String,
    phone: String,
    password: String,
    address: String,
    mail: String,
    license: File?,
    agreed: Boolean
): String? {
    if (!agreed) return "请先确认执照并同意提交审核"
    if (!Regex("^[A-Z0-9]{5,6}$").matches(callsign.trim())) return "呼号只能是 5-6 位大写字母和数字"
    if (name.isBlank()) return "请输入姓名"
    if (!Regex("^\\d{11,}$").matches(phone.trim())) return "请输入 11 位以上数字的手机号"
    if (password.isBlank()) return "请输入密码"
    if (address.isBlank()) return "请输入地址"
    if (!Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(mail.trim())) return "请输入有效的邮箱地址"
    if (license == null) return "请上传操作证和电台执照"
    return null
}

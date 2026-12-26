package com.ham78.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ham78.app.ui.theme.BrandPurple

@Composable
internal fun AccountField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    type: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
    invalid: Boolean = false,
    onDone: (() -> Unit)? = null
) {
    val secret = type == KeyboardType.Password
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, enabled = enabled, singleLine = true, isError = invalid,
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        label = { Text(label) }, leadingIcon = { Icon(icon, null, tint = BrandPurple) },
        trailingIcon = if (secret) {{
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    if (visible) "隐藏密码" else "显示密码"
                )
            }
        }} else null,
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = type, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next
        ),
        keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
        colors = hamFieldColors()
    )
}

@Composable
internal fun HttpConfirmation(host: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("使用不加密的连接？") },
        text = { Text("$host 使用 HTTP。登录凭据和提交的资料将以明文传输。建议改用 HTTPS。") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("仍要连接") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("返回修改") } }
    )
}

package com.ham78.app.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 登录和添加服务器共用地址规则，保留裸域名、HTTP 路径和已有配置的键。 */
fun serverAddress(input: String): String? {
    val address = input.trim().trimEnd('/')
    if (address.isBlank() || address.any { it.isWhitespace() } || '\\' in address) return null
    val raw = if ("://" in address) address else "https://$address"
    val url = raw.toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) return null
    if ("://" !in address && address.endsWith(':')) return null
    return address
}

fun serverPort(input: String): Int? = input.toIntOrNull()?.takeIf { it in 1..65535 }

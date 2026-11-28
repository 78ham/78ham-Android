package com.ham78.app.util

import android.util.Log
import com.ham78.app.BuildConfig

/**
 * 统一日志入口。
 *
 * - release 包默认不输出（避免 token、呼号、服务器地址进 logcat）；
 * - 消息里的敏感字段（x-token / token / password）在打印前打码；
 * - 调用方式与 android.util.Log 一致，便于全局替换。
 */
object AppLog {

    private val enabled: Boolean = BuildConfig.DEBUG

    private val SENSITIVE = Regex(
        "(?i)(x-token|token|password|passwd|pwd|authorization)([\"']?\\s*[:=]\\s*[\"']?)([^\"',&\\s}]+)"
    )

    private fun redact(message: String): String =
        SENSITIVE.replace(message) { m -> "${m.groupValues[1]}${m.groupValues[2]}***" }

    fun d(tag: String, msg: String) {
        if (enabled) Log.d(tag, redact(msg))
    }

    fun i(tag: String, msg: String) {
        if (enabled) Log.i(tag, redact(msg))
    }

    fun w(tag: String, msg: String) {
        if (enabled) Log.w(tag, redact(msg))
    }

    fun w(tag: String, msg: String, tr: Throwable) {
        if (enabled) Log.w(tag, redact(msg), tr)
    }

    fun e(tag: String, msg: String) {
        if (enabled) Log.e(tag, redact(msg))
    }

    fun e(tag: String, msg: String, tr: Throwable) {
        if (enabled) Log.e(tag, redact(msg), tr)
    }
}
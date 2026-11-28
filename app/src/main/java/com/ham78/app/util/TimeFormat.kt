package com.ham78.app.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 线程安全的 HH:mm:ss 时间格式化。
 *
 * [SimpleDateFormat] 本身不是线程安全的：多个服务器线程同时调用会把内部 Calendar
 * 改写串，出现错乱时间戳甚至 ArrayIndexOutOfBoundsException。
 * 这里用 ThreadLocal 每个线程各持一份实例，既保证安全，又保留 SimpleDateFormat
 * 对 minSdk 23 的兼容性（java.time 要开 core library desugaring 才能用）。
 */
object TimeFormat {

    private val local = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }

    fun hhmmss(now: Date = Date()): String = local.get()!!.format(now)
}
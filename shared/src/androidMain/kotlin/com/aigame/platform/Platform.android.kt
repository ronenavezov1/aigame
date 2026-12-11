package com.aigame.platform

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// java.time קיים באנדרואיד מ-API 26 — ואצלנו המינימום 30.
private val WITH_SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
private val WITHOUT_SECONDS = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

actual fun nowMillis(): Long = System.currentTimeMillis()

actual fun clockText(epochMillis: Long, seconds: Boolean): String =
    (if (seconds) WITH_SECONDS else WITHOUT_SECONDS).format(Instant.ofEpochMilli(epochMillis))

/** ל-Logcat. ה-{} מוחלפים כאן — Logcat לא יודע לעשות את זה. */
internal actual fun writeLog(level: LogLevel, name: String, message: String, args: Array<out Any?>) {
    val (text, thrown) = formatLog(message, args)
    when (level) {
        LogLevel.INFO -> android.util.Log.i(name, text, thrown)
        LogLevel.WARN -> android.util.Log.w(name, text, thrown)
        LogLevel.ERROR -> android.util.Log.e(name, text, thrown)
    }
}

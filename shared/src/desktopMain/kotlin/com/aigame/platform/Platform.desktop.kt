package com.aigame.platform

import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val WITH_SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
private val WITHOUT_SECONDS = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

actual fun nowMillis(): Long = System.currentTimeMillis()

actual fun clockText(epochMillis: Long, seconds: Boolean): String =
    (if (seconds) WITH_SECONDS else WITHOUT_SECONDS).format(Instant.ofEpochMilli(epochMillis))

/** slf4j עושה את ה-{} ואת החריגה בעצמו — מעבירים כמו שזה. */
internal actual fun writeLog(level: LogLevel, name: String, message: String, args: Array<out Any?>) {
    val logger = LoggerFactory.getLogger(name) // slf4j שומר את ה-logger לפי שם — זו שליפה, לא יצירה
    when (level) {
        LogLevel.INFO -> logger.info(message, *args)
        LogLevel.WARN -> logger.warn(message, *args)
        LogLevel.ERROR -> logger.error(message, *args)
    }
}

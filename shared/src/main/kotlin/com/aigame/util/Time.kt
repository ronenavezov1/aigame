package com.aigame.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

// ============================================================
//  שעה מקומית ומספרים לתצוגה וללוג.
// ============================================================

private val WITH_SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
private val WITHOUT_SECONDS = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

/** השעה המקומית של [epochMillis]: "HH:mm:ss", או "HH:mm" כש-[seconds] = false. */
fun clockText(epochMillis: Long, seconds: Boolean = true): String =
    (if (seconds) WITH_SECONDS else WITHOUT_SECONDS).format(Instant.ofEpochMilli(epochMillis))

/** [value] עם [places] ספרות אחרי הנקודה, מעוגל חצי למעלה — כמו "%.Nf".format(value). */
fun fixed(value: Double, places: Int): String {
    val scale = 10.0.pow(places).toLong()
    val units = floor(abs(value) * scale + 0.5).toLong()
    val sign = if (value < 0 && units != 0L) "-" else ""
    val whole = units / scale
    if (places == 0) return "$sign$whole"
    return "$sign$whole." + (units % scale).toString().padStart(places, '0')
}

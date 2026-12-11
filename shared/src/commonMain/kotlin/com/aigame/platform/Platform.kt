package com.aigame.platform

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow

// ============================================================
//  מה שהקוד המשותף צריך מהפלטפורמה — שעון, שעה מקומית, לוג.
//  כל אחד מחליף משהו שעבד רק ב-JVM (System.currentTimeMillis,
//  java.time, String.format, slf4j), ומחזיר בדיוק אותו דבר.
// ============================================================

/** הזמן עכשיו, במילישניות מ-1970 — כמו System.currentTimeMillis. */
expect fun nowMillis(): Long

/** השעה המקומית של [epochMillis]: "HH:mm:ss", או "HH:mm" כש-[seconds] = false. */
expect fun clockText(epochMillis: Long, seconds: Boolean = true): String

/** [value] עם [places] ספרות אחרי הנקודה, מעוגל חצי למעלה — כמו "%.Nf".format(value). */
fun fixed(value: Double, places: Int): String {
    val scale = 10.0.pow(places).toLong()
    val units = floor(abs(value) * scale + 0.5).toLong()
    val sign = if (value < 0 && units != 0L) "-" else ""
    val whole = units / scale
    if (places == 0) return "$sign$whole"
    return "$sign$whole." + (units % scale).toString().padStart(places, '0')
}

/**
 * {} בלוג. גם ה-} מוברח: מנוע הביטויים של אנדרואיד (ICU) לא מקבל את הדפוס \{},
 * וזה הפיל את האפליקציה בשורת הלוג הראשונה. ב-Java במחשב שתי הצורות עובדות.
 */
private val HOLE = Regex("\\{\\}")

/**
 * כמו slf4j: כל {} מוחלף בארגומנט הבא. חריגה בסוף שלא קיבלה {} מוחזרת לחוד —
 * הלוג מדפיס אותה עם ה-stack trace.
 */
fun formatLog(message: String, args: Array<out Any?>): Pair<String, Throwable?> {
    val holes = HOLE.findAll(message).count()
    val last = args.lastOrNull()
    val thrown = if (last is Throwable && holes < args.size) last else null
    val values = if (thrown != null) args.dropLast(1) else args.toList()

    var next = 0
    val text = HOLE.replace(message) { hole -> if (next < values.size) values[next++].toString() else hole.value }
    return text to thrown
}

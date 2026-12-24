package com.aigame.audio

import kotlin.math.sqrt

/**
 * עוצמה 0..1 של PCM בן 16 ביט little-endian.
 *
 * אותו חישוב משמש את טבעת ההקשבה (מהמיקרופון) ואת הפה (מהקול של
 * המארח). RMS ולא שיא: שיא קופץ על כל עיצור, RMS נראה כמו דיבור.
 * מוגבר פי 4 כי דיבור רגיל רחוק מאוד מהעוצמה המלאה.
 */
fun pcmLevel(buf: ByteArray, n: Int): Float = (pcmRms(buf, n) * 4).toFloat().coerceIn(0f, 1f)

/**
 * ה-RMS האמיתי, 0..1, של [n] הבתים הראשונים של PCM בן 16 ביט little-endian — בלי ההגברה.
 * מולו נמדד דיבור ביחס לרעש של החדר: [pcmLevel] חתוך ב-1, ובחדר רועש הוא כבר קרוב לתקרה.
 */
fun pcmRms(buf: ByteArray, n: Int = buf.size): Double {
    var sum = 0.0
    var i = 0
    while (i + 1 < n) {
        val sample = (buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)
        sum += sample.toDouble() * sample
        i += 2
    }
    return sqrt(sum / (n / 2).coerceAtLeast(1)) / 32768.0
}

/**
 * [n] הבתים הראשונים של PCM בן 16 ביט little-endian → דגימות בין ‎-1 ל-1 (חלקי 32768), כמו
 * pcmSamples — בלי כותרת WAV. ככה הגלאי של השם מעביר ל-sherpa את קטעי הקול של החדר.
 * בית אחרון בלי זוג — לא דגימה.
 */
fun pcm16ToFloats(pcm: ByteArray, n: Int = pcm.size): FloatArray =
    FloatArray(n / 2) { i -> ((pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)) / 32768f }

/** אותה עוצמה, מדגימות -1..1 (מה ש-pcmSamples מחזיר). [n] דגימות מ-[from]. */
fun floatLevel(samples: FloatArray, from: Int, n: Int): Float {
    var sum = 0.0
    for (i in from until from + n) sum += samples[i].toDouble() * samples[i]
    val rms = sqrt(sum / n.coerceAtLeast(1))
    return (rms * 4).toFloat().coerceIn(0f, 1f)
}

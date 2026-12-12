package com.aigame.audio

// ============================================================
//  WAV ב-Kotlin טהור — בלי javax.sound, שלא קיים באנדרואיד.
//
//    pcmSamples   WAV מונו של 16 ביט → דגימות בין ‎-1 ל-1, וקצב הדגימה
//    pcmData      איפה הדגימות יושבות בתוך ה-WAV — למי שקורא אותן ישר מהבתים
//    wavOf        PCM גולמי של 16 ביט → WAV (כותרת RIFF של 44 בתים)
// ============================================================

/**
 * הדגימות של WAV מונו של 16 ביט, בין ‎-1 ל-1, וקצב הדגימה. chunks שהוא לא
 * מכיר (LIST וכו') — מדלג. משהו אחר — IllegalArgumentException.
 */
fun pcmSamples(wav: ByteArray): Pair<FloatArray, Int> {
    val pcm = pcmData(wav)
    return FloatArray((pcm.to - pcm.from) / 2) { i -> wav.le16Signed(pcm.from + 2 * i) / 32768f } to pcm.rate
}

/** הדגימות של WAV מונו של 16 ביט: הבתים [from, to) — מספר זוגי שלהם — וקצב הדגימה. */
internal class PcmData(val from: Int, val to: Int, val rate: Int)

/** כמו [pcmSamples], בלי להמיר אף דגימה. אותם כללים: chunks לא מוכרים — מדלג; לא WAV מונו של 16 ביט — IllegalArgumentException. */
internal fun pcmData(wav: ByteArray): PcmData {
    require(wav.size >= 12 && wav.ascii(0) == "RIFF" && wav.ascii(8) == "WAVE") { "זה לא WAV (${wav.size} בתים)" }
    var channels = 0
    var bits = 0
    var rate = 0
    var pos = 12
    while (pos + 8 <= wav.size) {
        val id = wav.ascii(pos)
        val size = wav.le32(pos + 4)
        val body = pos + 8
        when (id) {
            "fmt " -> {
                channels = wav.le16(body + 2)
                rate = wav.le32(body + 4).toInt()
                bits = wav.le16(body + 14)
            }

            "data" -> {
                require(bits == 16 && channels == 1) { "צריך WAV מונו של 16 ביט, הגיע: $channels ערוצים, $bits ביט" }
                // הקלטה שנכתבה תוך כדי זרימה מציינת לפעמים גודל גדול מהקובץ — לוקחים מה שיש.
                val end = minOf(body + size, wav.size.toLong()).toInt()
                return PcmData(from = body, to = body + (end - body) / 2 * 2, rate = rate)
            }
        }
        pos = (body + size + (size and 1)).toInt() // chunk באורך אי-זוגי מרופד בבית
    }
    throw IllegalArgumentException("אין נתוני קול ב-WAV")
}

/** עוטף PCM גולמי של 16 ביט little-endian בכותרת WAV. */
fun wavOf(pcm16: ByteArray, sampleRate: Int, channels: Int = 1): ByteArray {
    val header = ByteArray(44)
    header.putAscii(0, "RIFF")
    header.putLe32(4, 36 + pcm16.size)
    header.putAscii(8, "WAVE")
    header.putAscii(12, "fmt ")
    header.putLe32(16, 16)
    header.putLe16(20, 1) // PCM
    header.putLe16(22, channels)
    header.putLe32(24, sampleRate)
    header.putLe32(28, sampleRate * channels * 2)
    header.putLe16(32, channels * 2)
    header.putLe16(34, 16)
    header.putAscii(36, "data")
    header.putLe32(40, pcm16.size)
    return header + pcm16
}

private fun ByteArray.ascii(at: Int): String = (0 until 4).map { this[at + it].toInt().toChar() }.joinToString("")

private fun ByteArray.le16(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

private fun ByteArray.le16Signed(at: Int): Int = (this[at].toInt() and 0xFF) or (this[at + 1].toInt() shl 8)

private fun ByteArray.le32(at: Int): Long = (le16(at).toLong()) or (le16(at + 2).toLong() shl 16)

private fun ByteArray.putAscii(at: Int, text: String) = text.forEachIndexed { i, c -> this[at + i] = c.code.toByte() }

private fun ByteArray.putLe16(at: Int, value: Int) {
    this[at] = value.toByte()
    this[at + 1] = (value shr 8).toByte()
}

private fun ByteArray.putLe32(at: Int, value: Int) {
    putLe16(at, value and 0xFFFF)
    putLe16(at + 2, value ushr 16)
}

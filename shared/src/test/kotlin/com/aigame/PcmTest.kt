package com.aigame

import com.aigame.audio.floatLevel
import com.aigame.audio.pcm16ToFloats
import com.aigame.audio.pcmLevel
import com.aigame.audio.pcmRms
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** העוצמה שמזיזה את הפה: במחשב מבתים, באנדרואיד ממספרים עשרוניים. אותו פה בשניהם. */
class PcmTest {

    private val tone = FloatArray(480) { (0.3 * sin(2 * PI * 440 * it / 16_000)).toFloat() }

    private fun pcm16(samples: FloatArray) = ByteArray(samples.size * 2).also { bytes ->
        samples.forEachIndexed { i, f ->
            val s = (f * 32767).roundToInt()
            bytes[2 * i] = s.toByte()
            bytes[2 * i + 1] = (s shr 8).toByte()
        }
    }

    @Test
    fun `the level of float samples matches the level of the same sound in 16-bit PCM`() {
        val bytes = pcm16(tone)

        assertEquals(pcmLevel(bytes, bytes.size), floatLevel(tone, 0, tone.size), 0.01f)
    }

    @Test
    fun `a slice is measured on its own`() {
        val silenceThenTone = FloatArray(tone.size) + tone

        assertEquals(0f, floatLevel(silenceThenTone, 0, tone.size))
        assertTrue(floatLevel(silenceThenTone, tone.size, tone.size) > 0.5f)
    }

    /** RMS אמיתי, בלי ההגברה של pcmLevel (פי 4): מולו נמדד הדיבור ביחס לרעש של החדר. */
    @Test
    fun `rms of a constant sample`() {
        val pcm = pcmOf(0.125)

        assertEquals(0.125, pcmRms(pcm), 1e-9)
        assertEquals(0.5f, pcmLevel(pcm, pcm.size))
    }

    /** מה שהגלאי של השם מעביר ל-sherpa: דגימות בין ‎-1 ל-1. בית אחרון בלי זוג — לא דגימה. */
    @Test
    fun `pcm16 becomes floats in -1 to 1`() {
        val pcm = byteArrayOf(0x00, 0x40, 0x00, 0x80.toByte(), 0x7F)

        assertContentEquals(floatArrayOf(0.5f, -1f), pcm16ToFloats(pcm))
        assertContentEquals(floatArrayOf(0.5f), pcm16ToFloats(pcm, 2))
    }

    /** בית נמוך מ-0x80 ומעלה הוא שלילי ב-Byte — בלי "and 0xFF" הוא היה מוחק את הבית הגבוה. */
    @Test
    fun `a low byte of 0x80 and above is read as unsigned`() {
        val pcm = byteArrayOf(0xFF.toByte(), 0x00, 0x80.toByte(), 0x01)

        assertContentEquals(floatArrayOf(255 / 32768f, 384 / 32768f), pcm16ToFloats(pcm))
    }
}

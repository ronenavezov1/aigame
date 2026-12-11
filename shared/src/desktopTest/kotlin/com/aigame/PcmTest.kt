package com.aigame

import com.aigame.audio.floatLevel
import com.aigame.audio.pcmLevel
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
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
}

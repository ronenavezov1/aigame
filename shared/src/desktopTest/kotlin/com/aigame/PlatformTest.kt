package com.aigame

import com.aigame.platform.clockText
import com.aigame.platform.formatLog
import com.aigame.platform.fixed
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals

/** הכלים המשותפים מחליפים את מה שעבד רק ב-JVM — ומחזירים בדיוק אותו דבר. */
class PlatformTest {

    @Test
    fun `fixed decimals - like the old format`() {
        for (value in listOf(2.04, 3.06, 5.0, 0.25, 0.0123, 220.4, 0.63, -1.25, 0.0)) {
            for (places in 0..3) {
                assertEquals("%.${places}f".format(value), fixed(value, places), "$value, $places")
            }
        }
    }

    @Test
    fun `clock text is local time`() {
        val at = 1_765_000_000_000L
        fun old(pattern: String) = DateTimeFormatter.ofPattern(pattern).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(at))

        assertEquals(old("HH:mm:ss"), clockText(at))
        assertEquals(old("HH:mm"), clockText(at, seconds = false))
    }

    @Test
    fun `log arguments fill the braces - a trailing exception is kept apart`() {
        val e = IllegalStateException("x")

        assertEquals("a 1 b 2" to null, formatLog("a {} b {}", arrayOf(1, 2)))
        assertEquals("נכשל: z" to e, formatLog("נכשל: {}", arrayOf("z", e)))
    }
}

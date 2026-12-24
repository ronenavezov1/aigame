package com.aigame

import com.aigame.audio.Edge
import com.aigame.audio.SpeechEdges
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * מתי התחילו לענות ומתי סיימו — מול הרעש של החדר, בקטעים של 50ms.
 * ברעש 0.01: הסף להתחלה 0.025 (פי 2.5), הסף לסיום 0.015 (פי 1.5).
 */
class SpeechEdgesTest {

    private val noise = 0.01

    /** תשובה שכבר התחילה: 200ms של דיבור. */
    private fun started() = SpeechEdges().also { edges ->
        repeat(3) { edges.feed(0.1, noise) }
        assertEquals(Edge.STARTED, edges.feed(0.1, noise))
    }

    @Test
    fun `speech starts after 200 ms above the noise`() {
        val edges = SpeechEdges()

        // 150ms ואז ירידה מתחת לסף — זה לא רצוף, הספירה מתחילה מחדש.
        repeat(3) { assertNull(edges.feed(0.1, noise)) }
        assertNull(edges.feed(0.02, noise))

        repeat(3) { assertNull(edges.feed(0.1, noise)) }
        assertEquals(Edge.STARTED, edges.feed(0.1, noise))
        assertNull(edges.feed(0.1, noise)) // כל קצה — פעם אחת
    }

    /** Review Focus 1: רעש קבוע ב-0.2 — הסף להתחלה 0.5. */
    @Test
    fun `in a loud room only speech above the noise counts`() {
        val quiet = SpeechEdges()
        repeat(100) { assertNull(quiet.feed(0.3, noise = 0.2)) }

        val loud = SpeechEdges()
        repeat(3) { assertNull(loud.feed(0.6, noise = 0.2)) }
        assertEquals(Edge.STARTED, loud.feed(0.6, noise = 0.2))
    }

    @Test
    fun `a dip mid-sentence does not end it`() {
        val edges = started()

        // 0.02 — בין הסף לסיום (0.015) לסף להתחלה (0.025): לא שקט, גם שתי שניות.
        repeat(40) { assertNull(edges.feed(0.02, noise)) }

        // והוא מאפס את ספירת השקט: 950ms של שקט, קטע אחד של 0.02, עוד 950ms — עדיין לא סיימו.
        // השנייה מתחילה מחדש אחרי הקטע הזה, ונגמרת בקטע ה-20 של השקט.
        repeat(19) { assertNull(edges.feed(0.01, noise)) }
        assertNull(edges.feed(0.02, noise))
        repeat(19) { assertNull(edges.feed(0.01, noise)) }
        assertEquals(Edge.ENDED, edges.feed(0.01, noise))
    }

    @Test
    fun `it ends after a second near the noise`() {
        val edges = started()

        repeat(19) { assertNull(edges.feed(0.01, noise)) }
        assertEquals(Edge.ENDED, edges.feed(0.01, noise))

        // כל קצה — פעם אחת: גם דיבור חדש לא מתחיל אותה מחדש.
        repeat(10) { assertNull(edges.feed(0.1, noise)) }
        repeat(30) { assertNull(edges.feed(0.01, noise)) }
    }
}

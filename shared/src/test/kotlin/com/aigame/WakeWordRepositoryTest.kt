package com.aigame

import com.aigame.repository.WakeWordRepository
import com.aigame.state.AppStateManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** הגלאי של השם: אחרי close לא נוגעים בו, וקטע אחד שנכשל לא משתיק אותו. */
class WakeWordRepositoryTest {

    // FakeWakeWord שומע את השם כשהבית הראשון בקטע הוא 7.
    private val name = ByteArray(1_600) { 7 }

    @Test
    fun `after close - not heard, and the detector is not asked`() {
        val detector = FakeWakeWord()
        val wakeWord = WakeWordRepository(detector)
        assertTrue(wakeWord.hears(name))
        wakeWord.reset()

        wakeWord.close()
        assertTrue(detector.closed)

        // עם sherpa, קריאה לגלאי סגור היא קריסה של קוד native — אז אחרי close הוא לא נשאל, לא מתאפס ולא נסגר שוב.
        detector.closed = false
        assertFalse(wakeWord.hears(name))
        wakeWord.reset()
        wakeWord.close()
        assertEquals(1, detector.asked)
        assertEquals(1, detector.resets)
        assertFalse(detector.closed)
    }

    @Test
    fun `a detector that throws - not heard, and the next piece is heard`() {
        val detector = FakeWakeWord().apply { throwOnce = true }
        val wakeWord = WakeWordRepository(detector)

        assertFalse(wakeWord.hears(name))
        assertTrue(wakeWord.hears(name))
        assertEquals(2, detector.asked)
    }

    @Test
    fun `a detector that throws on close - close does not throw, and it stays closed`() {
        val detector = FakeWakeWord().apply { closeThrows = true }
        val wakeWord = WakeWordRepository(detector)

        // בטאבלט close מגיע מ-onDestroy: חריגה כאן הייתה מדלגת על כל מה שאחריו.
        wakeWord.close()

        assertTrue(detector.closed)
        assertFalse(wakeWord.hears(name))
        assertEquals(0, detector.asked)
    }

    @Test
    fun `closing the app closes the detector`() {
        val detector = FakeWakeWord()
        val app = testApp(AppStateManager(), wakeWord = detector)
        assertTrue(app.wakeWord.isConfigured)

        app.close()

        assertTrue(detector.closed)
    }
}

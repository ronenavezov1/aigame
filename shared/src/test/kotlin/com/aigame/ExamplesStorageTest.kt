package com.aigame

import com.aigame.objects.TaskExample
import com.aigame.speech.SpeechVoice
import com.aigame.storage.ExamplesStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** קבצי הדוגמאות שב-resources נקראים. JSON שבור — הבדיקה נופלת, לא המסיבה. */
class ExamplesStorageTest {

    @Test
    fun `the example files you wrote load`() {
        val examples = ExamplesStorage.load()
        assertTrue(examples.tasks.isNotEmpty(), "task-examples.json ריק או שבור")
        assertTrue(examples.tasks.all { it.players.isNotBlank() }, "משימה בלי \"שחקנים\"")
        assertTrue(examples.style.slang.none { it.isBlank() }, "סלנג ריק הגיע לסוכן")
        assertTrue(examples.style.lines.isNotEmpty(), "style-examples.json ריק או שבור")
    }

    @Test
    fun `the filler lines you wrote load`() {
        val fillers = ExamplesStorage.load().fillers
        assertTrue(fillers.thinking.isNotEmpty(), "filler-examples.json: אין משפטים \"בזמן שהוא חושב\"")
        assertTrue(fillers.misheard.isNotEmpty(), "filler-examples.json: אין משפטים \"כשלא הבין\"")
        assertTrue(fillers.called.isNotEmpty(), "filler-examples.json: אין משפטים \"כשקוראים לו\"")
        assertTrue(fillers.calledAwake.isNotEmpty(), "filler-examples.json: אין משפטים \"כשקוראים לו והוא ער\"")
        assertTrue(fillers.nobodyAnswered.isNotEmpty(), "filler-examples.json: אין משפטים \"כשלא ענו לו\"")
        assertTrue(
            (fillers.thinking + fillers.misheard + fillers.called + fillers.calledAwake + fillers.nobodyAnswered).none { it.isBlank() },
            "משפט ריק הגיע להקלטה",
        )
        assertTrue(SpeechVoice.parse(fillers.voice) != null, "filler-examples.json: קול לא מוכר: ${fillers.voice}")
    }

    /** השם קבוע בקוד (HOST_NAME). "שם" בקובץ היה נקרא בשקט כאילו הוא משנה משהו — אז הוא לא שם. */
    @Test
    fun `style-examples json does not set his name`() {
        val text = ExamplesStorage::class.java.getResource("/style-examples.json")!!.readText()
        assertFalse("\"שם\"" in text, "style-examples.json: השם קבוע בקוד — אין לו מקום בקובץ")
    }

    @Test
    fun `for whom - a number or words`() {
        assertEquals("לשחקן אחד", TaskExample("x", "1").forWhom)
        assertEquals("ל-3 שחקנים", TaskExample("x", "3").forWhom)
        assertEquals("כל הבנים", TaskExample("x", "כל הבנים").forWhom)
    }
}

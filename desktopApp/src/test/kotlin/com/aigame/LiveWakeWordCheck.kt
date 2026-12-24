package com.aigame

import com.aigame.audio.pcmSamples
import com.aigame.speech.SherpaWakeWordDetector
import com.aigame.speech.WakeWordDetector
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * הגלאי של השם, באמת: הספרייה המקומית, המודל מ-models/, וקובצי הבדיקה שבאו איתו (test_wavs/) —
 * בקטעים של 50ms, כמו שהחדר מגיע מהמיקרופון. מקומית, בלי רשת.
 *
 * הקלטה של השם אין, ולכן את השמיעה מוכיחה מילה שהמודל מכיר ("LIGHT UP"), במשפט של הקובץ שלו: ככה
 * עובד כל המסלול — ההמרה ל-float, ה-stream והפענוח. והשם עצמו — לא נשמע במשפטים שאין בהם אותו.
 *
 * רק עם LIVE_WAKE_WORD_CHECK=1 ועם המודל ב-models/.
 *
 *   LIVE_WAKE_WORD_CHECK=1 ./gradlew :desktopApp:test --rerun --tests 'com.aigame.LiveWakeWordCheck'
 */
class LiveWakeWordCheck {

    private val live = System.getenv("LIVE_WAKE_WORD_CHECK") != null
    private val model = Path.of(AiWiring.WAKE_WORD_MODEL_DIR)

    @Test
    fun `the model loads, and his name is not heard in the model's own test sentences`() {
        if (!live) return
        val detector = SherpaWakeWordDetector(model)
        try {
            for (wav in listOf("0.wav", "1.wav")) {
                // קובץ אחר — כמו חתיכה חדשה של החדר: מתחילים מחדש.
                detector.reset()
                assertEquals(0, timesHeard(detector, wav), "השם נשמע ב-$wav")
            }
        } finally {
            detector.close()
        }
    }

    @Test
    fun `the whole path really hears - a keyword the model knows, in its own test sentence`() {
        if (!live) return
        // "AFTER EARLY NIGHTFALL THE YELLOW LAMPS WOULD LIGHT UP HERE AND THERE ..." (test_wavs/trans.txt)
        val detector = SherpaWakeWordDetector(model, keyword = "▁ L IGHT ▁UP @LIGHT_UP")
        try {
            assertTrue(timesHeard(detector, "0.wav") >= 1, "LIGHT UP לא נשמע ב-0.wav")
        } finally {
            detector.close()
        }
    }

    /** נבדק לפני sherpa: בקובץ המילים טוקן כזה היה מפיל את כל האפליקציה, וב-createStream — stream בלי מצביע (ptr == 0). */
    @Test
    fun `a keyword with a token the model does not have - not built, no crash`() {
        if (!live) return
        val e = assertFailsWith<IllegalArgumentException> { SherpaWakeWordDetector(model, keyword = "▁ QQQ @X") }
        assertContains(e.message.orEmpty(), "QQQ")
    }

    /** אחרי close המודל כבר שוחרר — קריאה אליו הייתה קריסה של קוד native. הגלאי עונה "לא", ולא נוגע בו. */
    @Test
    fun `after close - nothing is heard, and nothing crashes`() {
        if (!live) return
        val detector = SherpaWakeWordDetector(model, keyword = "▁ L IGHT ▁UP @LIGHT_UP")
        detector.close()
        detector.close()

        assertEquals(0, timesHeard(detector, "0.wav"))
        detector.reset()
        assertFalse(detector.hears(ByteArray(1600)))
    }

    /** כמה פעמים [detector] שמע את המילה ב-[wav] (מ-test_wavs/), כשהוא מקבל אותו בקטעים של 50ms: 1600 בתים. */
    private fun timesHeard(detector: WakeWordDetector, wav: String): Int {
        val bytes = Files.readAllBytes(model.resolve("test_wavs").resolve(wav))
        // WAV מונו של 16 ביט (אחרת pcmSamples זורק), 16kHz, והקול מתחיל אחרי כותרת של 44 בתים.
        assertEquals(16_000, pcmSamples(bytes).second)
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        return (44 until bytes.size step 1600).count { from ->
            detector.hears(bytes.copyOfRange(from, minOf(from + 1600, bytes.size)))
        }
    }
}

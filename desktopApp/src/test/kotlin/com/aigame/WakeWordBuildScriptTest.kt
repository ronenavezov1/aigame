package com.aigame

import com.aigame.speech.WakeWordModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * המודל של השם כתוב גם בסקריפט הבנייה של הטאבלט (androidApp/build.gradle.kts), שלא יכול לקרוא את
 * WakeWordModel. החלפת מודל ששוכחת אותו — במחשב יש גלאי, ובטאבלט בשקט אין. לכן כאן, מהטקסט של הסקריפט:
 * אותם קבצים ואותם גדלים, אותה תיקייה, ואותו קובץ מילים. רצה מתיקיית השורש (tasks.test ב-desktopApp).
 */
class WakeWordBuildScriptTest {

    private val script = File("androidApp/build.gradle.kts").readText()

    /** הערך של `val [name] = "..."` בסקריפט. */
    private fun value(name: String): String =
        assertNotNull(Regex("""val $name = "([^"]+)"""").find(script), "אין val $name בסקריפט").groupValues[1]

    @Test
    fun `the tablet build copies the same four files, each of the same size`() {
        val block = assertNotNull(
            Regex("""val wakeWordFiles = mapOf\((.*?)\n\)""", RegexOption.DOT_MATCHES_ALL).find(script),
            "אין val wakeWordFiles = mapOf(...) בסקריפט",
        ).groupValues[1]
        val files = Regex(""""([^"]+)" to ([0-9_]+)L""").findAll(block)
            .associate { it.groupValues[1] to it.groupValues[2].replace("_", "").toLong() }

        assertEquals(WakeWordModel.SIZES, files)
    }

    @Test
    fun `the tablet build takes the model from the same folder as the desktop`() {
        assertEquals(AiWiring.WAKE_WORD_MODEL_DIR, "models/" + value("wakeWordModel"))
    }

    /** AndroidWakeWordDetector לא מגיע לבדיקות של המחשב — לכן הקבוע שלו נקרא מהקוד, כטקסט. */
    @Test
    fun `the tablet build writes the keywords file the tablet detector reads`() {
        val detector = File("androidApp/src/main/kotlin/com/aigame/speech/AndroidWakeWordDetector.kt").readText()
        val keywords = assertNotNull(Regex("""const val KEYWORDS = "([^"]+)"""").find(detector), "אין KEYWORDS בגלאי").groupValues[1]

        assertEquals(keywords, value("wakeWordKeywords"))
    }
}

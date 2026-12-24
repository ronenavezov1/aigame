package com.aigame

import com.aigame.speech.NoWakeWordDetector
import com.aigame.speech.SherpaWakeWordDetector
import com.aigame.speech.WakeWordModel
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/**
 * הגלאי של השם במחשב, כשאין מה לבנות: האפליקציה עולה בלי גלאי, עם שורה ביומן, ולא נופלת.
 * רצה תמיד — אף אחת מהבדיקות לא מגיעה ל-sherpa. הגלאי עצמו, עם המודל — LiveWakeWordCheck.
 */
class WakeWordWiringTest {

    private val dirs = mutableListOf<Path>()

    /** מודל מזויף הוא כ-5MB — לא נשאר ב-/tmp אחרי הבדיקה. */
    @AfterTest
    fun deleteModels() {
        dirs.forEach { it.toFile().deleteRecursively() }
    }

    private fun modelDir(): Path = Files.createTempDirectory("wake-word-model").also { dirs.add(it) }

    @Test
    fun `no model folder - no detector, and the app still starts`() {
        assertSame(NoWakeWordDetector, AiWiring.wakeWordDetector(Path.of("no-such")))
    }

    @Test
    fun `a model folder without all four files - no detector`() {
        val dir = modelDir()
        Files.writeString(dir.resolve(WakeWordModel.TOKENS), "▁ 20\n")

        assertSame(NoWakeWordDetector, AiWiring.wakeWordDetector(dir))
    }

    /** טוקן שאין במודל — נבדק לפני sherpa: שם הוא היה מפיל את האפליקציה, בלי חריגה שאפשר לתפוס. */
    @Test
    fun `a keyword token the model does not have - no detector, before sherpa is touched`() {
        val dir = scratchModel(tokens = NAME_TOKENS - "LO 120")

        assertSame(NoWakeWordDetector, AiWiring.wakeWordDetector(dir))
        val e = assertFailsWith<IllegalArgumentException> { SherpaWakeWordDetector(dir) }
        assertContains(e.message.orEmpty(), "LO")
    }

    /**
     * מודל קטוע (הורדה שנקטעה): כל הקבצים שם, בגודל הנכון ועם כל הטוקנים — חוץ מה-encoder. נבדק לפני sherpa:
     * שם ONNX Runtime היה מפיל את כל האפליקציה (abort), בלי חריגה שאפשר לתפוס — והבדיקה הזאת הייתה נופלת איתו.
     */
    @Test
    fun `a model file of the wrong size - no detector, before sherpa is touched`() {
        val dir = scratchModel(encoderSize = 100_000)

        assertSame(NoWakeWordDetector, AiWiring.wakeWordDetector(dir))
        val e = assertFailsWith<IllegalArgumentException> { SherpaWakeWordDetector(dir) }
        assertContains(e.message.orEmpty(), WakeWordModel.ENCODER)
    }

    /**
     * חיזוק או סף שאינם מספר ("#oops") — נבדק לפני sherpa, גם כשהמודל שלם: שם הוא היה מפיל את כל האפליקציה
     * (abort), גם ב-createStream.
     */
    @Test
    fun `a keyword with a threshold that is not a number - not built, before sherpa is touched`() {
        val e = assertFailsWith<IllegalArgumentException> { SherpaWakeWordDetector(scratchModel(), keyword = "▁ J IM M Y #oops @X") }
        assertContains(e.message.orEmpty(), "#oops")
    }

    /**
     * תיקיית מודל מזויפת: ארבעת הקבצים בגודל של [WakeWordModel.SIZES] (חוץ מה-encoder, שגודלו [encoderSize]),
     * אפסים בלבד — ו-tokens.txt עם כל הטוקנים של השם. ל-sherpa אסור להגיע אליה.
     */
    private fun scratchModel(
        encoderSize: Long = WakeWordModel.SIZES.getValue(WakeWordModel.ENCODER),
        tokens: List<String> = NAME_TOKENS,
    ): Path {
        val dir = modelDir()
        Files.write(dir.resolve(WakeWordModel.ENCODER), ByteArray(encoderSize.toInt()))
        listOf(WakeWordModel.DECODER, WakeWordModel.JOINER).forEach {
            Files.write(dir.resolve(it), ByteArray(WakeWordModel.SIZES.getValue(it).toInt()))
        }
        // שורות ריקות בסוף — עד הגודל המדויק של tokens.txt.
        val lines = (listOf("<blk> 0") + tokens).joinToString("\n", postfix = "\n").toByteArray()
        val padding = ByteArray(WakeWordModel.SIZES.getValue(WakeWordModel.TOKENS).toInt() - lines.size) { '\n'.code.toByte() }
        Files.write(dir.resolve(WakeWordModel.TOKENS), lines + padding)
        return dir
    }

    /** השורות של הטוקנים של השם, כמו ב-tokens.txt של המודל: "<טוקן> <מספר>". */
    private val NAME_TOKENS = listOf("▁ 20", "J 299", "IM 242", "M 19", "Y 17", "▁C 40", "LO 120", "U 28", "D 11")
}

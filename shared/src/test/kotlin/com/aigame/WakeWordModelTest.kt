package com.aigame

import com.aigame.objects.HOST_NAME
import com.aigame.speech.WakeWordModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * מה שמשותף לגלאי בשתי האפליקציות: הקבצים, המילה, ובדיקת הטוקנים. הבדיקה רצה לפני sherpa —
 * טוקן שאין במודל מפיל את האפליקציה בקוד native, בלי חריגה שאפשר לתפוס.
 */
class WakeWordModelTest {

    /** השורות של הטוקנים של השם, כמו ב-tokens.txt של המודל: "<טוקן> <מספר>". */
    private val nameTokens = listOf("▁ 20", "J 299", "IM 242", "M 19", "Y 17", "▁C 40", "LO 120", "U 28", "D 11")

    @Test
    fun `every token of the keyword is in the tokens file`() {
        val tokensTxt = (listOf("<blk> 0", "S 3") + nameTokens).joinToString("\n")

        assertEquals(emptyList(), WakeWordModel.missingTokens(WakeWordModel.KEYWORD, tokensTxt))
    }

    @Test
    fun `a missing token is named`() {
        val tokensTxt = (nameTokens - "LO 120").joinToString("\n")

        assertEquals(listOf("LO"), WakeWordModel.missingTokens(WakeWordModel.KEYWORD, tokensTxt))
    }

    @Test
    fun `boost, threshold and label are not tokens`() {
        assertEquals(emptyList(), WakeWordModel.missingTokens("A B :2.0 #0.3 @שם", "A 1\nB 2"))
    }

    /** כמו ש-sherpa קורא את השורה: כל מילה שלא מתחילה ב-: ‏# או @ היא טוקן — גם אחרי ה-@. */
    @Test
    fun `a word after the label is still a token`() {
        assertEquals(listOf("C"), WakeWordModel.missingTokens("A @שם C", "A 1\nB 2"))
    }

    /** מחליפים את HOST_NAME — הבדיקה נופלת, כדי שיחליפו גם את הטוקנים של המילה. */
    @Test
    fun `the model lists its four files`() {
        assertEquals(4, WakeWordModel.FILES.toSet().size)
        assertTrue(WakeWordModel.KEYWORD.endsWith("@$HOST_NAME"))
        assertEquals(emptyList(), WakeWordModel.badNumbers(WakeWordModel.KEYWORD))
    }

    /** לכל אחד מארבעת הקבצים — הגודל שלו בבתים. קובץ בלי גודל לא היה נבדק, ומודל קטוע היה מפיל את האפליקציה. */
    @Test
    fun `every file of the model has its exact size`() {
        assertEquals(WakeWordModel.FILES.toSet(), WakeWordModel.SIZES.keys)
        assertTrue(WakeWordModel.SIZES.values.all { it > 0 })
    }

    /** קובץ קטוע (הורדה שנקטעה) או אחר — נקרא בשמו, לפני sherpa: ONNX Runtime היה מפיל עליו את כל האפליקציה. */
    @Test
    fun `a file of another size is named`() {
        assertEquals(emptyList(), WakeWordModel.wrongSizes { WakeWordModel.SIZES.getValue(it) })
        assertEquals(listOf(WakeWordModel.ENCODER), WakeWordModel.wrongSizes { if (it == WakeWordModel.ENCODER) 100_000 else WakeWordModel.SIZES.getValue(it) })
        assertEquals(WakeWordModel.FILES, WakeWordModel.wrongSizes { 0 })
    }

    /** חיזוק וסף תקינים — מספר שלם או עם נקודה. */
    @Test
    fun `a boost and a threshold that are plain numbers are fine`() {
        assertEquals(emptyList(), WakeWordModel.badNumbers("A B :2 :2.0 #0.3 #1 @שם"))
    }

    /**
     * מספר פגום אחרי : או # — sherpa מפיל עליו את כל האפליקציה (abort בקוד native), ופסיק נקרא שם כ-0
     * בשקט. לכן כל אחד מהם נקרא בשמו, ואז אין גלאי.
     */
    @Test
    fun `a boost or a threshold that is not a plain number is named`() {
        assertEquals(listOf("#oops"), WakeWordModel.badNumbers("A B #oops @שם"))
        assertEquals(listOf("#"), WakeWordModel.badNumbers("A B # @שם"))
        assertEquals(listOf(":"), WakeWordModel.badNumbers("A B : @שם"))
        assertEquals(listOf("#0,2"), WakeWordModel.badNumbers("A B #0,2 @שם"))
        assertEquals(listOf(":-1", "#.5"), WakeWordModel.badNumbers("A :-1 #.5"))
    }
}

package com.aigame.speech

// ============================================================
//  המודל של הגלאי של השם — רק נתונים: שמות הקבצים, השורה של המילה,
//  והמספרים. הקריאות ל-sherpa — בכל אפליקציה (SherpaWakeWordDetector,
//  AndroidWakeWordDetector), ושתיהן לוקחות מכאן.
//
//  המודל: sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01 — אנגלית,
//  BPE, int8, כ-5MB. למה הוא: בניסויים (נתונים סינתטיים, לא מאומתים) —
//  78% בקטעים נקיים, 52% בזרם ארוך, ובערך אזעקת שווא אחת לשעה, במעבד
//  קל (maxActivePaths 4). ‏zh-en שמע קצת יותר, אבל עם פי 2 אזעקות שווא
//  ומעבד כבד יותר; שני שלבים — רק אחרי מדידה על הטאבלט.
//
//  כיול בחדר אמיתי (הספים, המילה) משנה רק את הקובץ הזה. החלפת מודל —
//  גם את השמות והגדלים ב-androidApp/build.gradle.kts ואת התיקייה ב-AiWiring
//  (WakeWordBuildScriptTest ב-desktopApp בודק שהם שווים לכאן).
// ============================================================

object WakeWordModel {
    const val ENCODER = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val DECODER = "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val JOINER = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val TOKENS = "tokens.txt"

    /** הקבצים שהגלאי צריך — כולם בתיקייה אחת. */
    val FILES = listOf(ENCODER, DECODER, JOINER, TOKENS)

    /**
     * הגודל המדויק של כל קובץ, בבתים — של ההוצאה הזאת של המודל. קובץ קטוע (הורדה או פתיחה שנקטעו) או ריק:
     * ONNX Runtime לא מצליח לקרוא אותו, וזורק חריגה של C++ שמפילה את כל האפליקציה — בלי חריגה שאפשר לתפוס.
     */
    val SIZES = mapOf(ENCODER to 4_807_159L, DECODER to 277_985L, JOINER to 163_380L, TOKENS to 5_006L)

    /** הקבצים מ-[FILES] שהגודל שלהם ([sizeOf], לפי השם) לא כמו ב-[SIZES]. בודקים לפני sherpa, אחרי שכולם קיימים. */
    fun wrongSizes(sizeOf: (String) -> Long): List<String> = FILES.filter { sizeOf(it) != SIZES.getValue(it) }

    /**
     * השם בטוקנים של המודל (מ-tokens.txt): "JIMMY CLOUD" — מה שהמודל פענח הכי הרבה כשאמרו את השם
     * בניסויים. ‏`▁` — תחילת מילה; אין במודל `▁J`, ולכן `▁` לבד ואחריו `J`. אחרי ה-`@` — מה ש-sherpa
     * מחזיר כשהשם נשמע. מחליפים את HOST_NAME — מחליפים גם את הטוקנים.
     */
    const val KEYWORD = "▁ J IM M Y ▁C LO U D @ג'ימיקלוד"

    /** מאיזה ביטחון (0..1) המילה נחשבת נשמעת. בניסויים, עם MAX_ACTIVE_PATHS 4, כמעט לא שינה. */
    const val THRESHOLD = 0.25f

    /** כמה החיפוש מעדיף את הטוקנים של המילה. גבוה — שומע יותר, וגם מה שלא נאמר. */
    const val SCORE = 2.25f

    /** כמה ניחושים מחזיקים במקביל. הכי משפיע — גם על המעבד, שעל הטאבלט עוד לא נמדד. */
    const val MAX_ACTIVE_PATHS = 4

    /** כמה שקט אחרי המילה לפני שמדווחים עליה. בניסויים 0-3 שמעו אותו דבר, ורק הזיזו את העיכוב. */
    const val TRAILING_BLANKS = 1

    const val THREADS = 1
    const val SAMPLE_RATE = 16_000

    /**
     * הטוקנים של [keyword] שאין ב-[tokensTxt] (שורות "<טוקן> <מספר>"). כמו ש-sherpa קורא את השורה: כל מילה
     * שלא מתחילה ב-`:` (חיזוק), ‏`#` (סף) או `@` (השם שחוזר) — טוקן. בודקים לפני sherpa: טוקן שאין
     * במודל — בקובץ המילים מפיל את האפליקציה, וב-createStream מחזיר stream בלי מצביע (ptr == 0).
     */
    fun missingTokens(keyword: String, tokensTxt: String): List<String> {
        val known = tokensTxt.lines().map { it.trim().split(SPACES).first() }.toSet()
        return keyword.split(SPACES).filter { it.isNotEmpty() && it.first() !in ":#@" && it !in known }
    }

    /**
     * המילים של [keyword] שמתחילות ב-`:` (חיזוק) או ב-`#` (סף), ואחריהן אין מספר פשוט ("2", ‏"0.25"). בודקים
     * לפני sherpa: מספר פגום ("#oops", ‏"#" לבד) — גם ב-createStream — מפיל שם את כל האפליקציה, בלי חריגה,
     * ופסיק ("#0,2") נקרא כ-0, בשקט. גם סימן (‎"-1") ו-".5" נפסלים כאן — עדיף בלי גלאי, עם שורה ביומן.
     */
    fun badNumbers(keyword: String): List<String> =
        keyword.split(SPACES).filter { it.isNotEmpty() && it.first() in ":#" && !it.drop(1).matches(PLAIN_NUMBER) }

    private val SPACES = Regex("\\s+")
    private val PLAIN_NUMBER = Regex("[0-9]+(\\.[0-9]+)?")
}

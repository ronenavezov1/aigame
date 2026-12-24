package com.aigame.speech

// ============================================================
//  הגלאי של השם: מקבל את קטעי הקול של החדר, אחד אחרי השני, ואומר
//  כשנאמר בהם השם שלו (HOST_NAME). רץ מקומית, על כל קטע, בחינם —
//  כמו "היי גוגל". מי מחליט מה עושים עם זה — WakeWordProcess.
//
//  בלי מודל — NoWakeWordDetector, ואף אחד לא מקשיב לשם. המימוש
//  (sherpa) — בכל אפליקציה: SherpaWakeWordDetector במחשב,
//  AndroidWakeWordDetector בטאבלט. המודל, המילה והספים — WakeWordModel.
// ============================================================

interface WakeWordDetector {
    val isConfigured: Boolean

    /** הקטע הזה (PCM 16 ביט, 16kHz, מונו), יחד עם אלה שלפניו מאז reset, השלים את השם? */
    fun hears(pcm: ByteArray): Boolean

    /** שוכח את מה ששמע עד עכשיו: הקטע הבא לא ממשיך את הקודמים (בין חתיכות יש פער, ואחרי שהשם נשמע). */
    fun reset()

    /** משחרר את המודל. אחרי זה אסור לקרוא לו — עם sherpa זו קריסה של קוד native, לא חריגה. */
    fun close()
}

object NoWakeWordDetector : WakeWordDetector {
    override val isConfigured = false

    override fun hears(pcm: ByteArray) = false

    override fun reset() {}

    override fun close() {}
}

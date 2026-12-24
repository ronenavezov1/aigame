package com.aigame.audio

import com.aigame.objects.CallTiming

// ============================================================
//  מתי התחילו לענות לו ומתי סיימו — לפי העוצמה של כל קטע מול הרעש של החדר.
//  שני ספים: להתחלה גבוה (פי START_RATIO), לסיום נמוך (פי END_RATIO), כך
//  שירידה קצרה באמצע משפט לא סוגרת אותו.
// ============================================================

/** קצה של תשובה: התחילו לדבר, או סיימו. */
enum class Edge { STARTED, ENDED }

/**
 * תשובה אחת, קטע אחרי קטע בסדר שהוקלטו. כל קצה יוצא פעם אחת: [Edge.STARTED], אחריו [Edge.ENDED],
 * ואז כבר כלום. לולאה אחת מאכילה אותו — בלי lock.
 * @param endMs כמה שקט רצוף הוא סוף התשובה.
 */
class SpeechEdges(private val endMs: Long = CallTiming.SPEECH_END_MS) {
    // הקצה הבא שמחכים לו. אחרי ENDED — אין.
    private var next: Edge? = Edge.STARTED

    // כמה זמן רצוף כבר נספר לקראתו.
    private var runMs = 0L

    /** קטע של [pieceMs] בעוצמה [rms], מול רעש [noise]. הקצה, אם הוא קרה בקטע הזה; אחרת null. */
    fun feed(rms: Double, noise: Double, pieceMs: Int = 50): Edge? {
        val edge = next ?: return null
        // לפני ההתחלה נספר רק מה שמעל הסף להתחלה. אחריה נספר רק מה שמתחת לסף לסיום:
        // ערך שבין שני הספים הוא עוד דיבור — הוא לא שקט, ומאפס את הספירה.
        val counts = when (edge) {
            Edge.STARTED -> rms > noise * CallTiming.START_RATIO
            Edge.ENDED -> rms < noise * CallTiming.END_RATIO
        }
        runMs = if (counts) runMs + pieceMs else 0
        val neededMs = if (edge == Edge.STARTED) CallTiming.SPEECH_START_MS else endMs
        if (runMs < neededMs) return null
        next = if (edge == Edge.STARTED) Edge.ENDED else null
        runMs = 0
        return edge
    }
}

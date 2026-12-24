package com.aigame.audio

import com.aigame.objects.CallTiming

// ============================================================
//  הרעש של החדר — מולו נמדד אם התחילו לענות לו ואם סיימו.
//  הרמה השקטה יחסית של השניות האחרונות (אחוזון, לא ממוצע): צחוק או כוס
//  שנופלת הם כמה קטעים חזקים בחלון, והם לא מקפיצים אותה.
//  החלון לפי מתי הוקלט כל קטע, לא לפי כמה קטעים: קטעי החדר נעצרים כשהוא
//  מדבר, בקריאה, כשהכפתור מוחזק וכשהמתג כבוי — ורמה מלפני דקות היא כבר
//  לא החדר.
// ============================================================

/**
 * רמת הרעש (RMS, 0..1) מהקטעים של החדר שהוקלטו ב-[CallTiming.NOISE_WINDOW_MS] האחרונות — [add] לכל קטע, עם
 * מתי הוקלט. האחרונות — עד הקטע החדש ביותר, לא עד עכשיו: בהפסקה החלון נשאר כמו שהוא, ומתחלף בקטע הבא.
 * מוסיפים מלולאה אחת וקוראים מאחרת, אז שתי הפונקציות תחת אותו lock.
 */
class NoiseFloor {
    private class Piece(val at: Long, val rms: Double)

    private val pieces = ArrayDeque<Piece>()

    /** קטע של החדר שהוקלט ב-[at]. מה שהוקלט [CallTiming.NOISE_WINDOW_MS] לפניו, או קודם, יוצא מהחלון. */
    @Synchronized
    fun add(at: Long, rms: Double) {
        pieces.addLast(Piece(at, rms))
        while (pieces.first().at <= at - CallTiming.NOISE_WINDOW_MS) pieces.removeFirst()
    }

    /** האחוזון [CallTiming.NOISE_PERCENTILE] של החלון, לא פחות מ-[CallTiming.MIN_NOISE]. לפני שנמדד משהו — [CallTiming.DEFAULT_NOISE]. */
    @Synchronized
    fun level(): Double {
        if (pieces.isEmpty()) return CallTiming.DEFAULT_NOISE
        val sorted = pieces.map { it.rms }.sorted()
        return sorted[((sorted.size - 1) * CallTiming.NOISE_PERCENTILE).toInt()].coerceAtLeast(CallTiming.MIN_NOISE)
    }
}

package com.aigame.repository

import com.aigame.speech.WakeWordDetector
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("WakeWordRepository")

// ============================================================
//  הגלאי של השם. WakeWordProcess שואל על כל קטע של החדר, ומאפס
//  בין חתיכות ואחרי שהשם נשמע.
//
//    hears    הקטע הזה השלים את השם?
//    reset    הקטע הבא מתחיל מחדש
//    close    משחרר את הגלאי — ב-AppRepository.close
//
//  שלושתן תחת lock אחד, ואחרי close הגלאי לא נשאל יותר: stop() של
//  תהליך לא מחכה, ו-close מגיע מיד אחריו — ועם sherpa, קריאה לגלאי
//  סגור היא קריסה של קוד native, לא חריגה שאפשר לתפוס.
// ============================================================

class WakeWordRepository(private val detector: WakeWordDetector) {
    private val lock = Any()
    private var closed = false

    // הגלאי זורק על כל קטע (20 בשנייה) — נרשם ביומן פעם אחת, עד שהוא עובד שוב.
    private var failing = false

    /** יש גלאי. בלעדיו אף אחד לא מקשיב לשם. */
    val isConfigured: Boolean get() = detector.isConfigured

    /**
     * הקטע הזה (PCM) השלים את השם? אחרי close — לא. גלאי שזורק — לא, רק בקטע הזה
     * (כמו voiceprintOf): קטע פגום לא משתיק את השם לכל הערב.
     */
    fun hears(pcm: ByteArray): Boolean = synchronized(lock) {
        if (closed) return false
        try {
            detector.hears(pcm).also { failing = false }
        } catch (e: Exception) {
            if (!failing) log.error("הגלאי של השם נכשל: {}", e.message)
            failing = true
            false
        }
    }

    /** אחרי close — לא עושה כלום. */
    fun reset() = synchronized(lock) {
        if (!closed) detector.reset()
    }

    /**
     * פעם אחת: סגירה שנייה לא מגיעה לגלאי. גלאי שזורק בסגירה — נרשם ביומן, ולא יוצא החוצה: בטאבלט close
     * מגיע מ-onDestroy, וחריגה הייתה מדלגת על כל מה שאחריו. הוא סגור בכל מקרה — לא נשאל יותר.
     */
    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            try {
                detector.close()
            } catch (e: Exception) {
                log.error("הגלאי של השם לא נסגר: {}", e.message)
            }
        }
    }
}

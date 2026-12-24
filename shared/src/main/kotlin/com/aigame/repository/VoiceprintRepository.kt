package com.aigame.repository

import com.aigame.audio.isSaturated
import com.aigame.audio.pitchHz
import com.aigame.audio.voiceGender
import com.aigame.objects.Player
import com.aigame.objects.SpeakerGuess
import com.aigame.speech.SpeakerRecognizer
import com.aigame.state.AppStateManager
import com.aigame.util.fixed
import org.slf4j.LoggerFactory
import kotlin.math.sqrt

private val log = LoggerFactory.getLogger("VoiceprintRepository")

// כמה דומות הטביעות צריכות להיות כדי להגיד "זה הוא". 1 = זהות.
// קולות של אנשים שונים יוצאים בדרך כלל מתחת ל-0.4.
private const val SAME_SPEAKER = 0.5f

// השני במקום קרוב לראשון עד כדי זה — אולי זה בכלל הוא. שני קולות דומים
// הם הדרך שבה זיהוי טועה בביטחון, והסוכן צריך לדעת.
private const val CLOSE_CALL = 0.1f

// איתחול צריך מספיק דיבור: לפחות 4 שניות (16000 דגימות בשנייה × 2 בתים).
private const val MIN_ENROLL_BYTES = 4 * 16_000 * 2

// ============================================================
//  טביעות הקול: איתחול לכל שחקן, וזיהוי מי מדבר.
//
//    startEnrollment(שם)   המסך מבקש מהשחקן להקריא טקסט
//    enroll(הקלטה)         ההקלטה הזו הופכת לטביעה שלו — ומוחזרת. לשחקן
//                          היא נשמרת ב-MemoryRepository (RecordingProcess מחבר)
//    identify(הקלטה)       מי הכי קרוב, אם מספיק קרוב — גם מי שמסומן שלא פה
//                          (אולי עכשיו הגיע), עם יתרון קטן למי שפה. אף אחד —
//                          אולי בדרך השלילה (אישה/גבר, בלי טביעה)
//
//  הטביעות עצמן — בתוך השחקנים (Player.voiceprint), ב-hostMemoryState.
// ============================================================

/** איתחול שהצליח: של מי, והטביעה. */
data class Enrolled(val name: String, val vector: List<Float>)

class VoiceprintRepository(
    private val stateManager: AppStateManager,
    private val recognizer: SpeakerRecognizer,
) {
    fun startEnrollment(name: String) = stateManager.updateVoiceprint { it.copy(enrolling = name, problem = null) }

    fun cancelEnrollment() = stateManager.updateVoiceprint { it.copy(enrolling = null, problem = null) }

    /** ההקלטה של מי שעושה עכשיו איתחול. הצליח — הטביעה; נכשל — null, ונשאר באיתחול עם הסבר למסך. */
    fun enroll(wav: ByteArray): Enrolled? {
        val name = stateManager.voiceprintState.value.enrolling ?: return null
        if (wav.size < MIN_ENROLL_BYTES) {
            val seconds = fixed(wav.size / (16_000 * 2.0), 1)
            return problem(name, "ההקלטה קצרה מדי ($seconds שניות) — צריך להקריא את כל הטקסט, לפחות 4 שניות.")
        }
        if (isSaturated(wav)) {
            // טביעה מהקלטה רוויה דומה לטביעות של כולם — והזיהוי מתבלבל בין אנשים.
            return problem(name, "המיקרופון חזק מדי וההקלטה יצאה מעוותת. הנמך את עוצמת הקלט בהגדרות הצליל ונסה שוב.")
        }
        val vector = voiceprintOf(wav) ?: return problem(name, "לא הצלחתי להפיק טביעת קול. נסה שוב, קרוב יותר למיקרופון.")

        stateManager.updateVoiceprint { it.copy(enrolling = null, problem = null) }
        log.info("טביעת קול הופקה: {}", name)
        return Enrolled(name, vector.toList())
    }

    /**
     * מי מדבר בהקלטה — או null אם אף אחד מהרשומים לא מספיק קרוב.
     *
     * משווים גם למי שמסומן שלא פה: "היי, הגעתי" נאמר לפני שסימנו אותו. אבל מי שפה מקבל יתרון קטן —
     * סביר יותר שזה הוא, וקולות רבים יותר להשוואה הם יותר טעויות.
     */
    fun identify(wav: ByteArray): SpeakerGuess? {
        val players = stateManager.hostMemoryState.value.players.values
        val vector = if (players.all { it.voiceprint == null }) null else voiceprintOf(wav)

        if (vector != null) {
            val candidates = players
                .mapNotNull { p -> p.voiceprint?.let { Candidate(p.name, similarity(vector, it), p.present) } }
                .sortedByDescending { it.score }
            log.info("זיהוי קול: {}", candidates.joinToString { "${it.name} ${fixed(it.score.toDouble(), 2)}${if (it.here) "" else " (לא פה)"}" })

            val best = candidates.filter { it.score >= SAME_SPEAKER }.maxByOrNull { it.score + if (it.here) CLOSE_CALL else 0f }
            if (best != null) return SpeakerGuess(best.name, best.score, maybe = candidates.firstOrNull { it.mightBeInsteadOf(best) }?.name)
        }
        return byElimination(wav, players.filter { it.present && it.voiceprint == null })
    }

    private class Candidate(val name: String, val score: Float, val here: Boolean) {
        /** קרוב מדי אל [best] — אולי זה בכלל הוא. מי שלא פה, מול מי שפה — רק אם הוא דומה יותר ממנו. */
        fun mightBeInsteadOf(best: Candidate): Boolean = when {
            this === best -> false
            best.here && !here -> score > best.score
            else -> best.score - score < CLOSE_CALL
        }
    }

    /**
     * אף אחד מהרשומים לא דומה מספיק. אם הקול של אישה (או של גבר), ומבין מי
     * שנמצא פה בלי טביעת קול יש רק אחד כזה — כנראה שזה הוא. למשל מי שלא רצה
     * לתת טביעה.
     */
    private fun byElimination(wav: ByteArray, withoutVoiceprint: List<Player>): SpeakerGuess? {
        val pitch = try {
            pitchHz(wav)
        } catch (e: Exception) {
            null
        }
        val voice = voiceGender(pitch)
        val only = voice?.let { gender -> withoutVoiceprint.filter { it.address == gender }.singleOrNull() }
        log.info(
            "קול לא מוכר: {} הרץ ({}) → {}",
            pitch?.let { fixed(it.toDouble(), 0) } ?: "?", voice?.hebrew ?: "לא בטוח", only?.name ?: "לא יודע מי",
        )
        return only?.let { SpeakerGuess(it.name, score = 0f, byVoice = voice) }
    }

    /** הקלטה פגומה לא מפילה את המסיבה — פשוט אין טביעה. */
    private fun voiceprintOf(wav: ByteArray): FloatArray? = try {
        recognizer.voiceprint(wav)
    } catch (e: Exception) {
        log.error("טביעת קול נכשלה: {}", e.message)
        null
    }

    private fun problem(name: String, text: String): Enrolled? {
        log.warn("איתחול של {} לא נשמר: {}", name, text)
        stateManager.updateVoiceprint { it.copy(problem = text) }
        return null
    }
}

/** כמה שתי טביעות דומות: 1 = אותו כיוון בדיוק, 0 = אין קשר. */
fun similarity(a: FloatArray, b: List<Float>): Float {
    var dot = 0.0
    var normA = 0.0
    var normB = 0.0
    for (i in a.indices) {
        dot += a[i] * b[i]
        normA += a[i] * a[i]
        normB += b[i] * b[i]
    }
    return if (normA == 0.0 || normB == 0.0) 0f else (dot / sqrt(normA * normB)).toFloat()
}

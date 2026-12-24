package com.aigame.repository

import com.aigame.speech.SpeechToText
import com.aigame.state.AppStates
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("SpeechToTextRepository")

// ============================================================
//  האוזניים של המארח: הקלטה → טקסט בעברית. כמו ש-VoiceRepository
//  עוטף את ההקראה, זה עוטף את זיהוי הדיבור.
//
//  רק קורא מה-state (מי רשום) — לכן מקבל AppStates, לא את הצד לכתיבה.
// ============================================================

class SpeechToTextRepository(
    private val states: AppStates,
    private val stt: SpeechToText,
    private val hostName: String,
) {
    val isConfigured: Boolean get() = stt.isConfigured

    /** הטקסט שנאמר, או null — אין זיהוי דיבור, לא הובן כלום, או שהשירות נכשל. */
    suspend fun transcribe(wav: ByteArray): String? {
        if (!stt.isConfigured) return null
        return try {
            // שמות — של השחקנים ושלו — הם מה שזיהוי דיבור הכי טועה בו, ובדיוק אותם המארח צריך.
            // כל השחקנים, לא רק מי שפה: "היי, אני אורן, הגעתי" נאמר כשהוא עוד מסומן שלא.
            stt.transcribe(wav, hints = states.hostMemoryState.value.players.values.map { it.name } + hostName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.error("זיהוי דיבור נכשל: {}", e.message)
            null
        }
    }
}

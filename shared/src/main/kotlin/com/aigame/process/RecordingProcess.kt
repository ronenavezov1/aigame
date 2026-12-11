package com.aigame.process

import com.aigame.audio.pcmSamples
import com.aigame.objects.HostEvent
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.SpeechToTextRepository
import com.aigame.repository.VoiceprintRepository
import com.aigame.state.AppStateManager
import com.aigame.util.fixed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import kotlin.math.sqrt

private val log = LoggerFactory.getLogger("RecordingProcess")

// ============================================================
//  ההקלטה אחרי שהכפתור שוחרר: מי אמר (טביעת קול) ומה אמר (טקסט) —
//  ושולח למארח. באמצע איתחול ההקלטה היא טביעת הקול של השחקן,
//  והמארח לא שומע אותה.
//
//  הקלטה אחת אחרי השנייה. הקלטה שנכשלה לא עוצרת את הבאות, והכפתור
//  משתחרר תמיד — גם כשמשהו נכשל.
// ============================================================

class RecordingProcess(
    scope: CoroutineScope,
    private val stateManager: AppStateManager,
    private val microphone: MicrophoneRepository,
    private val speech: SpeechToTextRepository,
    private val voiceprints: VoiceprintRepository,
) : AppProcess(scope) {

    override fun CoroutineScope.onStart() {
        // UNDISPATCHED: נרשם להקלטות כבר עכשיו, כדי שהראשונה לא תפוספס.
        launch(start = CoroutineStart.UNDISPATCHED) {
            stateManager.events.recordings.collect { wav -> handle(wav) }
        }
    }

    private suspend fun handle(wav: ByteArray) {
        try {
            understand(wav)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.error("עיבוד ההקלטה נכשל ({})", describe(wav), e)
        } finally {
            microphone.finishedUnderstanding()
        }
    }

    private suspend fun understand(wav: ByteArray) {
        microphone.inspect(wav)
        if (stateManager.voiceprintState.value.enrolling != null) return voiceprints.enroll(wav)

        val speaker = voiceprints.identify(wav)
        val text = speech.transcribe(wav)
        log.info("הקלטה: {} · שמעתי: {}", describe(wav), text?.ifBlank { null } ?: "כלום")
        stateManager.events.addHostEvent(if (text.isNullOrBlank()) HostEvent.Misheard else HostEvent.Heard(text.trim(), speaker))
    }
}

/**
 * אורך ועוצמה, ליומן: ככה רואים אם "לא הבנתי" זה שקט (המיקרופון הלא נכון)
 * או דיבור שלא הובן. דיבור רגיל יוצא בדרך כלל מעל 0.02.
 */
private fun describe(wav: ByteArray): String = try {
    val (samples, rate) = pcmSamples(wav)
    val rms = sqrt(samples.sumOf { it.toDouble() * it } / samples.size.coerceAtLeast(1))
    "${fixed(samples.size.toDouble() / rate, 1)} שניות, עוצמה ${fixed(rms, 3)}"
} catch (e: Exception) {
    "${wav.size} בתים"
}

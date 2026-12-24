package com.aigame.process

import com.aigame.audio.pcmSamples
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.SpeechToTextRepository
import com.aigame.repository.VoiceprintRepository
import com.aigame.state.AppStates
import com.aigame.util.fixed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import kotlin.math.sqrt

private val log = LoggerFactory.getLogger("RecordingProcess")

// ============================================================
//  ההקלטה — אחרי שהכפתור שוחרר, או אחרי ההקשבה לתשובה (קראו למארח
//  בשם): מי אמר (טביעת קול) ומה אמר (טקסט) — ושולח למארח.
//
//    הכפתור    events.recordings → heardRecording. באמצע איתחול ההקלטה
//              היא טביעת הקול של השחקן, והמארח לא שומע אותה.
//    ההקשבה    events.answerRecordings → heardAnswer. לא הולכת לאיתחול
//              לעולם: אף אחד לא לחץ כדי להקריא את הטקסט.
//
//  שני הזרמים לתור אחד: הקלטה אחת אחרי השנייה, לפי הסדר שבו הגיעו.
//  הקלטה שנכשלה לא עוצרת את הבאות, והכפתור משתחרר תמיד — גם כשמשהו נכשל.
// ============================================================

class RecordingProcess(
    scope: CoroutineScope,
    private val states: AppStates,
    private val host: HostRepository,
    private val memory: MemoryRepository,
    private val microphone: MicrophoneRepository,
    private val speech: SpeechToTextRepository,
    private val voiceprints: VoiceprintRepository,
) : AppProcess(scope) {

    override fun CoroutineScope.onStart() {
        // התור: ההקלטה, והאם היא של ההקשבה. בלי גבול — trySend לא נכשל, ואף הקלטה לא נזרקת.
        val queue = Channel<Pair<ByteArray, Boolean>>(Channel.UNLIMITED)
        // UNDISPATCHED: נרשם לשני הזרמים כבר עכשיו, כדי שהראשונה לא תפוספס. לא merge: הוא נרשם רק כשה-dispatcher
        // רץ, והקלטה שנשלחת מיד אחרי start() הייתה הולכת לאיבוד.
        launch(start = CoroutineStart.UNDISPATCHED) {
            states.events.recordings.collect { queue.trySend(it to false) }
        }
        launch(start = CoroutineStart.UNDISPATCHED) {
            states.events.answerRecordings.collect { queue.trySend(it to true) }
        }
        launch {
            for ((wav, forAnswer) in queue) handle(wav, forAnswer)
        }
    }

    private suspend fun handle(wav: ByteArray, forAnswer: Boolean) {
        try {
            understand(wav, forAnswer)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.error("עיבוד ההקלטה נכשל ({})", describe(wav), e)
        } finally {
            microphone.finishedUnderstanding()
        }
    }

    private suspend fun understand(wav: ByteArray, forAnswer: Boolean) {
        microphone.inspect(wav)
        // באמצע איתחול: ההקלטה של הכפתור היא טביעת הקול של השחקן — נשמרת עליו, והמארח לא שומע.
        if (!forAnswer && states.voiceprintState.value.enrolling != null) {
            voiceprints.enroll(wav)?.let { memory.setVoiceprint(it.name, it.vector) }
            return
        }

        val speaker = voiceprints.identify(wav)
        val text = speech.transcribe(wav)
        log.info("{}: {} · שמעתי: {}", if (forAnswer) "תשובה" else "הקלטה", describe(wav), text?.ifBlank { null } ?: "כלום")
        if (forAnswer) host.heardAnswer(text, speaker) else host.heardRecording(text, speaker)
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

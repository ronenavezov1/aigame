package com.aigame.viewmodel

import com.aigame.repository.AppRepository
import com.aigame.state.EnvironmentState
import com.aigame.state.Expression
import com.aigame.state.HostState
import com.aigame.state.MicrophoneState
import com.aigame.state.Phase
import com.aigame.state.Utterance
import com.aigame.state.VoiceprintState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

// ============================================================
//  הפרצוף: מה שהמסך הראשי מציג — הבעה, כתובית, קול, ההודעה
//  למעלה, והאם אפשר ללחוץ ולדבר. בלי מצב משלו:
//
//    onEvent   אירוע מהמסך → פונקציה ברפוזיטורי.
//    state     ה-states של AppStateManager, מתורגמים ל-PartyUi.
//    close     מפסיק לעקוב. Main / MainActivity סוגרים אותו ביציאה.
//
//  מחלקה רגילה, בלי ViewModel של lifecycle: ככה היא לא תלויה בפלטפורמה.
//  ה-scope שלה על Dispatchers.Default — ה-Main שייך לפלטפורמה.
//  הערב והשחקנים — EveningViewModel ו-PlayersViewModel.
// ============================================================

data class PartyUi(
    /** השם של המארח — מ-style-examples.json. */
    val hostName: String = "",
    val face: FaceUi = FaceUi(),
    val subtitle: String? = null,
    /** מה להקריא עכשיו. null = המארח לא מדבר. */
    val speech: Utterance? = null,
    val notice: String? = null,
    /** אפשר ללחוץ ולדבר. false = הוא חושב או מדבר — אסור להפריע לו. */
    val canTalk: Boolean = true,
)

data class FaceUi(
    val mode: FaceMode = FaceMode.SLEEPING,
    val expression: Expression = Expression.NEUTRAL,
)

/** מה הפרצוף עושה. "מקשיב" גובר על השאר — זה מה שמי שמחזיק את הכפתור צריך לראות. */
enum class FaceMode { SLEEPING, AWAKE, LISTENING, THINKING, SPEAKING }

sealed interface PartyEvent {
    /** הכפתור נלחץ והמסך התחיל להקליט. */
    data object TalkPressed : PartyEvent

    /** הכפתור שוחרר. recording = WAV, או null אם הלחיצה הייתה קצרה מדי. */
    class TalkReleased(val recording: ByteArray?) : PartyEvent

    /** הכפתור נלחץ, אבל אין מיקרופון. */
    data object MicrophoneUnavailable : PartyEvent

    /** המסך סיים להקריא את speech. */
    data object SpeechFinished : PartyEvent
}

class PartyViewModel(
    private val appRepository: AppRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val states = appRepository.states

    val state: StateFlow<PartyUi> =
        combine(states.hostState, states.microphoneState, states.environmentState, states.voiceprintState) { host, mic, env, voices ->
            toPartyUi(host, mic, env, voices, appRepository.hostName)
        }.stateIn(
            scope,
            SharingStarted.Eagerly,
            toPartyUi(states.hostState.value, states.microphoneState.value, states.environmentState.value, states.voiceprintState.value, appRepository.hostName),
        )

    fun onEvent(event: PartyEvent) {
        when (event) {
            PartyEvent.TalkPressed -> appRepository.microphone.startListening()
            is PartyEvent.TalkReleased -> appRepository.microphone.stopListening(event.recording)
            PartyEvent.MicrophoneUnavailable -> appRepository.microphone.microphoneUnavailable()
            PartyEvent.SpeechFinished -> appRepository.host.speechFinished()
        }
    }

    fun close() = scope.cancel()
}

/** טהור: אותו קלט, אותו פלט. */
internal fun toPartyUi(
    host: HostState,
    mic: MicrophoneState,
    env: EnvironmentState,
    voices: VoiceprintState,
    hostName: String,
): PartyUi = PartyUi(
    hostName = hostName,
    face = FaceUi(
        mode = when {
            mic.isListening -> FaceMode.LISTENING
            mic.isUnderstanding || host.phase == Phase.THINKING -> FaceMode.THINKING
            host.phase == Phase.SPEAKING -> FaceMode.SPEAKING
            host.phase == Phase.AWAKE -> FaceMode.AWAKE
            else -> FaceMode.SLEEPING
        },
        expression = host.expression,
    ),
    subtitle = host.subtitle,
    speech = host.utterance.takeIf { host.phase == Phase.SPEAKING },
    notice = noticeOf(env),
    // באיתחול מקליטים רק בכפתורים של מסך השחקנים — רווח ולחיצה על הפרצוף לא יקטעו את ההקראה.
    canTalk = voices.enrolling == null && !mic.isUnderstanding && host.phase != Phase.THINKING && host.phase != Phase.SPEAKING,
)

/** מה לא מחובר, בשורה אחת. null = הכל תקין. */
private fun noticeOf(env: EnvironmentState): String? = listOfNotNull(
    "אין ANTHROPIC_API_KEY".takeUnless { env.isBrainConfigured },
    "אין זיהוי דיבור — אפשר להקליד ב'ערב'".takeUnless { env.isSpeechRecognitionConfigured },
    "אין מיקרופון".takeUnless { env.isMicrophoneAvailable },
    "המיקרופון חזק מדי, הדיבור יוצא מעוות — הנמך את עוצמת הקלט בהגדרות הצליל".takeIf { env.isMicrophoneTooLoud },
    "אין מודל טביעת קול — כולם user".takeUnless { env.isVoiceprintConfigured },
    env.brainError?.let { "המוח לא עונה: ${it.take(120)}" },
).joinToString(" · ").ifEmpty { null }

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
import kotlinx.coroutines.flow.map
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
    /** עוצמת המיקרופון בזמן שהכפתור מקליט, 0..1: הטבעת סביב הפרצוף, והפס באיתחול. */
    val micLevel: Float = 0f,
)

data class FaceUi(
    val mode: FaceMode = FaceMode.SLEEPING,
    val expression: Expression = Expression.NEUTRAL,
    /** ישן, אבל ההקשבה לחדר פועלת: מדי פעם מציץ בעין אחת — שיידעו שמקשיבים להם. */
    val peeks: Boolean = false,
)

/** מה הפרצוף עושה. "מקשיב" גובר על השאר — זה מה שמי שמחזיק את הכפתור צריך לראות. */
enum class FaceMode { SLEEPING, AWAKE, LISTENING, THINKING, SPEAKING }

sealed interface PartyEvent {
    /** הכפתור נלחץ — מתחילים להקליט. נשלח שוב ושוב כשמקש מוחזק. */
    data object TalkPressed : PartyEvent

    /** הכפתור שוחרר — ההקלטה הולכת הלאה. */
    data object TalkReleased : PartyEvent

    /** ההקלטה בוטלה (ביטול איתחול) — נזרקת. */
    data object TalkCancelled : PartyEvent

    /** המסך סיים להקריא את speech. */
    data object SpeechFinished : PartyEvent
}

class PartyViewModel(
    private val appRepository: AppRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val states = appRepository.states

    val state: StateFlow<PartyUi> =
        combine(
            states.hostState, states.microphoneState, states.environmentState, states.voiceprintState,
            states.hostMemoryState.map { it.clock.roomListening },
        ) { host, mic, env, voices, roomListening ->
            toPartyUi(host, mic, env, voices, appRepository.hostName, roomListening)
        }.stateIn(
            scope,
            SharingStarted.Eagerly,
            toPartyUi(
                states.hostState.value, states.microphoneState.value, states.environmentState.value, states.voiceprintState.value,
                appRepository.hostName, states.hostMemoryState.value.clock.roomListening,
            ),
        )

    fun onEvent(event: PartyEvent) {
        when (event) {
            PartyEvent.TalkPressed -> appRepository.microphone.startListening()
            PartyEvent.TalkReleased -> appRepository.microphone.stopListening(keep = true)
            PartyEvent.TalkCancelled -> appRepository.microphone.stopListening(keep = false)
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
    roomListening: Boolean = false,
): PartyUi {
    val mode = when {
        mic.isListening -> FaceMode.LISTENING
        mic.isUnderstanding || host.phase == Phase.THINKING -> FaceMode.THINKING
        host.phase == Phase.SPEAKING -> FaceMode.SPEAKING
        host.phase == Phase.AWAKE -> FaceMode.AWAKE
        else -> FaceMode.SLEEPING
    }
    return PartyUi(
        hostName = hostName,
        face = FaceUi(mode, host.expression, peeks = mode == FaceMode.SLEEPING && roomListening),
        subtitle = host.subtitle,
        speech = host.utterance.takeIf { host.phase == Phase.SPEAKING },
        notice = noticeOf(env),
        // באיתחול מקליטים רק בכפתורים של מסך השחקנים — רווח ולחיצה על הפרצוף לא יקטעו את ההקראה.
        canTalk = voices.enrolling == null && !mic.isUnderstanding && host.phase != Phase.THINKING && host.phase != Phase.SPEAKING,
        micLevel = mic.level,
    )
}

/** מה לא מחובר, בשורה אחת. null = הכל תקין. */
private fun noticeOf(env: EnvironmentState): String? = listOfNotNull(
    "אין ANTHROPIC_API_KEY".takeUnless { env.isBrainConfigured },
    "אין זיהוי דיבור — אפשר להקליד ב'ערב'".takeUnless { env.isSpeechRecognitionConfigured },
    "אין מיקרופון".takeUnless { env.isMicrophoneAvailable },
    "המיקרופון חזק מדי, הדיבור יוצא מעוות — הנמך את עוצמת הקלט בהגדרות הצליל".takeIf { env.isMicrophoneTooLoud },
    "אין מודל טביעת קול — כולם user".takeUnless { env.isVoiceprintConfigured },
    env.brainError?.let { "המוח לא עונה: ${it.take(120)}" },
).joinToString(" · ").ifEmpty { null }

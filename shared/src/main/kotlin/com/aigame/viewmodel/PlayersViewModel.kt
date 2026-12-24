package com.aigame.viewmodel

import com.aigame.objects.Ability
import com.aigame.objects.Address
import com.aigame.repository.AppRepository
import com.aigame.state.HostMemoryState
import com.aigame.state.MicrophoneState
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
//  מסך "שחקנים" (👥 / F2): כל השחקנים — מי הגיע ומי הלך, איתחול
//  טביעת קול, ומחיקה. מחזיק רק את AppRepository, כמו כל ViewModel.
// ============================================================

data class PlayersUi(
    /** השם של המארח — בטקסט שמקריאים באיתחול. */
    val hostName: String = "",
    val rows: List<PlayerRow> = emptyList(),
    /** מי מקריא עכשיו את טקסט האיתחול. null = אף אחד. */
    val enrolling: String? = null,
    /** באמצע איתחול: מקליטים עכשיו. */
    val recording: Boolean = false,
    /** באמצע איתחול: ההקלטה נגמרה, והטביעה מחושבת. */
    val processing: Boolean = false,
    val problem: String? = null,
)

/**
 * שורה במסך: שחקן, האם הוא כאן, והאם יש לו טביעת קול. והשאר — מה שהמארח יודע עליו, נפתח
 * בלחיצה על השם. משימות — שקיבל: כולן נחשבות כאילו בוצעו.
 */
data class PlayerRow(
    val name: String,
    val present: Boolean,
    val enrolled: Boolean,
    /** "זכר" / "נקבה". לא ידוע — ריק. */
    val address: String = "",
    val background: String = "",
    val character: String = "",
    /** "שם — מה היא עושה". */
    val abilities: List<String> = emptyList(),
    val tasks: List<String> = emptyList(),
    /** כמה פעמים נבחר בהגרלה. */
    val picks: Int = 0,
)

sealed interface PlayersEvent {
    /** "נמצא" / "הלך". */
    data class SetPresent(val name: String, val present: Boolean) : PlayersEvent

    /** "איתחול" ליד שחקן: ההקלטה הבאה תהיה טביעת הקול שלו. */
    data class EnrollVoice(val name: String) : PlayersEvent

    data object CancelEnrollment : PlayersEvent

    /** 🗑, אחרי אישור: השחקן וטביעת הקול שלו. */
    data class DeletePlayer(val name: String) : PlayersEvent
}

class PlayersViewModel(
    private val appRepository: AppRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val states = appRepository.states

    val state: StateFlow<PlayersUi> =
        combine(states.hostMemoryState, states.microphoneState, states.voiceprintState) { memory, mic, voices ->
            toPlayersUi(memory, mic, voices, appRepository.hostName)
        }.stateIn(
            scope,
            SharingStarted.Eagerly,
            toPlayersUi(states.hostMemoryState.value, states.microphoneState.value, states.voiceprintState.value, appRepository.hostName),
        )

    fun onEvent(event: PlayersEvent) {
        when (event) {
            is PlayersEvent.SetPresent -> appRepository.memory.setPresent(event.name, event.present)
            is PlayersEvent.EnrollVoice -> appRepository.voiceprints.startEnrollment(event.name)
            PlayersEvent.CancelEnrollment -> appRepository.voiceprints.cancelEnrollment()
            is PlayersEvent.DeletePlayer -> appRepository.memory.deletePlayer(event.name)
        }
    }

    fun close() = scope.cancel()
}

/** טהור: אותו קלט, אותו פלט. */
internal fun toPlayersUi(memory: HostMemoryState, mic: MicrophoneState, voices: VoiceprintState, hostName: String): PlayersUi = PlayersUi(
    hostName = hostName,
    rows = memory.players.values.map { player ->
        PlayerRow(
            player.name,
            present = player.present,
            enrolled = player.voiceprint != null,
            address = player.address.takeIf { it != Address.UNKNOWN }?.hebrew.orEmpty(),
            background = player.background,
            character = player.character,
            abilities = player.abilities.map { name -> Ability.parse(name)?.let { "${it.hebrew} — ${it.description}" } ?: name },
            tasks = player.tasks,
            picks = player.picks,
        )
    },
    enrolling = voices.enrolling,
    recording = voices.enrolling != null && mic.isListening,
    processing = voices.enrolling != null && mic.isUnderstanding,
    problem = voices.problem,
)

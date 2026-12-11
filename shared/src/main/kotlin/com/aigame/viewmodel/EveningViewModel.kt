package com.aigame.viewmodel

import com.aigame.objects.WakeSchedule
import com.aigame.repository.AppRepository
import com.aigame.state.HostMemoryState
import com.aigame.util.clockText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

// ============================================================
//  מסך "ערב" (🌙 / F1): מי פה, היומן, השעון המעורר — ולהקליד
//  למארח, להעיר אותו, לשנות את טווח ההתעוררות, ולהתחיל ערב חדש.
//  מחזיק רק את AppRepository, כמו כל ViewModel.
// ============================================================

data class EveningUi(
    /** מי הגיע הערב. */
    val present: List<String> = emptyList(),
    /** השורות האחרונות בשיחה: "מי: מה". */
    val recent: List<String> = emptyList(),
    /** מתי ההתעוררות הבאה, HH:mm:ss. */
    val nextWake: String? = null,
    /** טווח ההתעוררות שפועל, בדקות: מה שנשמר, ואם לא נשמר — מההגדרות. */
    val wakeMinMinutes: Int = 5,
    val wakeMaxMinutes: Int = 10,
)

sealed interface EveningEvent {
    /** הקלדה במסך — עוברת בדיוק כמו משפט שנאמר במיקרופון. */
    data class Typed(val text: String) : EveningEvent

    data object WakeNow : EveningEvent

    /** "שמור" ליד טווח ההתעוררות. */
    data class SetWakeRange(val minMinutes: Int, val maxMinutes: Int) : EveningEvent

    /** "ערב חדש", אחרי אישור. */
    data object NewEvening : EveningEvent
}

class EveningViewModel(
    private val appRepository: AppRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val states = appRepository.states

    val state: StateFlow<EveningUi> = states.hostMemoryState
        .map { toEveningUi(it, appRepository.defaultWake) }
        .stateIn(scope, SharingStarted.Eagerly, toEveningUi(states.hostMemoryState.value, appRepository.defaultWake))

    fun onEvent(event: EveningEvent) {
        when (event) {
            is EveningEvent.Typed -> appRepository.host.hear(event.text)
            EveningEvent.WakeNow -> appRepository.host.wakeNow()
            is EveningEvent.SetWakeRange -> appRepository.memory.setWakeRange(event.minMinutes, event.maxMinutes)
            EveningEvent.NewEvening -> appRepository.memory.newEvening()
        }
    }

    fun close() = scope.cancel()
}

/** טהור: אותו קלט, אותו פלט. */
internal fun toEveningUi(memory: HostMemoryState, defaultWake: WakeSchedule): EveningUi {
    val wake = memory.clock.wakeSchedule(defaultWake)
    return EveningUi(
        present = memory.present.map { it.name },
        recent = memory.conversation.takeLast(12).map { "${it.who}: ${it.text}" },
        nextWake = memory.clock.nextWakeAt?.let { clockText(it) },
        wakeMinMinutes = (wake.minMs / 60_000).toInt(),
        wakeMaxMinutes = (wake.maxMs / 60_000).toInt(),
    )
}

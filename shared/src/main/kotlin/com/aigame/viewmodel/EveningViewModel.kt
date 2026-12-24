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
//  למארח, להעיר אותו, לשנות את טווח ההתעוררות, להדליק ולכבות את
//  ההקשבה לחדר ולקבוע כל כמה דקות הסוכן המאזין עובר, ולהתחיל ערב חדש.
//  מחזיק רק את AppRepository, כמו כל ViewModel.
// ============================================================

data class EveningUi(
    /** מי נמצא פה עכשיו. */
    val present: List<String> = emptyList(),
    /** השורות האחרונות בשיחה: "מי: מה". */
    val recent: List<String> = emptyList(),
    /** מתי ההתעוררות הבאה, HH:mm:ss. */
    val nextWake: String? = null,
    /** טווח ההתעוררות שפועל, בדקות: מה שנשמר, ואם לא נשמר — מההגדרות. */
    val wakeMinMinutes: Int = 5,
    val wakeMaxMinutes: Int = 10,
    /** ההקשבה לחדר פועלת. */
    val roomListening: Boolean = true,
    /** כל כמה דקות הסוכן המאזין עובר על מה שנשמע. */
    val roomPassMinutes: Int = 5,
    /** הסוכן המאזין מעיר את המארח לכל היותר פעם בכמה דקות. */
    val roomWakeMinutes: Int = 10,
    /** בין רגע לרגע שהסוכן המאזין שומר — לפחות כמה דקות. */
    val roomMomentMinutes: Int = 3,
    /** הרגעים של הערב — מה שהסוכן המקשיב שמר. "HH:mm · מה קרה", החדש למעלה. */
    val moments: List<String> = emptyList(),
)

sealed interface EveningEvent {
    /** הקלדה במסך — עוברת בדיוק כמו משפט שנאמר במיקרופון. */
    data class Typed(val text: String) : EveningEvent

    data object WakeNow : EveningEvent

    /** "שמור" ליד טווח ההתעוררות. */
    data class SetWakeRange(val minMinutes: Int, val maxMinutes: Int) : EveningEvent

    /** המתג "הקשבה לחדר". */
    data class SetRoomListening(val on: Boolean) : EveningEvent

    /** "שמור" ליד "הסוכן עובר על מה שנשמע כל ... דקות". */
    data class SetRoomPassMinutes(val minutes: Int) : EveningEvent

    /** "שמור" ליד "השכמה מהחדר כל ... דקות". */
    data class SetRoomWakeMinutes(val minutes: Int) : EveningEvent

    /** "שמור" ליד "רגע לזכור כל ... דקות". */
    data class SetRoomMomentMinutes(val minutes: Int) : EveningEvent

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
            is EveningEvent.SetRoomListening -> appRepository.memory.setRoomListening(event.on)
            is EveningEvent.SetRoomPassMinutes -> appRepository.memory.setRoomPassMinutes(event.minutes)
            is EveningEvent.SetRoomWakeMinutes -> appRepository.memory.setRoomWakeMinutes(event.minutes)
            is EveningEvent.SetRoomMomentMinutes -> appRepository.memory.setRoomMomentMinutes(event.minutes)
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
        roomListening = memory.clock.roomListening,
        roomPassMinutes = memory.clock.roomPassMinutesOrDefault,
        roomWakeMinutes = memory.clock.roomWakeMinutesOrDefault,
        roomMomentMinutes = memory.clock.roomMomentMinutesOrDefault,
        moments = memory.moments.sortedByDescending { it.at }.map { "${clockText(it.at, seconds = false)} · ${it.what}" },
    )
}

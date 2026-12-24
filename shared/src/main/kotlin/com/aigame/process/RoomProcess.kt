package com.aigame.process

import com.aigame.audio.loudFrames
import com.aigame.orchestrator.Llms
import com.aigame.orchestrator.MissedWake
import com.aigame.orchestrator.RoomOrchestrator
import com.aigame.orchestrator.RoomOrchestratorContext
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.RoomRepository
import com.aigame.repository.SpeechToTextRepository
import com.aigame.state.AppStates
import com.aigame.state.CallStage
import com.aigame.state.Phase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.milliseconds

private val log = LoggerFactory.getLogger("RoomProcess")

// חתיכה של החדר: עד דקה.
private const val CHUNK_MS = 60_000L

// אין מיקרופון (או אין הרשאה) — מנסים שוב אחרי חצי דקה.
private const val RETRY_MS = 30_000L

// חתיכה נשלחת לתמלול אם יש בה לפחות שנייה של דיבור: 20 מסגרות של 50ms.
private const val SPEECH_FRAMES = 20

// ============================================================
//  ההקשבה לחדר — כל הזמן, גם כשהמארח ישן, כל עוד המתג במסך הערב פועל.
//  חמש לולאות, כל אחת בפני עצמה:
//
//    record    חתיכות של דקה מהמיקרופון. לא כשהמארח מדבר (שלא ישמע את
//              עצמו), והכפתור גובר — MicrophoneRepository קוטע את החתיכה
//              (וגם ההקשבה לתשובה). מהשם ועד שההקשבה לתשובה נסגרת — לא
//              נפתחת חתיכה: המיקרופון שמור לתשובה. כשהוא עונה — כרגיל.
//    ears      חתיכה שיש בה דיבור → תמלול → RoomRepository.addHeard
//    passes    כל כמה דקות: RoomOrchestrator חדש עובר על מה שנשמע. הכלי
//              wake_host שולח RoomNoticed מיד — רק כשהמארח פנוי (ישן, אף
//              אחד לא מדבר איתו, ולא קראו לו). לא פנוי — לא מעירים, ולא
//              מחכים: הבקשה נשמרת ("הוחמצה" — רק האחרונה), והסבב הבא רואה
//              אותה ומחליט אם לנסות שוב. אחריו היא נשכחת. סבב רץ כשנשמע
//              משהו, או כשהוחמצה השכמה.
//    forget    המתג כבה — מה שנשמע ועוד לא עבר לסוכן נזרק, וגם ההשכמה שהוחמצה
//    calls     קראו לו בשם (followCalls): מהשם ועד שהוא נרדם אחרי הקריאה,
//              השכמה שנדחתה לא נשמרת — כמעט בטוח שהיא על אותה קריאה.
//
//  המתג כבוי: שום דבר נוסף לא יוצא מהמכשיר — לא חתיכה, לא תמלול, ולא סבב.
//  בלי Claude או בלי זיהוי דיבור — לא מקשיבים בכלל: אין מי שישתמש בזה.
// ============================================================

class RoomProcess(
    scope: CoroutineScope,
    private val states: AppStates,
    private val microphone: MicrophoneRepository,
    private val speech: SpeechToTextRepository,
    private val room: RoomRepository,
    memory: MemoryRepository,
    host: HostRepository,
    private val llms: Llms,
    hostName: String,
    now: () -> Long = System::currentTimeMillis,
) : AppProcess(scope) {

    private val context = RoomContext(states, memory, host, llms, hostName, now)

    private val listening: Boolean get() = states.hostMemoryState.value.clock.roomListening

    override fun CoroutineScope.onStart() {
        // UNDISPATCHED: נרשם לחתיכות כבר עכשיו, כדי שהראשונה לא תפוספס.
        launch(start = CoroutineStart.UNDISPATCHED) { ears() }
        launch { record() }
        launch { passes() }
        launch { forgetWhenSwitchedOff() }
        launch { followCalls() }
    }

    private enum class Stop { OFF, SPEAKING, CUT }

    private suspend fun record() {
        if (llms.claude == null || !speech.isConfigured) {
            log.info("אין Claude או אין זיהוי דיבור — לא מקשיבים לחדר")
            return
        }
        while (true) {
            // מחכים: המתג פועל, המיקרופון פנוי, והמארח לא מדבר. קראו לו בשם: מהשם ועד שההקשבה לתשובה נסגרת,
            // המיקרופון שמור לתשובה. isAnswering: ההקשבה פתוחה עוד רגע גם אחרי שהתשובה הגיעה, ו-startRoomChunk
            // מסרב — בלי לחכות לה הלולאה הייתה מסתובבת בלי הפסקה. כשהוא עונה (ANSWERING) — כרגיל, כמו בכל תור.
            combine(states.hostMemoryState, states.microphoneState, states.hostState) { memory, mic, host ->
                memory.clock.roomListening && !mic.isListening && !mic.isRecordingRoom && !mic.isAnswering &&
                    host.phase != Phase.SPEAKING && (host.call == null || host.call.stage == CallStage.ANSWERING)
            }.first { it }

            if (!microphone.startRoomChunk()) {
                // תפוס (הכפתור הקדים) — מחכים שיתפנה. אין מיקרופון — מנסים שוב עוד חצי דקה.
                if (!states.environmentState.value.isMicrophoneAvailable) delay(RETRY_MS)
                continue
            }

            // עד דקה. כובה — זורקים; מתחיל לדבר — עוצרים מיד; הכפתור — כבר קטע את החתיכה.
            val stop = try {
                withTimeoutOrNull(CHUNK_MS.milliseconds) {
                    combine(states.hostMemoryState, states.microphoneState, states.hostState) { memory, mic, host ->
                        when {
                            !memory.clock.roomListening -> Stop.OFF
                            host.phase == Phase.SPEAKING -> Stop.SPEAKING
                            !mic.isRecordingRoom -> Stop.CUT
                            else -> null
                        }
                    }.first { it != null }
                }
            } catch (e: CancellationException) {
                // התהליך נעצר באמצע חתיכה — סוגרים את המיקרופון, והחתיכה נזרקת.
                microphone.discardRoomChunk()
                throw e
            }
            if (stop == Stop.OFF) microphone.discardRoomChunk() else microphone.endRoomChunk()
        }
    }

    private suspend fun ears() {
        states.events.roomRecordings.collect { chunk ->
            try {
                if (!listening) return@collect // כובה — חתיכה שחיכתה בתור לא יוצאת מהמכשיר
                val loud = loudFrames(chunk)
                if (loud < SPEECH_FRAMES) {
                    log.info("חדר: {} מסגרות של דיבור — שקט, לא מתמללים", loud)
                    return@collect
                }
                val text = speech.transcribe(chunk)
                // מה שנשמע לא נשמר לדיסק — גם לא ביומן: ב-INFO רק כמה, והטקסט עצמו רק ב-DEBUG.
                log.info("חדר: {} מסגרות של דיבור · {}", loud, text?.let { "${it.length} תווים" } ?: "לא הובן כלום")
                log.debug("חדר: שמעתי: {}", text)
                if (text != null && listening) room.addHeard(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("חתיכה של החדר נכשלה: {}", e.message)
            }
        }
    }

    private suspend fun passes() {
        while (true) {
            // נקרא בכל סבב מחדש: שינוי בהגדרות תופס מהסבב הבא.
            delay((states.hostMemoryState.value.clock.roomPassMinutesOrDefault * 60_000L).milliseconds)
            if (!listening) continue
            val heard = room.takeHeard()
            val missed = context.missed
            if (heard.isEmpty() && missed == null) continue // לא נשמע כלום, ולא הוחמץ כלום — אין סבב, ואין עלות
            try {
                RoomOrchestrator(context).run(heard)
            } catch (e: TimeoutCancellationException) {
                log.warn("הסוכן המאזין לא סיים בזמן")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("הסוכן המאזין נכשל: {}", e.message)
            } finally {
                // הסבב ראה את ההשכמה שהוחמצה — היא נשכחת, מה שהסוכן לא החליט. נדחה שוב — נשמר שוב, לסבב הבא.
                context.passDone(missed)
            }
        }
    }

    private suspend fun forgetWhenSwitchedOff() {
        states.hostMemoryState.map { it.clock.roomListening }.distinctUntilChanged().collect { on ->
            if (!on) {
                room.clearHeard()
                context.forgetMissedWake()
            }
        }
    }

    /** קראו לו בשם — afterCall עד שהוא נרדם אחרי הקריאה. באמצע (ער, ואין כבר קריאה) — נשאר כמו שהיה. */
    private suspend fun followCalls() {
        states.hostState.collect { host ->
            when {
                // שאלה שלו (question) — לא: אף אחד לא קרא לו, וההשכמה היא על משהו אחר.
                host.call != null && !host.call.question -> context.afterCall = true
                host.phase == Phase.SLEEPING -> context.afterCall = false
            }
        }
    }
}

/** wake_host שנדחה רק כי המארח לא היה פנוי, ומתי. */
private class Missed(val what: String, val why: String, val at: Long)

/**
 * מה שהסוכן המאזין מקבל מבחוץ: הזיכרון תמיד העדכני מה-state; כל מה שהוא רושם עובר דרך
 * MemoryRepository — ל-state ולקובץ; וההשכמה — ישר ל-HostRepository, רק כשהמארח פנוי.
 * מתי הוא העיר בפעם האחרונה, ההשכמה שהוחמצה, ו-afterCall (מהשם ועד שנרדם אחרי הקריאה — השכמה שנדחתה אז
 * לא נשמרת) — משתנים פנימיים של התהליך, לא state.
 */
private class RoomContext(
    private val states: AppStates,
    private val memoryRepository: MemoryRepository,
    private val host: HostRepository,
    override val llms: Llms,
    override val hostName: String,
    private val now: () -> Long,
) : RoomOrchestratorContext {

    @Volatile
    private var lastWakeAt: Long? = null

    // wake_host שנדחה רק כי המארח לא היה פנוי — רק האחרון. הסבב הבא רואה אותו, ואחריו הוא נשכח.
    @Volatile
    var missed: Missed? = null
        private set

    // מהשם ועד שהוא נרדם אחרי הקריאה (RoomProcess.followCalls). השכמה שנדחתה אז — כמעט בטוח על אותה קריאה.
    @Volatile
    var afterCall = false

    override val memory get() = states.hostMemoryState.value

    override fun addMoment(what: String) = memoryRepository.addMoment(what)

    override fun minutesSinceLastMoment(): Long? = memory.moments.maxOfOrNull { it.at }?.let { (now() - it) / 60_000 }

    override fun updateCard(name: String, background: String, character: String) =
        memoryRepository.updateCard(name, background, character)

    override fun minutesSinceHostWoke(): Long? = lastWakeAt?.let { (now() - it) / 60_000 }

    // כמו השעון המעורר: לא קוטעים שיחה — אבל גם לא מחכים לה. עסוק — הסוכן שומע שלא, והסבב הבא רואה את מה שהוחמץ.
    // קראו לו בשם — עסוק, גם כשהוא עוד נראה ישן (מהשם ועד שהוא קם).
    override fun hostIsFree(): Boolean {
        val mic = states.microphoneState.value
        val host = states.hostState.value
        return states.hostMemoryState.value.clock.roomListening &&
            host.phase == Phase.SLEEPING && host.call == null && !mic.isListening && !mic.isUnderstanding
    }

    override val missedWake get() = missed?.let { MissedWake(it.what, it.why, minutesAgo = (now() - it.at) / 60_000) }

    override fun keepMissedWake(what: String, why: String) {
        // ההקשבה כובתה — לא שומרים: מה שנשמע לפני שכובתה נשכח. מהשם ועד שנרדם אחרי הקריאה — גם לא: זו אותה קריאה.
        if (states.hostMemoryState.value.clock.roomListening && !afterCall) missed = Missed(what, why, now())
    }

    /** הסבב שראה את [seen] נגמר — הוא נשכח. נדחה שוב באמצע הסבב — החדש נשאר, לסבב הבא. */
    fun passDone(seen: Missed?) {
        if (missed === seen) missed = null
    }

    /** ההקשבה כובתה — נשכח, יחד עם מה שנשמע. */
    fun forgetMissedWake() {
        missed = null
    }

    override fun wakeHost(what: String) {
        lastWakeAt = now()
        missed = null // הוער — מה שהוחמץ קודם כבר לא מחכה לסבב הבא
        host.roomNoticed(what)
    }
}

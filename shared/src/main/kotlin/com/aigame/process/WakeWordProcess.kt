package com.aigame.process

import com.aigame.audio.Edge
import com.aigame.audio.NoiseFloor
import com.aigame.audio.SpeechEdges
import com.aigame.audio.pcmRms
import com.aigame.objects.CallTiming
import com.aigame.objects.MicAudio
import com.aigame.repository.AnswerEnd
import com.aigame.repository.AnswerStart
import com.aigame.repository.HostRepository
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.WakeWordRepository
import com.aigame.state.AppStates
import com.aigame.state.Call
import com.aigame.state.CallStage
import com.aigame.state.Phase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("WakeWordProcess")

// ============================================================
//  האוזניים של הקריאה בשם ("ג'ימיקלוד"). HostProcess הוא הפה: אומר את
//  המשפט המוכן ועונה. הם מדברים רק דרך HostState.call ואירועים.
//  הקול — הקטעים של 50ms מ-MicrophoneRepository (events.micAudio).
//  כל לולאה בפני עצמה, וקטע (או קריאה) שנכשל לא מפיל אותה:
//
//    noise    קטעי החדר → רמת הרעש (משתנה פנימי). מהשם של קריאה פתוחה —
//             קפואה: אחרי השם מדבר האורח, ואחר כך הטאבלט עצמו.
//    name     קטעי החדר → הגלאי. שמע, והוא פנוי → host.called(at).
//    calls    קריאה הגיעה ל-LISTENING (HostProcess סיים את המשפט) → ההקשבה
//             לתשובה: microphone.startAnswer, והקטעים שלה (forAnswer) מול
//             הרעש הקפוא. דיברו → endAnswer(true), והתשובה הולכת ל-RecordingProcess;
//             לא דיברו → host.nobodyAnswered. הכפתור גובר: מוחזק כבר, או לוקח את
//             ההקשבה באמצע — ההקלטה שלו היא התשובה, ורק מחכים לה (בלי "לא ענו").
//             ב-finally הקריאה לא נשארת ב-LISTENING.
//             הוא שאל שאלה (call.question) — אותו דבר, עם זמנים ארוכים יותר.
//    safety   רשת ביטחון: קריאה שקיימת יותר מ-SAFETY_NET_MS, בכל שלב — נמחקת.
//
//  בלי גלאי (NoWakeWordDetector) — לא מקשיבים לשם, ואף לולאה לא רצה.
//  הזמנים והספים — ב-CallTiming.
//
//  Main / MainActivity מפעילים אותו לפני RoomProcess, עם הגלאי של
//  האפליקציה (sherpa). קטעים של החדר יש רק כשההקשבה לחדר רצה.
// ============================================================

class WakeWordProcess(
    scope: CoroutineScope,
    private val states: AppStates,
    private val host: HostRepository,
    private val microphone: MicrophoneRepository,
    private val wakeWord: WakeWordRepository,
) : AppProcess(scope) {

    // הרעש של החדר. לולאה אחת מוסיפה, וההקשבה לתשובה מודדת מולו.
    private val noise = NoiseFloor()

    /** רמת הרעש כרגע (RMS) — לבדיקות. */
    internal val noiseLevel: Double get() = noise.level()

    override fun CoroutineScope.onStart() {
        if (!wakeWord.isConfigured) {
            log.info("אין גלאי של השם — לא מקשיבים לשם")
            return
        }
        // UNDISPATCHED: נרשמים לקטעים כבר עכשיו — קטע שנשלח בלי מאזין הולך לאיבוד.
        launch(start = CoroutineStart.UNDISPATCHED) { measureNoise() }
        launch(start = CoroutineStart.UNDISPATCHED) { listenForName() }
        launch { followCalls() }
        launch { safetyNet() }
    }

    private suspend fun measureNoise() {
        states.events.micAudio.collect { piece ->
            try {
                if (piece.forAnswer) return@collect
                // קפוא: מה שהוקלט מאז השם של קריאה פתוחה הוא לא הרעש של החדר.
                val call = states.hostState.value.call
                if (call != null && piece.at >= call.at) return@collect
                noise.add(piece.at, pcmRms(piece.pcm))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("קטע לא נכנס לרמת הרעש: {}", e.message)
            }
        }
    }

    private suspend fun listenForName() {
        var take: Int? = null
        states.events.micAudio.collect { piece ->
            try {
                if (piece.forAnswer) return@collect
                // חתיכה חדשה — יש פער מהקודמת, אז הגלאי מתחיל מחדש.
                if (piece.take != take) {
                    take = piece.take
                    wakeWord.reset()
                }
                // כל קטע מגיע לגלאי, גם כשלא עונים לשם — שיקבל רצף.
                if (!wakeWord.hears(piece.pcm)) return@collect
                val busy = whyNotCalled(piece.at)
                if (busy == null) {
                    log.info("שמע את השם ב-{}", piece.at)
                    host.called(piece.at)
                } else {
                    log.info("שמע את השם ב-{}, ולא עונה: {}", piece.at, busy)
                }
                // בכל מקרה מתחיל מחדש: הקטעים הבאים לא ממשיכים שם שכבר נשמע.
                wakeWord.reset()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("קטע לגלאי של השם נכשל: {}", e.message)
            }
        }
    }

    /**
     * למה לא קוראים לו על השם שבקטע שהוקלט ב-[at]. null — קוראים.
     * השערים המשותפים עם HostProcess — ב-whyNotFreeForName (NameGates). כאן רק מה ששייך לאוזניים.
     */
    private fun whyNotCalled(at: Long): String? {
        val hostState = states.hostState.value
        return states.whyNotFreeForName(at) ?: when {
            hostState.phase == Phase.THINKING || hostState.phase == Phase.SPEAKING -> "הוא חושב או מדבר"
            hostState.call != null -> "כבר יש קריאה"
            else -> null
        }
    }

    /**
     * קריאה שהגיעה ל-LISTENING → ההקשבה לתשובה שלה. אחת אחרי השנייה — ממילא יש רק קריאה אחת בכל פעם.
     * קריאה שנכשלה נרשמת ביומן, והבאה עובדת: ה-finally שלה כבר סגר את המיקרופון ואת הקריאה.
     */
    private suspend fun followCalls() {
        states.hostState
            .mapNotNull { it.call?.takeIf { c -> c.stage == CallStage.LISTENING } }
            .distinctUntilChanged()
            .collect { call ->
                try {
                    runCall(call)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.error("ההקשבה לקריאה ב-{} נכשלה", call.at, e)
                }
            }
    }

    /**
     * ההקשבה לתשובה של הקריאה [listening]: פותח את המיקרופון, מקשיב לפי הדיבור, ומחליט — נשלחה תשובה, או שלא ענו.
     * הכפתור גובר — מוחזק כבר כשההקשבה מתחילה, או לוקח אותה באמצע (גם ברגע האחרון, NOT_MINE): ההקלטה שלו
     * היא התשובה, ורק מחכים לה, בלי "לא ענו".
     * ב-finally, תמיד: המיקרופון לא נשאר מקליט לתשובה, והקריאה לא נשארת ב-LISTENING (בשקט — בלי "לא ענו").
     */
    private suspend fun runCall(listening: Call): Unit = coroutineScope {
        val at = listening.at
        // נרשמים לקטעים לפני שהמיקרופון נפתח: קטע שנשלח בלי מאזין הולך לאיבוד. לתור משלנו, בלי גבול (trySend
        // לא נכשל) — ולא merge / produceIn: הם נרשמים רק כשה-dispatcher מגיע אליהם, והקטעים הראשונים היו הולכים.
        val pieces = Channel<MicAudio>(Channel.UNLIMITED)
        val feed = launch(start = CoroutineStart.UNDISPATCHED) {
            states.events.micAudio.collect { if (it.forAnswer) pieces.trySend(it) }
        }
        val spokeUntil = states.hostState.value.spokeUntil
        var answer: Answer? = null
        try {
            val take = when (val start = microphone.startAnswer()) {
                is AnswerStart.Opened -> start.take
                AnswerStart.NoMic -> {
                    log.warn("אין מיקרופון לתשובה — כאילו לא ענו")
                    host.nobodyAnswered(at)
                    return@coroutineScope
                }
                // הכפתור כבר מוחזק — ההקלטה שלו היא התשובה: רק מחכים לה.
                AnswerStart.Button -> {
                    log.info("הכפתור כבר מוחזק כשההקשבה לקריאה ב-{} מתחילה — ההקלטה שלו היא התשובה", at)
                    awaitAnswer(listening)
                    return@coroutineScope
                }
            }
            val heard = Answer(take, spokeUntil, listening.question)
            answer = heard
            when (listen(listening, pieces, heard)) {
                // טקסט מהפאנל, או שהטיפול נכשל — ההקלטה נזרקת (ב-finally), בלי "לא ענו".
                Listened.CALL_LEFT -> log.info("הקריאה ב-{} כבר לא מקשיבה — ההקלטה נזרקת", at)
                // הכפתור לקח את ההקשבה: אותה הקלטה, עכשיו שלו — מפסיקים להחליט, ורק מחכים לה.
                Listened.BUTTON_TOOK -> {
                    log.info("הכפתור לקח את ההקשבה לקריאה ב-{} — ההקלטה שלו היא התשובה", at)
                    awaitAnswer(listening)
                }
                Listened.NOBODY_STARTED -> {
                    log.info("אף אחד לא התחיל לענות לקריאה ב-{}", at)
                    // NOT_MINE: הכפתור לקח ברגע האחרון — ההקלטה שלו היא התשובה, בלי "לא ענו".
                    if (microphone.endAnswer(keep = false) == AnswerEnd.NOTHING) host.nobodyAnswered(at)
                    else awaitAnswer(listening)
                }
                Listened.ANSWERED -> {
                    val end = microphone.endAnswer(keep = true)
                    log.info("ענו לקריאה ב-{} — ההקלטה: {}", at, end)
                    when (end) {
                        // נשלחה — או שהכפתור לקח ברגע האחרון, וההקלטה שלו היא התשובה. בכל מקרה מחכים לה.
                        AnswerEnd.SENT, AnswerEnd.NOT_MINE -> awaitAnswer(listening)
                        // הקלטה קצרה מדי — כמו שלא ענו.
                        AnswerEnd.NOTHING -> host.nobodyAnswered(at)
                    }
                }
            }
        } finally {
            feed.cancel()
            try {
                // לא עושה כלום אם ההקשבה כבר לא שלנו: נסגרה, או שהכפתור לקח אותה.
                microphone.endAnswer(keep = false)
            } finally {
                // גם כשהמכשיר נופל בסגירה. אחרי nobodyAnswered או answering הקריאה כבר של HostProcess —
                // endListening לא נוגע בה (נבדק בתוך ה-lock של HostRepository).
                host.endListening(at)
            }
            // כמה זמן לוקח למכשיר להיפתח: תשובה מהירה מאוד עלולה לאבד את ההברה הראשונה.
            val first = answer?.firstPiece
            if (first != null && spokeUntil != null) {
                log.info("ההקשבה לקריאה ב-{} נגמרה. הקטע הראשון: {}ms אחרי שסיים לדבר", at, first.at - spokeUntil)
            }
        }
    }

    /** מה סגר את ההקשבה. */
    private enum class Listened {
        CALL_LEFT,      // הקריאה כבר לא (at, LISTENING)
        BUTTON_TOOK,    // isAnswering ירד בלי שסגרנו — הכפתור לקח (או איתחול)
        NOBODY_STARTED, // START_WITHIN_MS בלי שהתחילו לדבר
        ANSWERED,       // התחילו וסיימו, או MAX_ANSWER_MS
    }

    /**
     * מקשיב לתשובה עד שמשהו מחליט — מחכה לכולם בבת אחת: קטע חדש, הקריאה עזבה, הכפתור לקח, ושני השעונים.
     * השעונים נמדדים מעכשיו — startAnswer כבר חזר. START_WITHIN_MS מתבטל כשהתחילו לדבר — גם בקטעים שכבר חיכו
     * בתור כשהוא הגיע.
     */
    private suspend fun listen(listening: Call, pieces: ReceiveChannel<MicAudio>, answer: Answer): Listened =
        coroutineScope {
            // הקריאה עזבה, או ש-isAnswering ירד בלי שסגרנו (הכפתור לקח) — מצב שנשאר, לא רגע שאפשר לפספס:
            // גם מה שקרה לפני שהתחלנו להאזין נתפס.
            val interrupted = async {
                combine(states.hostState, states.microphoneState) { host, mic ->
                    when {
                        host.call != listening -> Listened.CALL_LEFT
                        !mic.isAnswering -> Listened.BUTTON_TOOK
                        else -> null
                    }
                }.filterNotNull().first()
            }
            // הוא שאל — יותר זמן לחשוב, ולספר.
            val nobodyStarted = async { delay(if (listening.question) CallTiming.QUESTION_START_WITHIN_MS else CallTiming.START_WITHIN_MS) }
            val tooLong = async { delay(if (listening.question) CallTiming.QUESTION_MAX_ANSWER_MS else CallTiming.MAX_ANSWER_MS) }
            try {
                var started = false

                // קטע אחד מול הקצוות של התשובה. null — עוד לא הוחלט.
                fun hear(piece: MicAudio): Listened? = when (answer.hear(piece)) {
                    Edge.STARTED -> {
                        started = true
                        nobodyStarted.cancel()
                        null
                    }
                    Edge.ENDED -> Listened.ANSWERED
                    null -> null
                }

                var result: Listened?
                do {
                    // לפי הסדר: מה שקטע את ההקשבה קודם לקטעים שעוד מחכים בתור.
                    result = select {
                        interrupted.onAwait { it }
                        // השעון ניצח — אבל קטעים שכבר מחכים בתור הוקלטו לפניו (ה-dispatcher פשוט לא הגיע אליהם):
                        // נספרים קודם, עד STARTED (ENDED בא רק אחריו), ומה שנשאר בתור — בלולאה כרגיל. רק אם אף
                        // אחד מהם לא התחיל דיבור — לא ענו.
                        if (!started) nobodyStarted.onAwait {
                            while (!started) hear(pieces.tryReceive().getOrNull() ?: break)
                            if (started) null else Listened.NOBODY_STARTED
                        }
                        tooLong.onAwait { Listened.ANSWERED }
                        pieces.onReceive { hear(it) }
                    }
                } while (result == null)
                result
            } finally {
                interrupted.cancel()
                nobodyStarted.cancel()
                tooLong.cancel()
            }
        }

    /**
     * התשובה — ההקלטה של ההקשבה שנשלחה, או של הכפתור: מחכים כל עוד הכפתור מוחזק (isListening) או שההקלטה בעיבוד
     * (isUnderstanding), ועוד AFTER_UNDERSTANDING_MS שהתור שלה יגיע ל-HostProcess — או עד שהקריאה עוזבת את
     * LISTENING (הוא כבר עונה), מה שבא קודם. ככה ה-finally לא סוגר את הקריאה לפני ש-HostProcess קיבל את התשובה.
     * הכפתור בוטל, או שההקלטה שלו יצאה קצרה מדי — אין מה לחכות לו: אחרי AFTER_UNDERSTANDING_MS הקריאה נגמרת בשקט.
     */
    private suspend fun awaitAnswer(listening: Call): Unit = coroutineScope {
        val understood = async {
            states.microphoneState.first { !it.isListening && !it.isUnderstanding }
            delay(CallTiming.AFTER_UNDERSTANDING_MS)
        }
        val left = async { states.hostState.first { it.call != listening } }
        try {
            select<Unit> {
                understood.onAwait {}
                left.onAwait {}
            }
        } finally {
            understood.cancel()
            left.cancel()
        }
    }

    /**
     * תשובה אחת שמקשיבים לה: נספרים רק הקטעים של ההקלטה [take], ולא אלה שבחלון ההד שאחרי [spokeUntil] —
     * מול הרעש של החדר, שקפוא מאז השם. לולאה אחת מאכילה אותה.
     */
    private inner class Answer(private val take: Int, private val spokeUntil: Long?, toQuestion: Boolean) {
        private val edges = SpeechEdges(if (toQuestion) CallTiming.QUESTION_SPEECH_END_MS else CallTiming.SPEECH_END_MS)

        /** הקטע הראשון של ההקלטה — ליומן. */
        var firstPiece: MicAudio? = null
            private set

        /** הקצה של התשובה שקרה בקטע [piece], אם קרה. */
        fun hear(piece: MicAudio): Edge? {
            if (piece.take != take) return null
            if (firstPiece == null) firstPiece = piece
            // ההד של החדר, מיד אחרי שסיים לדבר — לא תחילת תשובה.
            if (spokeUntil != null && piece.at < spokeUntil + CallTiming.ANSWER_ECHO_MS) return null
            return edges.feed(pcmRms(piece.pcm), noise.level())
        }
    }

    /**
     * כל קריאה, בכל שלב, נמחקת אחרי SAFETY_NET_MS מהרגע שהופיעה — אם מי שהיה צריך לסגור אותה לא סגר.
     * נמדד לכל קריאה (at) מחדש: שלב שזז לא מאריך אותה, וקריאה חדשה מקבלת זמן משלה.
     */
    private suspend fun safetyNet() {
        states.hostState.map { it.call?.at }.distinctUntilChanged().collectLatest { at ->
            if (at == null) return@collectLatest
            try {
                delay(CallTiming.SAFETY_NET_MS)
                log.warn("הקריאה ב-{} לא נסגרה תוך {} שניות — נמחקת", at, CallTiming.SAFETY_NET_MS / 1_000)
                host.callEnded(at)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.error("רשת הביטחון נכשלה בקריאה ב-{}", at, e)
            }
        }
    }
}

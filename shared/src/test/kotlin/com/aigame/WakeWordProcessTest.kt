package com.aigame

import com.aigame.devices.Microphone
import com.aigame.objects.CallTiming
import com.aigame.objects.HostEvent
import com.aigame.objects.MicAudio
import com.aigame.process.WakeWordProcess
import com.aigame.repository.AnswerStart
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.VoiceprintRepository
import com.aigame.repository.WakeWordRepository
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.state.AppStateManager
import com.aigame.state.Call
import com.aigame.state.CallStage
import com.aigame.state.Expression
import com.aigame.state.MicrophoneState
import com.aigame.state.Utterance
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * האוזניים של הקריאה בשם, על זמן מדומה: הגלאי (המזויף) מקבל את קטעי החדר מ-MicrophoneRepository האמיתי,
 * ו-WakeWordProcess מחליט אם קראו לו (HostRepository האמיתי). ברקע — רמת הרעש של החדר, ורשת הביטחון שמוחקת
 * קריאה שנתקעה. המתג של ההקשבה לחדר פועל (ברירת המחדל), אלא אם הבדיקה מכבה אותו. בלי HostProcess: קריאה
 * נשארת ב-CALLED עד שהבדיקה מזיזה אותה.
 *
 * ההקשבה לתשובה: את מה ש-HostProcess עושה (המשפט המוכן, LISTENING, ואחר כך ANSWERING) — הבדיקה עושה בעצמה
 * ([listening]), וכך גם את מה ש-RecordingProcess עושה (finishedUnderstanding). קטע "חזק" — RMS 0.3, "שקט" — 0;
 * הרעש — ברירת המחדל (0.01), אלא אם הבדיקה משמיעה חדר לפני הקריאה. את הכפתור לוחצת הבדיקה, כמו המסך
 * (startListening / stopListening).
 */
class WakeWordProcessTest {

    private val appStateManager = AppStateManager()
    private val mic = FakeMicrophone()
    private val detector = FakeWakeWord()
    private lateinit var host: HostRepository
    private lateinit var microphone: MicrophoneRepository
    private lateinit var process: WakeWordProcess

    private val call: Call? get() = appStateManager.hostState.value.call
    private val micState: MicrophoneState get() = appStateManager.microphoneState.value

    // FakeWakeWord שומע את השם כשהבית הראשון בקטע הוא 7. 1,600 בתים — 50ms.
    private val name = ByteArray(1_600) { 7 }

    /**
     * WakeWordProcess רץ, עם [wakeWord]. השעון של המארח — הזמן המדומה. [micClock] — מתי המיקרופון "הקליט"
     * כל קטע: גם הוא הזמן המדומה, אלא אם הבדיקה רוצה קטע שמגיע לגלאי באיחור. [device] — המכשיר: [mic],
     * אלא אם הבדיקה עוטפת אותו.
     */
    private fun TestScope.start(
        wakeWord: FakeWakeWord = detector,
        micClock: () -> Long = { testScheduler.currentTime },
        device: Microphone = mic,
    ) {
        host = HostRepository(appStateManager, now = { testScheduler.currentTime })
        microphone = MicrophoneRepository(appStateManager, InMemoryDataFiles(), device, now = micClock)
        process = WakeWordProcess(backgroundScope, appStateManager, host, microphone, WakeWordRepository(wakeWord))
        process.start()
    }

    /** כל Called שנשלח, לפי הסדר. */
    private fun TestScope.calledEvents(): List<HostEvent.Called> {
        val got = mutableListOf<HostEvent.Called>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            appStateManager.events.hostEvents.collect { if (it is HostEvent.Called) got += it }
        }
        return got
    }

    /** כל NobodyAnswered שנשלח, לפי הסדר. */
    private fun TestScope.nobodyAnsweredEvents(): List<HostEvent.NobodyAnswered> {
        val got = mutableListOf<HostEvent.NobodyAnswered>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            appStateManager.events.hostEvents.collect { if (it is HostEvent.NobodyAnswered) got += it }
        }
        return got
    }

    /** כל הקלטה של ההקשבה שנשלחה (events.answerRecordings). */
    private fun TestScope.answerRecordings(): List<ByteArray> {
        val got = mutableListOf<ByteArray>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            appStateManager.events.answerRecordings.collect { got += it }
        }
        return got
    }

    /** כל הקלטה של הכפתור שנשלחה (events.recordings). */
    private fun TestScope.buttonRecordings(): List<ByteArray> {
        val got = mutableListOf<ByteArray>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            appStateManager.events.recordings.collect { got += it }
        }
        return got
    }

    /**
     * מה ש-HostProcess עושה כשקוראים לו: השם עכשיו, המשפט המוכן (חצי שנייה), ורק אחרי שסיים — LISTENING.
     * חוזר כשההקשבה כבר פתוחה, בדיוק ברגע שסיים לדבר (spokeUntil). מחזיר את at של הקריאה.
     * [buttonHeld] — אורח לוחץ על הכפתור בדיוק כשהמשפט נגמר, ומחזיק.
     */
    private fun TestScope.listening(buttonHeld: Boolean = false): Long {
        val at = testScheduler.currentTime
        host.called(at)
        host.speak(Expression.NEUTRAL, Utterance("מה?", null))
        advanceTimeBy(500)
        host.speechFinished()
        if (buttonHeld) microphone.startListening()
        host.listenForAnswer(at)
        runCurrent()
        return at
    }

    @Test
    fun `without a detector - nothing listens`() = runTest {
        val none = FakeWakeWord(isConfigured = false)
        start(none)
        assertTrue(microphone.startRoomChunk()) // הקטעים באמת יוצאים — אין מי שמקשיב להם

        sound(mic, rms = 0.2, ms = 1_000)
        mic.audio(name)
        runCurrent()

        // הגלאי לא נשאל ולא אופס, אין קריאה, והרעש לא נמדד.
        assertEquals(0 to 0, none.asked to none.resets)
        assertNull(call)
        assertEquals(CallTiming.DEFAULT_NOISE, process.noiseLevel)

        // גם רשת הביטחון לא רצה: קריאה שמישהו השאיר — נשארת.
        val at = testScheduler.currentTime
        host.called(at)
        advanceTimeBy(CallTiming.SAFETY_NET_MS + 1)
        assertEquals(Call(at, CallStage.CALLED), call)
    }

    @Test
    fun `the name in a room piece - a call`() = runTest {
        start()
        val called = calledEvents()
        microphone.startRoomChunk()
        sound(mic, rms = 0.02, ms = 500)

        val at = testScheduler.currentTime
        mic.audio(name)
        runCurrent()

        assertEquals(Call(at, CallStage.CALLED), call)
        assertEquals(listOf(HostEvent.Called(at)), called)
        // כל קטע הגיע לגלאי. איפוס — בתחילת החתיכה, ואחרי השם.
        assertEquals(11, detector.asked)
        assertEquals(2, detector.resets)
    }

    @Test
    fun `not listening for the name - switch off, thinking, speaking, button held, understanding, enrolling`() = runTest {
        start()
        val memory = MemoryRepository(appStateManager, InMemoryMemoryStore())
        val voices = VoiceprintRepository(appStateManager, NoSpeakerRecognizer)
        microphone.startRoomChunk()

        // הקטע עם השם הוקלט כשהוא היה פנוי, ומגיע לגלאי כשכבר לא — נבדק לפי עכשיו. אחר כך פנוי שוב,
        // והחתיכה פתוחה (הכפתור קטע אותה — חדשה; פתוחה — startRoomChunk לא עושה כלום).
        fun notCalled(why: String, busy: () -> Unit, free: () -> Unit) {
            mic.audio(name)
            busy()
            runCurrent()
            assertNull(call, why)
            free()
            microphone.startRoomChunk()
        }

        notCalled("switch off", busy = { memory.setRoomListening(false) }, free = { memory.setRoomListening(true) })
        notCalled("thinking", busy = { host.thinking() }, free = { host.awake() })
        notCalled("speaking", busy = { host.speak(Expression.NEUTRAL, Utterance("רגע", null)) }, free = { host.awake() })
        notCalled("button held", busy = { microphone.startListening() }, free = { microphone.stopListening(keep = false) })
        notCalled(
            "understanding",
            busy = { microphone.startListening(); microphone.stopListening(keep = true) },
            free = { microphone.finishedUnderstanding() },
        )
        notCalled("enrolling", busy = { voices.startEnrollment("דנה") }, free = { voices.cancelEnrollment() })

        // כל הקטעים הגיעו לגלאי — שיקבל רצף. וכשהכל פנוי, השם הוא קריאה: מה שחסם היה המצב.
        mic.audio(name)
        runCurrent()
        assertEquals(7, detector.asked)
        assertEquals(CallStage.CALLED, call?.stage)
    }

    @Test
    fun `a name piece that arrives after the switch went off - not a call`() = runTest {
        start()
        val memory = MemoryRepository(appStateManager, InMemoryMemoryStore())
        microphone.startRoomChunk()

        mic.audio(name) // הוקלט כשהמתג עוד פעל
        memory.setRoomListening(false)
        runCurrent()

        assertNull(call)
    }

    @Test
    fun `a piece recorded right after he spoke - not a call, even when it arrives late`() = runTest {
        var recordedAt = 0L
        start(micClock = { recordedAt })
        microphone.startRoomChunk()
        host.speak(Expression.NEUTRAL, Utterance("שלום", null))
        advanceTimeBy(3_000)
        host.speechFinished()
        val spokeUntil = assertNotNull(appStateManager.hostState.value.spokeUntil)

        // הוקלט בחלון ההד, ומגיע לגלאי כשהזמן כבר הרבה אחרי החלון.
        recordedAt = spokeUntil + CallTiming.NAME_ECHO_MS - 1
        advanceTimeBy(5_000)
        mic.audio(name)
        runCurrent()
        assertNull(call)

        // הוקלט מיד אחרי החלון — קריאה.
        recordedAt = spokeUntil + CallTiming.NAME_ECHO_MS
        mic.audio(name)
        runCurrent()
        assertEquals(Call(recordedAt, CallStage.CALLED), call)
    }

    @Test
    fun `a second name during a call - no second call`() = runTest {
        start()
        val called = calledEvents()
        microphone.startRoomChunk()

        val first = testScheduler.currentTime
        mic.audio(name)
        advanceTimeBy(50)
        sound(mic, rms = 0.02, ms = 500)
        mic.audio(name) // עוד "ג'ימיקלוד", בזמן שהוא עוד אומר את המשפט
        runCurrent()

        assertEquals(Call(first, CallStage.CALLED), call)
        assertEquals(listOf(HostEvent.Called(first)), called)
        // גם השני, שלא נענה, מאפס את הגלאי: תחילת החתיכה, השם הראשון, והשני.
        assertEquals(3, detector.resets)
    }

    @Test
    fun `a new chunk resets the detector`() = runTest {
        start()
        microphone.startRoomChunk()
        sound(mic, rms = 0.02, ms = 500)
        assertEquals(1, detector.resets)

        sound(mic, rms = 0.02, ms = 500) // אותה חתיכה — הגלאי ממשיך את הרצף
        assertEquals(1, detector.resets)

        microphone.endRoomChunk()
        microphone.startRoomChunk()
        sound(mic, rms = 0.02, ms = 100)
        assertEquals(2, detector.resets)
        assertEquals(22, detector.asked)
    }

    @Test
    fun `the noise level follows the room, and stops at the name`() = runTest {
        start()
        microphone.startRoomChunk()
        sound(mic, rms = 0.02, ms = 10_000)
        assertEquals(0.02, process.noiseLevel, 0.001)

        val at = testScheduler.currentTime
        mic.audio(name)
        advanceTimeBy(50)
        assertEquals(CallStage.CALLED, call?.stage)
        // אחרי השם מדבר האורח, ואחר כך הטאבלט עצמו — זה לא הרעש של החדר.
        sound(mic, rms = 0.2, ms = 10_000)
        assertEquals(0.02, process.noiseLevel, 0.001)

        // הקריאה נגמרה — הרעש שוב עוקב אחרי החדר.
        host.callEnded(at)
        sound(mic, rms = 0.2, ms = 10_000)
        assertEquals(0.2, process.noiseLevel, 0.001)
    }

    @Test
    fun `pieces of the answer - not for the name, and not noise even when they arrive late`() = runTest {
        start()
        val at = testScheduler.currentTime
        host.called(at)
        host.listenForAnswer(at)
        assertIs<AnswerStart.Opened>(microphone.startAnswer())
        repeat(40) { mic.audio(pcmOf(0.3)) }
        mic.audio(name)
        // ההקשבה נסגרה והקריאה נגמרה — ורק עכשיו הקטעים שלה מגיעים לתהליך.
        microphone.endAnswer(keep = false)
        host.callEnded(at)
        runCurrent()

        assertEquals(0, detector.asked)
        assertEquals(CallTiming.DEFAULT_NOISE, process.noiseLevel)
        assertNull(call)
    }

    @Test
    fun `a piece that fails does not stop listening for the name`() = runTest {
        detector.resetThrowsOnce = true // הקטע הראשון בחתיכה מאפס את הגלאי — והאיפוס נופל
        start()
        microphone.startRoomChunk()
        sound(mic, rms = 0.02, ms = 100)

        mic.audio(name)
        runCurrent()

        assertEquals(CallStage.CALLED, call?.stage)
    }

    @Test
    fun `the safety net clears a call left in CALLED after 2 minutes`() = runTest {
        start()
        val at = testScheduler.currentTime
        host.called(at)
        runCurrent()

        advanceTimeBy(CallTiming.SAFETY_NET_MS - 1)
        assertEquals(Call(at, CallStage.CALLED), call)
        advanceTimeBy(2)
        assertNull(call)
    }

    @Test
    fun `the safety net clears a call left in ANSWERING after 2 minutes`() = runTest {
        start()
        val at = testScheduler.currentTime
        host.called(at)
        host.listenForAnswer(at)
        runCurrent()

        // השלב זז באמצע: אף אחד לא ענה, וההקשבה העבירה ל-ANSWERING — ואין HostProcess שיסגור.
        // השעון של הרשת לא מתחיל מחדש: נמדד מהשם.
        advanceTimeBy(60_000)
        assertEquals(Call(at, CallStage.ANSWERING), call)
        advanceTimeBy(CallTiming.SAFETY_NET_MS - 60_000 - 1)
        assertEquals(Call(at, CallStage.ANSWERING), call)
        advanceTimeBy(2)
        assertNull(call)
    }

    @Test
    fun `the safety net times each call from its own name`() = runTest {
        start()
        val first = testScheduler.currentTime
        host.called(first)
        runCurrent()
        advanceTimeBy(30_000)
        host.callEnded(first) // נסגרה כרגיל
        advanceTimeBy(30_000)

        val second = testScheduler.currentTime
        host.called(second)
        runCurrent()
        advanceTimeBy(CallTiming.SAFETY_NET_MS - 1)
        assertEquals(Call(second, CallStage.CALLED), call)
        advanceTimeBy(2)
        assertNull(call)
    }

    // ============================================================
    //  ההקשבה לתשובה
    // ============================================================

    @Test
    fun `spoke then went quiet - the answer recording is sent`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()
        assertTrue(micState.isAnswering)
        assertEquals(1, mic.starts)

        sound(mic, rms = 0.3, ms = 1_000)
        sound(mic, rms = 0.0, ms = 900)
        assertTrue(sent.isEmpty()) // עוד לא שנייה של שקט — אולי רק נשם
        sound(mic, rms = 0.0, ms = 100)

        assertEquals(1, sent.size)
        assertEquals(1, mic.stops)
        assertFalse(micState.isAnswering)
        assertTrue(micState.isUnderstanding)
        assertTrue(nobody.isEmpty())
        // הקריאה מחכה שהתשובה תעובד — לא נסגרת לפני ש-HostProcess עונה.
        assertEquals(Call(at, CallStage.LISTENING), call)
    }

    @Test
    fun `nobody spoke for 5 seconds - nobody answered`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        sound(mic, rms = 0.005, ms = 4_950) // רחש — מתחת לסף
        advanceTimeBy(49)
        assertEquals(Call(at, CallStage.LISTENING), call)
        assertTrue(micState.isAnswering)
        assertTrue(nobody.isEmpty())

        advanceTimeBy(2)
        assertEquals(listOf(HostEvent.NobodyAnswered(at)), nobody)
        assertEquals(Call(at, CallStage.ANSWERING), call)
        assertFalse(micState.isAnswering)
        assertFalse(micState.isUnderstanding)
        assertEquals(1, mic.stops)
        assertTrue(sent.isEmpty())

        // מכאן הקריאה של HostProcess ("טוב, לא משנה."): ההקשבה לא סוגרת אותה מתחת לרגליים שלו.
        advanceTimeBy(CallTiming.MAX_ANSWER_MS)
        assertEquals(Call(at, CallStage.ANSWERING), call)
    }

    @Test
    fun `speech still waiting in the queue when 5 seconds run out - it counts`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        // השעון של 5 השניות מגיע בדיוק עכשיו, ועוד לא רץ. הקטעים הוקלטו ממש לפני, וה-dispatcher מגיע אליהם רק
        // אחרי השעון: הם כבר בתור כשהשעון מנצח — כמו קטעים שמחכים בטאבלט עמוס.
        advanceTimeBy(CallTiming.START_WITHIN_MS)
        repeat((CallTiming.SPEECH_START_MS / 50).toInt()) { mic.audio(pcmOf(0.3)) }
        runCurrent()
        assertTrue(nobody.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)
        assertTrue(micState.isAnswering)

        // התחילו — ומכאן כרגיל: שנייה של שקט, סיימו, והתשובה נשלחת.
        sound(mic, rms = 0.0, ms = 1_000)
        assertEquals(1, sent.size)
        assertTrue(nobody.isEmpty())
    }

    @Test
    fun `pieces waiting in the queue when 5 seconds run out, too short to start - nobody answered`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        // כמו למעלה, אבל קטע אחד פחות מ-SPEECH_START_MS: נספרים, ולא מתחילים דיבור.
        advanceTimeBy(CallTiming.START_WITHIN_MS)
        repeat((CallTiming.SPEECH_START_MS / 50).toInt() - 1) { mic.audio(pcmOf(0.3)) }
        runCurrent()

        assertEquals(listOf(HostEvent.NobodyAnswered(at)), nobody)
        assertEquals(Call(at, CallStage.ANSWERING), call)
        assertFalse(micState.isAnswering)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `spoke without a pause - closed after 15 seconds`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        sound(mic, rms = 0.3, ms = 14_950)
        advanceTimeBy(49)
        assertTrue(sent.isEmpty())
        assertTrue(micState.isAnswering)

        advanceTimeBy(2)
        assertEquals(1, sent.size)
        assertFalse(micState.isAnswering)
        assertTrue(micState.isUnderstanding)
        assertTrue(nobody.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)
    }

    @Test
    fun `an instant short answer counts`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        listening()

        // "משימה!" — מיד אחרי חלון ההד, 0.3 שניות.
        sound(mic, rms = 0.0, ms = CallTiming.ANSWER_ECHO_MS.toInt())
        sound(mic, rms = 0.3, ms = 300)
        sound(mic, rms = 0.0, ms = 1_000)

        assertEquals(1, sent.size)
        assertTrue(nobody.isEmpty())
    }

    @Test
    fun `speech right after the echo window counts from its first piece`() = runTest {
        start()
        val sent = answerRecordings()
        listening()

        // הקטע הראשון שאחרי החלון כבר נספר: בדיוק SPEECH_START_MS של קול, מהקטע ההוא — "התחילו".
        sound(mic, rms = 0.0, ms = CallTiming.ANSWER_ECHO_MS.toInt())
        sound(mic, rms = 0.3, ms = CallTiming.SPEECH_START_MS.toInt())
        sound(mic, rms = 0.0, ms = 1_000)

        assertEquals(1, sent.size)
    }

    @Test
    fun `the echo right after he spoke does not count`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        // חזק רק בחלון ההד — ארוך מספיק כדי להיחשב "התחילו", אם היה נספר.
        sound(mic, rms = 0.3, ms = CallTiming.ANSWER_ECHO_MS.toInt())
        sound(mic, rms = 0.0, ms = (CallTiming.START_WITHIN_MS - CallTiming.ANSWER_ECHO_MS).toInt())
        runCurrent()

        assertEquals(listOf(HostEvent.NobodyAnswered(at)), nobody)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `in a loud room only speech above the noise counts`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        microphone.startRoomChunk()
        sound(mic, rms = 0.2, ms = CallTiming.NOISE_WINDOW_MS.toInt())
        assertEquals(0.2, process.noiseLevel, 0.001)

        // 0.3 — מעל הרעש, אבל לא בבירור: לא נחשב שהתחילו.
        val first = listening()
        sound(mic, rms = 0.3, ms = CallTiming.START_WITHIN_MS.toInt())
        runCurrent()
        assertEquals(listOf(HostEvent.NobodyAnswered(first)), nobody)
        assertTrue(sent.isEmpty())
        host.callEnded(first) // HostProcess אמר "טוב, לא משנה."

        // 0.6 — בבירור מעל הרעש: תשובה. וחזרה לרעש של החדר — סיימו.
        listening()
        sound(mic, rms = 0.6, ms = 1_000)
        sound(mic, rms = 0.2, ms = 1_000)
        assertEquals(1, sent.size)
        assertEquals(listOf(HostEvent.NobodyAnswered(first)), nobody)
    }

    @Test
    fun `spoke, but the recording was too short - nobody answered`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        mic.next = { null }
        val at = listening()

        sound(mic, rms = 0.3, ms = 500)
        sound(mic, rms = 0.0, ms = 1_000)

        assertEquals(listOf(HostEvent.NobodyAnswered(at)), nobody)
        assertEquals(Call(at, CallStage.ANSWERING), call)
        assertFalse(micState.isAnswering)
        assertFalse(micState.isUnderstanding)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `the call left listening - the microphone closes at once`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()
        sound(mic, rms = 0.3, ms = 500) // התחילו לדבר

        host.answering(at) // טקסט מהפאנל: HostProcess כבר עונה
        runCurrent()
        assertEquals(1, mic.stops)
        assertFalse(micState.isAnswering)

        advanceTimeBy(CallTiming.MAX_ANSWER_MS)
        assertTrue(sent.isEmpty())
        assertTrue(nobody.isEmpty())
        assertFalse(micState.isUnderstanding)
        // הקריאה של HostProcess עכשיו — ההקשבה לא סוגרת אותה.
        assertEquals(Call(at, CallStage.ANSWERING), call)
    }

    @Test
    fun `no microphone - nobody answered`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        mic.available = false
        val at = listening()

        assertEquals(1, mic.attempts)
        assertEquals(listOf(HostEvent.NobodyAnswered(at)), nobody)
        assertEquals(Call(at, CallStage.ANSWERING), call)
        assertFalse(micState.isAnswering)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `the room switch turned off mid-listening - the answer is still sent`() = runTest {
        start()
        val memory = MemoryRepository(appStateManager, InMemoryMemoryStore())
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        sound(mic, rms = 0.3, ms = 500)
        memory.setRoomListening(false) // זו שיחה ישירה איתו — לא הקשבה לחדר
        sound(mic, rms = 0.3, ms = 500)
        sound(mic, rms = 0.0, ms = 1_000)

        assertEquals(1, sent.size)
        assertTrue(nobody.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)
    }

    @Test
    fun `after the answer is sent - the call waits while it is understood, then 2 seconds`() = runTest {
        start()
        val at = listening()
        sound(mic, rms = 0.3, ms = 500)
        sound(mic, rms = 0.0, ms = 1_000)
        assertTrue(micState.isUnderstanding)

        // ההקלטה בעיבוד — כמה שזה לוקח, הקריאה מחכה.
        advanceTimeBy(CallTiming.MAX_ANSWER_MS)
        assertEquals(Call(at, CallStage.LISTENING), call)

        // RecordingProcess סיים, ו-HostProcess לא לקח את הקריאה: עוד 2 שניות — ונסגרת בשקט.
        microphone.finishedUnderstanding()
        advanceTimeBy(CallTiming.AFTER_UNDERSTANDING_MS - 1)
        assertEquals(Call(at, CallStage.LISTENING), call)
        advanceTimeBy(2)
        assertNull(call)
    }

    @Test
    fun `after the answer is sent - he answers, and the next call is heard at once`() = runTest {
        start()
        val sent = answerRecordings()
        val first = listening()
        sound(mic, rms = 0.3, ms = 500)
        sound(mic, rms = 0.0, ms = 1_000)
        assertEquals(1, sent.size)

        // HostProcess לוקח את התשובה, עונה, וסוגר — וההקלטה עוד בעיבוד: ההקשבה לא מחכה לה.
        host.answering(first)
        runCurrent()
        assertEquals(Call(first, CallStage.ANSWERING), call)
        host.callEnded(first)

        listening()
        assertEquals(2, mic.starts)
        assertTrue(micState.isAnswering)
    }

    @Test
    fun `a piece that comes while the microphone opens is not lost`() = runTest {
        // מכשיר מהיר: הקטע הראשון מגיע עוד בתוך startAnswer — ההקשבה כבר רשומה לקטעים, אז גם הוא נספר.
        val device = EagerMicrophone(mic)
        start(device = device)
        val sent = answerRecordings()
        val at = testScheduler.currentTime
        host.called(at)
        host.speak(Expression.NEUTRAL, Utterance("מה?", null))
        advanceTimeBy(500)
        host.speechFinished()
        advanceTimeBy(CallTiming.ANSWER_ECHO_MS) // HostProcess הגיע ל-listenForAnswer כשחלון ההד כבר עבר
        device.first = pcmOf(0.3)
        host.listenForAnswer(at)
        runCurrent()

        // עוד שלושה קטעים חזקים: יחד עם הראשון — בדיוק SPEECH_START_MS.
        sound(mic, rms = 0.3, ms = (CallTiming.SPEECH_START_MS - 50).toInt())
        sound(mic, rms = 0.0, ms = 1_000)

        assertEquals(1, sent.size)
    }

    @Test
    fun `pieces of another recording do not count`() = runTest {
        start()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        // קטעים חזקים של הקשבה, עם מספר הקלטה אחר — למשל קטעים אחרונים של הקשבה קודמת שהגיעו באיחור.
        repeat(40) {
            appStateManager.events.addMicAudio(MicAudio(pcmOf(0.3), testScheduler.currentTime, take = -1, forAnswer = true))
            advanceTimeBy(50)
        }
        sound(mic, rms = 0.0, ms = (CallTiming.START_WITHIN_MS - 2_000).toInt())
        runCurrent()

        assertEquals(listOf(HostEvent.NobodyAnswered(at)), nobody)
    }

    // ============================================================
    //  הכפתור, חריגות ועצירה
    // ============================================================

    @Test
    fun `the button takes over - no nobody answered, even a moment before 5 seconds`() = runTest {
        start()
        val recordings = buttonRecordings()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        sound(mic, rms = 0.0, ms = 4_950) // שקט — עוד רגע "טוב, לא משנה"
        microphone.startListening() // ואז אורח לוחץ: אותה הקלטה, עכשיו של הכפתור
        runCurrent()
        assertFalse(micState.isAnswering)
        assertTrue(micState.isListening)

        advanceTimeBy(1_000) // 5 השניות עוברות כשהכפתור מוחזק
        assertTrue(nobody.isEmpty())
        microphone.stopListening(keep = true)
        runCurrent()

        // הקלטה אחת, של הכפתור — לא של ההקשבה. והקריאה מחכה לה: היא התשובה.
        assertEquals(1, recordings.size)
        assertTrue(sent.isEmpty())
        assertEquals(1 to 1, mic.starts to mic.stops)
        assertTrue(nobody.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)
    }

    @Test
    fun `the button pressed right as 5 seconds run out - no nobody answered`() = runTest {
        start()
        val recordings = buttonRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        // השעון של 5 השניות מגיע בדיוק עכשיו, ועוד לא רץ — הלחיצה והשעון באותו רגע.
        advanceTimeBy(CallTiming.START_WITHIN_MS)
        microphone.startListening()
        runCurrent()
        assertTrue(nobody.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)

        microphone.stopListening(keep = true)
        runCurrent()
        assertEquals(1, recordings.size)
        assertTrue(nobody.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)
    }

    @Test
    fun `the button pressed right as the answer closes - its recording is the answer`() = runTest {
        start()
        val recordings = buttonRecordings()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()

        // מדבר בלי הפסקה, ו-15 השניות מגיעות בדיוק כשאורח לוחץ.
        sound(mic, rms = 0.3, ms = 14_950)
        advanceTimeBy(50)
        microphone.startListening()
        runCurrent()
        assertTrue(sent.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)

        microphone.stopListening(keep = true)
        runCurrent()
        assertEquals(1, recordings.size)
        assertTrue(sent.isEmpty())
        assertTrue(nobody.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)
    }

    @Test
    fun `the button held when listening starts - its recording is the answer`() = runTest {
        start()
        val recordings = buttonRecordings()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening(buttonHeld = true)
        // לא נפתח כלום: הכפתור כבר מקליט.
        assertEquals(1, mic.starts)
        assertFalse(micState.isAnswering)

        advanceTimeBy(8_000) // מחזיק — הרבה יותר מ-5 שניות, ואין "לא ענו"
        assertTrue(nobody.isEmpty())
        assertEquals(Call(at, CallStage.LISTENING), call)

        microphone.stopListening(keep = true)
        runCurrent()
        assertEquals(1, recordings.size)
        assertTrue(sent.isEmpty())

        // ההקלטה בעיבוד — כמה שזה לוקח, הקריאה מחכה. ואחרי שעובדה — עוד 2 שניות.
        advanceTimeBy(CallTiming.MAX_ANSWER_MS)
        assertEquals(Call(at, CallStage.LISTENING), call)
        microphone.finishedUnderstanding()
        advanceTimeBy(CallTiming.AFTER_UNDERSTANDING_MS - 1)
        assertEquals(Call(at, CallStage.LISTENING), call)
        advanceTimeBy(2)
        assertNull(call)
        assertTrue(nobody.isEmpty())
    }

    @Test
    fun `the button held when listening starts, then cancelled - the call ends quietly`() = runTest {
        start()
        val recordings = buttonRecordings()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening(buttonHeld = true)
        advanceTimeBy(3_000)
        assertEquals(Call(at, CallStage.LISTENING), call)

        microphone.stopListening(keep = false) // התחרט
        advanceTimeBy(CallTiming.AFTER_UNDERSTANDING_MS + 1)

        // נגמרת בלי "טוב, לא משנה." — ובלי שום הקלטה.
        assertNull(call)
        assertTrue(nobody.isEmpty())
        assertTrue(recordings.isEmpty())
        assertTrue(sent.isEmpty())
        assertFalse(micState.isListening)
        assertFalse(micState.isAnswering)
    }

    @Test
    fun `the button recording came out too short - the call ends quietly`() = runTest {
        start()
        val recordings = buttonRecordings()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        mic.next = { null }
        val at = listening()

        microphone.startListening()
        advanceTimeBy(300)
        assertEquals(Call(at, CallStage.LISTENING), call)
        microphone.stopListening(keep = true) // קצרה מדי — אין הקלטה
        runCurrent()
        assertFalse(micState.isUnderstanding)

        advanceTimeBy(CallTiming.AFTER_UNDERSTANDING_MS + 1)
        assertNull(call)
        assertTrue(nobody.isEmpty())
        assertTrue(recordings.isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `enrollment took the answer - the call ends quietly`() = runTest {
        start()
        val voices = VoiceprintRepository(appStateManager, NoSpeakerRecognizer)
        val recordings = buttonRecordings()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        val at = listening()
        sound(mic, rms = 0.3, ms = 500) // מה שנשמע לפני הלחיצה — לא לטביעת הקול

        voices.startEnrollment("דנה")
        microphone.startListening()
        runCurrent()
        // ההקלטה של ההקשבה נזרקה, והכפתור מקליט מחדש. הקריאה מחכה לו.
        assertEquals(1 to 2, mic.stops to mic.starts)
        assertFalse(micState.isAnswering)
        assertTrue(micState.isListening)
        advanceTimeBy(3_000)
        assertEquals(Call(at, CallStage.LISTENING), call)

        microphone.stopListening(keep = true)
        runCurrent()
        assertEquals(1, recordings.size) // לטביעת הקול — לא תשובה
        assertTrue(sent.isEmpty())

        // RecordingProcess שמר אותה על השחקן, ו-HostProcess לא שמע כלום: הקריאה נגמרת בשקט.
        microphone.finishedUnderstanding()
        advanceTimeBy(CallTiming.AFTER_UNDERSTANDING_MS + 1)
        assertNull(call)
        assertTrue(nobody.isEmpty())
    }

    @Test
    fun `understanding went up and down with no answer - the call ends quietly after 2 seconds`() = runTest {
        start()
        val nobody = nobodyAnsweredEvents()
        val at = listening()
        sound(mic, rms = 0.3, ms = 500)
        microphone.startListening()
        sound(mic, rms = 0.3, ms = 1_000)
        microphone.stopListening(keep = true)
        runCurrent()
        assertTrue(micState.isUnderstanding)

        // ההקלטה של הכפתור בעיבוד — כמה שזה לוקח, הקריאה מחכה.
        advanceTimeBy(CallTiming.MAX_ANSWER_MS)
        assertEquals(Call(at, CallStage.LISTENING), call)

        // העיבוד נגמר, ושום תשובה לא לקחה את הקריאה (למשל העיבוד נכשל): עוד 2 שניות — ונגמרת בשקט.
        microphone.finishedUnderstanding()
        advanceTimeBy(CallTiming.AFTER_UNDERSTANDING_MS - 1)
        assertEquals(Call(at, CallStage.LISTENING), call)
        advanceTimeBy(2)
        assertNull(call)
        assertTrue(nobody.isEmpty())
    }

    @Test
    fun `an exception inside a call - the call ends at once and the next call works`() = runTest {
        start()
        val sent = answerRecordings()
        val nobody = nobodyAnsweredEvents()
        mic.next = { error("נפל") } // המכשיר נופל כשההקשבה נסגרת
        listening()
        sound(mic, rms = 0.3, ms = 500)
        sound(mic, rms = 0.0, ms = 1_000)

        // נגמרה מיד — לא אחרי 2 הדקות של רשת הביטחון — ובשקט.
        assertNull(call)
        assertFalse(micState.isAnswering)
        assertFalse(micState.isUnderstanding)
        assertTrue(nobody.isEmpty())
        assertTrue(sent.isEmpty())

        // הקריאה הבאה, עם מכשיר שעובד — מקשיבים לה כרגיל.
        mic.next = { recording(1) }
        val second = listening()
        assertEquals(2, mic.starts)
        assertTrue(micState.isAnswering)
        sound(mic, rms = 0.3, ms = 500)
        sound(mic, rms = 0.0, ms = 1_000)
        assertEquals(1, sent.size)
        assertEquals(Call(second, CallStage.LISTENING), call)
    }

    @Test
    fun `stopping the process mid-listening closes the microphone`() = runTest {
        start()
        val sent = answerRecordings()
        listening()
        sound(mic, rms = 0.3, ms = 500)
        assertTrue(micState.isAnswering)

        process.stop()
        runCurrent()

        assertFalse(micState.isAnswering)
        assertEquals(1, mic.stops)
        assertTrue(sent.isEmpty())
        assertNull(call)
    }

    @Test
    fun `the microphone fails while closing in the finally - the call still ends`() = runTest {
        start()
        listening()
        sound(mic, rms = 0.3, ms = 500)
        mic.next = { error("נפל") } // המכשיר נופל כשה-finally סוגר את ההקשבה

        process.stop()
        runCurrent()

        // לא נשארת ב-LISTENING עד רשת הביטחון: 2 דקות שבהן הוא חירש לשם, והשעון והחדר מחכים.
        assertFalse(micState.isAnswering)
        assertNull(call)
    }

    // ============================================================
    //  הוא שאל שאלה — יותר סבלני מאשר אחרי קריאה
    // ============================================================

    /** הוא שאל, וסיים לדבר עכשיו. */
    private fun TestScope.asked(): Long {
        val at = checkNotNull(host.asking())
        host.speak(Expression.NEUTRAL, Utterance("ספר לי עליך", null))
        advanceTimeBy(500)
        host.speechFinished()
        host.listenForAnswer(at)
        runCurrent()
        return at
    }

    @Test
    fun `after his question - 8 seconds to start`() = runTest {
        start()
        val nobody = nobodyAnsweredEvents()
        val at = asked()

        sound(mic, rms = 0.0, ms = CallTiming.QUESTION_START_WITHIN_MS.toInt() - 50)
        runCurrent()
        assertTrue(appStateManager.microphoneState.value.isAnswering)
        assertTrue(nobody.isEmpty())

        sound(mic, rms = 0.0, ms = 50)
        runCurrent()
        assertEquals(listOf(HostEvent.NobodyAnswered(at)), nobody)
    }

    /** מי שמספר על עצמו עוצר לחשוב: שנייה של שקט לא סוגרת. */
    @Test
    fun `after his question - a pause of a second does not end the answer`() = runTest {
        start()
        val sent = answerRecordings()
        asked()

        sound(mic, rms = 0.0, ms = 500)
        sound(mic, rms = 0.3, ms = 1_000)
        sound(mic, rms = 0.0, ms = CallTiming.SPEECH_END_MS.toInt() + 200)
        runCurrent()
        assertTrue(sent.isEmpty())

        sound(mic, rms = 0.3, ms = 1_000)
        sound(mic, rms = 0.0, ms = CallTiming.QUESTION_SPEECH_END_MS.toInt())
        runCurrent()
        assertEquals(1, sent.size)
    }

    @Test
    fun `after his question - an answer without a pause closes after 20 seconds`() = runTest {
        start()
        val sent = answerRecordings()
        asked()

        sound(mic, rms = 0.3, ms = CallTiming.QUESTION_MAX_ANSWER_MS.toInt() - 50)
        runCurrent()
        assertTrue(sent.isEmpty())

        sound(mic, rms = 0.3, ms = 100)
        runCurrent()
        assertEquals(1, sent.size)
    }
}

/** מכשיר שהקטע הראשון שלו ([first], אם נקבע) מגיע כבר בתוך start() — לפני שמישהו אחר הספיק לרוץ. */
private class EagerMicrophone(private val inner: FakeMicrophone) : Microphone by inner {
    var first: ByteArray? = null

    override fun start(onAudio: (ByteArray) -> Unit): Boolean {
        val ok = inner.start(onAudio)
        if (ok) first?.let(onAudio)
        return ok
    }
}

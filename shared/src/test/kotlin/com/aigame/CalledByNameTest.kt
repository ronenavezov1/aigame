package com.aigame

import com.aiagent.lib.agent.AgentHistory
import com.aiagent.lib.llm.FunctionCall
import com.aiagent.lib.llm.LlmResponse
import com.aigame.objects.CallTiming
import com.aigame.objects.FillerExamples
import com.aigame.objects.HOST_NAME
import com.aigame.process.RecordingProcess
import com.aigame.process.WakeWordProcess
import com.aigame.repository.FillerRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.SpeechToTextRepository
import com.aigame.repository.VoiceprintRepository
import com.aigame.repository.WakeWordRepository
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.SpeechStyle
import com.aigame.speech.SpeechToText
import com.aigame.speech.TextToSpeech
import com.aigame.state.Call
import com.aigame.state.CallStage
import com.aigame.state.MicrophoneState
import com.aigame.state.Phase
import com.aigame.storage.FolderDataFiles
import com.aigame.storage.MemoryStorage
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * קוראים לו בשם, מקצה לקצה, על זמן מדומה. הכל אמיתי חוץ מהמכשירים ומהמודלים: הגלאי (המזויף) שומע את השם בחתיכה
 * של החדר; WakeWordProcess קורא לו; המארח (TestParty — HostProcess והמוח מעל מודל מזויף) אומר את המשפט המוכן;
 * WakeWordProcess מקשיב לתשובה לפי הדיבור; RecordingProcess מתמלל (זיהוי דיבור מזויף: [said]); והמארח עונה.
 * כולם על אותו AppStateManager ואותו HostRepository. משפט ההמתנה "רגע." מוקלט — כך רואים שהתשובה לקריאה יוצאת בלעדיו.
 *
 * בלי RoomProcess (הלולאות שלו לא נגמרות): את החתיכה של החדר הבדיקה פותחת בעצמה, ושולחת בה את השם. את הכפתור לוחצת
 * הבדיקה, כמו המסך (startListening / stopListening); טקסט מהפאנל — host.hear, כמו המסך. קטע "חזק" — RMS 0.3,
 * "שקט" — 0, והחדר לפני השם — 0.02, אלא אם הבדיקה משמיעה חדר רועש.
 */
class CalledByNameTest {

    private val dir = Files.createTempDirectory("called-by-name-test")
    private val parties = mutableListOf<TestParty>()
    private val mic = FakeMicrophone()

    // FakeWakeWord שומע את השם כשהבית הראשון בקטע הוא 7. 1,600 בתים — 50ms.
    private val name = ByteArray(1_600) { 7 }

    // מה ש"זיהוי הדיבור" שומע בכל הקלטה. null — לא הובן כלום.
    private var said: String? = "תן לי משימה"

    private var llm = ScriptedLlm { LlmResponse(textReply = "משימה: לשיר.") }

    private lateinit var party: TestParty
    private lateinit var microphone: MicrophoneRepository
    private lateinit var memory: MemoryRepository

    private val spoken: List<String> get() = party.spoken.map { it.first }
    private val memoryNow get() = party.memory
    private val call: Call? get() = party.appStateManager.hostState.value.call
    private val micState: MicrophoneState get() = party.appStateManager.microphoneState.value

    @AfterTest
    fun close() = parties.forEach { it.close() }

    /** "מקליט" את הטקסט עצמו. */
    private object TextTts : TextToSpeech {
        override suspend fun synthesize(text: String, style: SpeechStyle) = text.toByteArray()
    }

    /**
     * המארח, ולידו — על אותו מצב ואותו HostRepository — המיקרופון (השעון שלו: הזמן המדומה), RecordingProcess ו-WakeWordProcess,
     * שניהם על backgroundScope. "רגע." מוקלט לפני שהמארח עולה.
     */
    private suspend fun TestScope.start() {
        val fillers = FillerRepository(TextTts, FolderDataFiles(dir), FillerExamples(thinking = listOf("רגע."))).also { it.prepare() }
        party = TestParty(this, llm, dir, fillers).also { parties += it }
        val states = party.appStateManager
        microphone = MicrophoneRepository(states, InMemoryDataFiles(), mic, now = { testScheduler.currentTime })
        memory = MemoryRepository(states, MemoryStorage(dir))
        val stt = object : SpeechToText {
            override val isConfigured = true
            override suspend fun transcribe(wav: ByteArray, hints: List<String>) = said
        }
        RecordingProcess(
            backgroundScope, states, party.host, memory, microphone,
            SpeechToTextRepository(states, stt, HOST_NAME), VoiceprintRepository(states, NoSpeakerRecognizer),
        ).start()
        WakeWordProcess(backgroundScope, states, party.host, microphone, WakeWordRepository(FakeWakeWord())).start()
    }

    /**
     * החתיכה של החדר נפתחת, [roomMs] של חדר ב-[roomRms], ואז "ג'ימיקלוד". חוזר כשהוא כבר אמר את המשפט, וההקשבה
     * לתשובה פתוחה — בדיוק ברגע שסיים לדבר. מחזיר את at של הקריאה.
     */
    private fun TestScope.callByName(roomRms: Double = 0.02, roomMs: Int = 1_000): Long {
        assertTrue(microphone.startRoomChunk())
        sound(mic, rms = roomRms, ms = roomMs)
        val at = testScheduler.currentTime
        mic.audio(name)
        runCurrent()

        assertEquals(listOf("מה אתה רוצה??"), spoken)
        // בזמן שאמר את המשפט הקריאה עוד הייתה ב-CALLED: המיקרופון לא נפתח על הקול שלו.
        assertEquals(listOf<CallStage?>(CallStage.CALLED), party.stageWhileSpeaking)
        assertEquals(Call(at, CallStage.LISTENING), call)
        assertTrue(micState.isAnswering)
        return at
    }

    /** כל הקלטה של ההקשבה שנשלחה (events.answerRecordings). */
    private fun TestScope.answerRecordings(): List<ByteArray> {
        val got = mutableListOf<ByteArray>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            party.appStateManager.events.answerRecordings.collect { got += it }
        }
        return got
    }

    /** כל הקלטה של הכפתור שנשלחה (events.recordings). */
    private fun TestScope.buttonRecordings(): List<ByteArray> {
        val got = mutableListOf<ByteArray>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            party.appStateManager.events.recordings.collect { got += it }
        }
        return got
    }

    @Test
    fun `called by name - the line, the answer heard, and an answer without a filler`() = runTest {
        start()
        val sent = answerRecordings()
        callByName()

        sound(mic, rms = 0.3, ms = 1_000)
        sound(mic, rms = 0.0, ms = 1_000)
        runCurrent()

        assertEquals(1, sent.size)
        assertEquals(listOf("מה אתה רוצה??", "משימה: לשיר."), spoken)
        assertFalse("רגע." in spoken)
        assertEquals(listOf<CallStage?>(CallStage.CALLED, CallStage.ANSWERING), party.stageWhileSpeaking)
        assertNull(call)
        assertFalse(micState.isAnswering)
        assertFalse(micState.isUnderstanding)
        assertEquals(
            listOf(HOST_NAME, "מה אתה רוצה??", "תן לי משימה", "משימה: לשיר."),
            party.memory.conversation.map { it.text },
        )
    }

    @Test
    fun `called by name and nobody answers - טוב לא משנה, then asleep`() = runTest {
        start()
        val sent = answerRecordings()
        callByName()

        sound(mic, rms = 0.0, ms = CallTiming.START_WITHIN_MS.toInt())
        runCurrent() // 5 השניות נגמרות בדיוק עכשיו

        assertEquals(listOf("מה אתה רוצה??", "טוב, לא משנה."), spoken)
        assertEquals(listOf<CallStage?>(CallStage.CALLED, CallStage.ANSWERING), party.stageWhileSpeaking)
        assertNull(call)
        assertFalse(micState.isAnswering)
        assertTrue(sent.isEmpty())
        assertTrue(llm.seen.isEmpty()) // בלי תור של המוח
        assertEquals(listOf(HOST_NAME, "מה אתה רוצה??", "טוב, לא משנה."), party.memory.conversation.map { it.text })

        // ואחר כך כמו אחרי כל תור: ער עוד 6 שניות, ונרדם.
        advanceTimeBy(5_900)
        assertEquals(Phase.AWAKE, party.appStateManager.hostState.value.phase)
        advanceTimeBy(200)
        assertEquals(Phase.SLEEPING, party.appStateManager.hostState.value.phase)
        assertEquals(2, spoken.size)
    }

    @Test
    fun `text typed while he still says the line - one answer`() = runTest {
        start()
        val sent = answerRecordings()

        // "בזמן שהוא אומר את המשפט" — כאן הטקסט נכנס לתור עוד לפני שהמשפט נאמר. HostProcess מטפל בו אותו דבר:
        // הוא מחכה בתור עד שהמשפט נגמר.
        party.host.called(testScheduler.currentTime)
        party.host.hear("תן לי משימה")
        runCurrent()
        // הרבה אחרי 5 השניות ואחרי ההמתנה לתשובה — שום "טוב, לא משנה." לא מגיע באיחור.
        advanceTimeBy(CallTiming.START_WITHIN_MS + CallTiming.AFTER_UNDERSTANDING_MS + 1)

        assertEquals(listOf("מה אתה רוצה??", "משימה: לשיר."), spoken)
        assertEquals(listOf<CallStage?>(CallStage.CALLED, CallStage.ANSWERING), party.stageWhileSpeaking)
        assertTrue(sent.isEmpty())
        assertNull(call)
        // המיקרופון של התשובה לא נפתח בכלל: HostProcess לוקח את הקריאה לתשובה באותה ריצה שבה הגיעה ל-LISTENING,
        // ו-WakeWordProcess לא רואה LISTENING (ה-StateFlow מתמזג). המסלול השני — ההקשבה נפתחת, ואז הקריאה עוזבת
        // והמיקרופון נסגר — בבדיקה הבאה (text typed mid-listening).
        assertEquals(0, mic.starts)
        assertFalse(micState.isAnswering)
        assertEquals(1, llm.seen.size)
    }

    @Test
    fun `text typed mid-listening - the microphone closes, one answer`() = runTest {
        start()
        val sent = answerRecordings()
        // חדר רועש: גם כשהדיבור לא נגמר לפי הרעש, הטקסט סוגר את ההקשבה מיד.
        callByName(roomRms = 0.2, roomMs = CallTiming.NOISE_WINDOW_MS.toInt())

        // חלון ההד, ואחריו דיבור בבירור מעל הרעש — קטע אחד יותר ממה שצריך כדי שייחשב "התחילו".
        sound(mic, rms = 0.6, ms = (CallTiming.ANSWER_ECHO_MS + CallTiming.SPEECH_START_MS + 50).toInt())
        // וממשיך לדבר אחרי 5 השניות: ההקשבה עוד פתוחה, ואין "טוב, לא משנה." — ההתחלה נתפסה (בלעדיה, השעון
        // של 5 השניות היה סוגר את ההקשבה כאן).
        sound(mic, rms = 0.6, ms = CallTiming.START_WITHIN_MS.toInt())
        runCurrent()
        assertTrue(micState.isAnswering)
        assertEquals(listOf("מה אתה רוצה??"), spoken)
        val stops = mic.stops

        party.host.hear("תן לי משימה")
        runCurrent()
        assertEquals(stops + 1, mic.stops)
        assertFalse(micState.isAnswering)

        // האורח עוד מדבר — זה כבר לא הולך לשום מקום.
        sound(mic, rms = 0.6, ms = 1_000)
        advanceTimeBy(CallTiming.MAX_ANSWER_MS)

        assertTrue(sent.isEmpty())
        assertEquals(listOf("מה אתה רוצה??", "משימה: לשיר."), spoken)
        assertNull(call)
        assertEquals(1, llm.seen.size)
        assertEquals(
            listOf(HOST_NAME, "מה אתה רוצה??", "תן לי משימה", "משימה: לשיר."),
            party.memory.conversation.map { it.text },
        )
    }

    @Test
    fun `the button mid-listening - one recording, the answer, no filler`() = runTest {
        start()
        val sent = answerRecordings()
        val recordings = buttonRecordings()
        callByName()

        sound(mic, rms = 0.0, ms = 4_950) // שקט — עוד רגע "טוב, לא משנה"
        microphone.startListening() // ואז אורח לוחץ: אותה הקלטה, עכשיו של הכפתור
        sound(mic, rms = 0.3, ms = 1_000) // 5 השניות עוברות כשהכפתור מוחזק
        microphone.stopListening(keep = true)
        runCurrent()

        assertEquals(listOf("מה אתה רוצה??", "משימה: לשיר."), spoken)
        assertFalse("רגע." in spoken)
        // הקלטה אחת, של הכפתור — לא של ההקשבה. המכשיר: חתיכת החדר, וההקשבה שהכפתור לקח בלי לעצור.
        assertEquals(1, recordings.size)
        assertTrue(sent.isEmpty())
        assertEquals(2 to 2, mic.starts to mic.stops)
        assertNull(call)
        assertEquals(
            listOf(HOST_NAME, "מה אתה רוצה??", "תן לי משימה", "משימה: לשיר."),
            party.memory.conversation.map { it.text },
        )
    }

    @Test
    fun `the button pressed and released at once, not understood - what, I did not understand`() = runTest {
        said = null
        start()
        val sent = answerRecordings()
        callByName()

        // נלחץ ושוחרר מיד — אף תהליך לא רץ ביניהם.
        microphone.startListening()
        microphone.stopListening(keep = true)
        runCurrent()
        advanceTimeBy(CallTiming.START_WITHIN_MS + CallTiming.AFTER_UNDERSTANDING_MS + 1)

        assertEquals(listOf("מה אתה רוצה??", "מה? לא הבנתי."), spoken)
        assertFalse("טוב, לא משנה." in spoken)
        assertTrue(sent.isEmpty())
        assertNull(call)
        assertFalse(micState.isAnswering)
        assertTrue(llm.seen.isEmpty())
    }

    @Test
    fun `the answer recording not understood - טוב לא משנה, not what`() = runTest {
        said = null
        start()
        val sent = answerRecordings()
        callByName()

        sound(mic, rms = 0.3, ms = 1_000)
        sound(mic, rms = 0.0, ms = 1_000)
        runCurrent()

        // ההקלטה של ההקשבה נשלחה ולא הובנה: כאילו לא ענו — אף אחד לא לחץ כדי לדבר איתו.
        assertEquals(1, sent.size)
        assertEquals(listOf("מה אתה רוצה??", "טוב, לא משנה."), spoken)
        assertNull(call)
        assertTrue(llm.seen.isEmpty())
    }

    @Test
    fun `the room switch turned off mid-listening - the answer is spoken`() = runTest {
        start()
        val sent = answerRecordings()
        callByName()

        sound(mic, rms = 0.3, ms = 500)
        memory.setRoomListening(false) // זו שיחה ישירה איתו — לא הקשבה לחדר
        sound(mic, rms = 0.3, ms = 500)
        sound(mic, rms = 0.0, ms = 1_000)
        runCurrent()

        assertEquals(1, sent.size)
        assertEquals(listOf("מה אתה רוצה??", "משימה: לשיר."), spoken)
        assertNull(call)
        assertFalse(party.memory.clock.roomListening)
    }

    /** מציג את עצמו → נרשם ונשאל → מספר, בלי לגעת בכלום → הרקע נשמר בקובץ, ואין עוד שאלה. */
    @Test
    fun `someone new - registered, asked, and what he answers is his background`() = runTest {
        llm = ScriptedLlm { history ->
            val input = history.last()
            when {
                input !is AgentHistory.UserInput -> LlmResponse(textReply = if (memoryNow.players["רוני"]?.background.isNullOrEmpty()) "ספר לי עליך." else "צולל? רטוב.")
                "«אני רוני»" in input.text -> LlmResponse(functionCalls = listOf(FunctionCall("add_player", mapOf("name" to "רוני"))))
                else -> LlmResponse(functionCalls = listOf(FunctionCall("update_player", mapOf("name" to "רוני", "background" to "צולל"))))
            }
        }
        start()
        said = "אני רוני"
        callByName()
        sound(mic, rms = 0.3, ms = 1_000)
        sound(mic, rms = 0.0, ms = 1_000)
        runCurrent()

        assertEquals(listOf("מה אתה רוצה??", "ספר לי עליך."), spoken)
        assertEquals(CallStage.LISTENING, call?.stage)
        assertTrue(micState.isAnswering)

        said = "אני צולל"
        sound(mic, rms = 0.3, ms = 1_000)
        sound(mic, rms = 0.0, ms = CallTiming.QUESTION_SPEECH_END_MS.toInt() + 100)
        runCurrent()

        assertEquals("צולל? רטוב.", spoken.last())
        assertEquals("צולל", MemoryStorage(dir).load().players.getValue("רוני").background)
        assertNull(call)
        assertFalse(micState.isAnswering)
    }

    @Test
    fun `someone new who does not answer - he lets it go without a word`() = runTest {
        llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) LlmResponse(functionCalls = listOf(FunctionCall("add_player", mapOf("name" to "רוני"))))
            else LlmResponse(textReply = "ספר לי עליך.")
        }
        start()
        said = "אני רוני"
        callByName()
        sound(mic, rms = 0.3, ms = 1_000)
        sound(mic, rms = 0.0, ms = 1_000)
        runCurrent()

        sound(mic, rms = 0.0, ms = CallTiming.QUESTION_START_WITHIN_MS.toInt())
        runCurrent()

        assertEquals(listOf("מה אתה רוצה??", "ספר לי עליך."), spoken)
        assertEquals(setOf("רוני"), memoryNow.players.keys) // רשום, גם בלי רקע
        assertNull(call)
        advanceTimeBy(6_100)
        assertEquals(Phase.SLEEPING, party.appStateManager.hostState.value.phase)
    }
}

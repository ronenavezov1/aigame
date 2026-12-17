package com.aigame

import com.aiagent.lib.agent.AgentHistory
import com.aiagent.lib.llm.FunctionCall
import com.aiagent.lib.llm.LlmClient
import com.aiagent.lib.llm.LlmResponse
import com.aigame.objects.HostEvent
import com.aigame.orchestrator.Llms
import com.aigame.process.RoomProcess
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.RoomRepository
import com.aigame.repository.SpeechToTextRepository
import com.aigame.speech.SpeechToText
import com.aigame.state.AppStateManager
import com.aigame.state.Phase
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ההקשבה לחדר, על זמן מדומה: חתיכות של דקה מהמיקרופון (המזויף, מאחורי MicrophoneRepository האמיתי),
 * סינון, תמלול, וסבב של הסוכן המאזין כל 5 דקות.
 */
class RoomProcessTest {

    private val appStateManager = AppStateManager()
    private val mic = FakeMicrophone(next = { roomChunk(silentSeconds = 60) })
    private val microphone = MicrophoneRepository(appStateManager, InMemoryDataFiles(), mic)
    // השעון של הזיכרון (מתי נשמר רגע). בדיקה שצריכה — מחליפה לזמן המדומה.
    private var memoryClock: () -> Long = System::currentTimeMillis
    private val memory = MemoryRepository(appStateManager, InMemoryMemoryStore(), now = { memoryClock() })
    private val room = RoomRepository(appStateManager)
    private val host = HostRepository(appStateManager)
    private val stt = CountingStt("דנה נשבעה שהיא לא שותה יותר")
    private val heard get() = appStateManager.roomState.value.heard.map { it.text }

    private class CountingStt(private val text: String?) : SpeechToText {
        var calls = 0
        override val isConfigured = true

        override suspend fun transcribe(wav: ByteArray, hints: List<String>): String? {
            calls++
            return text
        }
    }

    /** סוכן מאזין שלא עושה כלום — בלי Claude אין טעם להקליט את החדר. */
    private val quiet = ScriptedLlm { LlmResponse(textReply = "אין חדש") }

    /** בכל סבב הסוכן מעיר את המארח: "כוסית". */
    private val waking = ScriptedLlm { history ->
        if (history.last() is AgentHistory.UserInput) LlmResponse(functionCalls = listOf(FunctionCall("wake_host", mapOf("what" to "כוסית", "why" to "קרה משהו"))))
        else LlmResponse(textReply = "סיימתי")
    }

    /** בכל סבב הסוכן מעיר את המארח: פנו אליו. */
    private val addressed = "דנה שאלה את בדיקון מה השעה"
    private fun addressing() = ScriptedLlm { history ->
        if (history.last() is AgentHistory.UserInput) LlmResponse(functionCalls = listOf(FunctionCall("wake_host", mapOf("what" to addressed, "why" to "פנו אליו"))))
        else LlmResponse(textReply = "סיימתי")
    }

    /** מה הסוכן קיבל בתחילת כל סבב, לפי הסדר. */
    private fun ScriptedLlm.passes() = seen.filter { it.size == 1 }.map { (it.single() as AgentHistory.UserInput).text }

    private fun TestScope.woken(): List<HostEvent> {
        val got = mutableListOf<HostEvent>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { appStateManager.events.hostEvents.collect { got += it } }
        return got
    }

    private fun TestScope.start(llm: LlmClient? = quiet) = RoomProcess(
        backgroundScope, appStateManager, microphone, SpeechToTextRepository(appStateManager, stt, hostName = "בדיקון"),
        room, memory, host, Llms(claude = llm), hostName = "בדיקון", now = { testScheduler.currentTime },
    ).also { it.start() }

    private val minute = 60_000L
    private val pass = 5 * minute

    @Test
    fun `a silent minute is not transcribed`() = runTest {
        start()

        advanceTimeBy(minute + 1)
        runCurrent()

        assertTrue(mic.stops >= 1)
        assertEquals(0, stt.calls)
    }

    @Test
    fun `a minute with speech is heard`() = runTest {
        mic.next = { roomChunk(silentSeconds = 59, voiceSeconds = 1.0) }
        start()

        advanceTimeBy(minute + 1)
        runCurrent()

        assertEquals(listOf("דנה נשבעה שהיא לא שותה יותר"), heard.take(1))
    }

    @Test
    fun `he does not record while he speaks`() = runTest {
        appStateManager.updateHost { it.copy(phase = Phase.SPEAKING) }
        start()
        runCurrent()
        assertEquals(0, mic.starts)

        host.speechFinished()
        runCurrent()

        assertEquals(1, mic.starts)
    }

    @Test
    fun `when he starts speaking the chunk stops at once`() = runTest {
        start()
        runCurrent()
        assertTrue(appStateManager.microphoneState.value.isRecordingRoom)

        appStateManager.updateHost { it.copy(phase = Phase.SPEAKING) }
        runCurrent()

        assertTrue(!appStateManager.microphoneState.value.isRecordingRoom)
        assertEquals(1, mic.stops)
    }

    @Test
    fun `a pass runs the agent on what was heard, and empties it`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }
        start(llm)
        room.addHeard("שלום כולם")

        advanceTimeBy(pass + 1)
        runCurrent()

        val input = (llm.seen.single().first() as AgentHistory.UserInput).text
        assertTrue("שלום כולם" in input, input)
        assertTrue(heard.isEmpty())
    }

    @Test
    fun `the agent knows the host's name`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }
        start(llm)
        room.addHeard("בדיקון, תן לי משימה")

        advanceTimeBy(pass + 1)
        runCurrent()

        val input = (llm.seen.single().first() as AgentHistory.UserInput).text
        assertTrue("המארח" in input && input.lines().any { "בדיקון" in it && "תן לי משימה" !in it }, input)
    }

    @Test
    fun `nothing heard - no pass`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }
        start(llm)

        advanceTimeBy(pass + 1)
        runCurrent()

        assertTrue(llm.seen.isEmpty())
    }

    @Test
    fun `switch off - nothing more leaves the device`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }
        start(llm)
        runCurrent()
        assertTrue(appStateManager.microphoneState.value.isRecordingRoom) // חתיכה באמצע
        room.addHeard("סוד")

        memory.setRoomListening(false)
        runCurrent()
        appStateManager.events.addRoomRecording(roomChunk(silentSeconds = 0, voiceSeconds = 5.0)) // חתיכה שמחכה בתור
        advanceTimeBy(pass + 1)
        runCurrent()

        assertTrue(!appStateManager.microphoneState.value.isRecordingRoom)
        assertEquals(1, mic.starts) // לא התחיל חתיכה חדשה
        assertEquals(0, stt.calls) // לא תמלל — לא החתיכה שנזרקה ולא זו שבתור
        assertTrue(heard.isEmpty()) // מה שנשמע ועוד לא עבר לסוכן — נזרק
        assertTrue(llm.seen.isEmpty()) // ואין סבב
    }

    @Test
    fun `no microphone - tries again after 30 seconds`() = runTest {
        mic.available = false
        start()
        runCurrent()
        assertEquals(1, mic.attempts)

        advanceTimeBy(29_000)
        runCurrent()
        assertEquals(1, mic.attempts)

        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(2, mic.attempts)
    }

    @Test
    fun `without Claude the room is not recorded`() = runTest {
        start(llm = null)

        advanceTimeBy(minute + 1)
        runCurrent()

        assertEquals(0, mic.attempts) // ואין גם תמלול: שום דבר לא יוצא מהמכשיר בשביל כלום
    }

    @Test
    fun `stopping the process mid-chunk closes the microphone`() = runTest {
        val process = start()
        runCurrent()
        assertTrue(appStateManager.microphoneState.value.isRecordingRoom)

        process.stop()
        runCurrent()

        assertTrue(!appStateManager.microphoneState.value.isRecordingRoom)
        assertEquals(1, mic.stops)
    }

    @Test
    fun `while he sleeps the room wakes him at once`() = runTest {
        val woken = woken()
        start(waking)
        room.addHeard("לחיים!")

        advanceTimeBy(pass + 1)
        runCurrent()

        assertEquals(listOf<HostEvent>(HostEvent.RoomNoticed("כוסית")), woken)
    }

    /** לא מחכים שהוא יתפנה: באמצע שיחה — לא מעירים, וגם לא כשהוא מתפנה. רק הסוכן, בסבב הבא, יכול לנסות שוב. */
    @Test
    fun `while someone talks with him the room does not wake him - not when he is free again either`() = runTest {
        val woken = woken()
        start(waking)
        appStateManager.updateHost { it.copy(phase = Phase.AWAKE) }
        room.addHeard("לחיים!")

        advanceTimeBy(pass + 1)
        runCurrent()
        appStateManager.updateHost { it.copy(phase = Phase.SLEEPING) }
        runCurrent()

        assertTrue(woken.isEmpty())
    }

    @Test
    fun `while someone holds the button the room does not wake him - not when he is free again either`() = runTest {
        val woken = woken()
        start(waking)
        runCurrent()
        microphone.startListening()
        room.addHeard("לחיים!")

        advanceTimeBy(pass + 1)
        runCurrent()
        microphone.stopListening(keep = false)
        runCurrent()

        assertTrue(woken.isEmpty())
    }

    @Test
    fun `switched off during the pass - he is not woken`() = runTest {
        val woken = woken()
        // המתג כבה בזמן שהסוכן חושב, ורק אז הוא מבקש להעיר.
        start(ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) {
                memory.setRoomListening(false)
                LlmResponse(functionCalls = listOf(FunctionCall("wake_host", mapOf("what" to "כוסית", "why" to "קרה משהו"))))
            } else LlmResponse(textReply = "סיימתי")
        })
        room.addHeard("לחיים!")

        advanceTimeBy(pass + 1)
        runCurrent()

        assertTrue(woken.isEmpty())
    }

    /** רגע לזכור כל 7 דקות, סבב כל 5: נשמר בסבב הראשון, לא בשני (5 דקות), ושוב בשלישי (10). */
    @Test
    fun `the room saves a moment at most once in the moments limit`() = runTest {
        memoryClock = { testScheduler.currentTime }
        memory.setRoomMomentMinutes(7)
        start(ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) LlmResponse(functionCalls = listOf(FunctionCall("save_moment", mapOf("what" to "כוסית"))))
            else LlmResponse(textReply = "סיימתי")
        })

        room.addHeard("לחיים!")
        advanceTimeBy(pass + 1)
        runCurrent()
        repeat(2) {
            room.addHeard("לחיים!")
            advanceTimeBy(pass)
            runCurrent()
        }

        assertEquals(listOf(pass, 3 * pass), appStateManager.hostMemoryState.value.moments.map { it.at })
    }

    @Test
    fun `the host is woken from the room at most once in the cooldown`() = runTest {
        val woken = woken()
        val llm = waking
        start(llm)

        room.addHeard("לחיים!")
        advanceTimeBy(pass + 1)
        runCurrent()
        room.addHeard("לחיים שוב!")
        advanceTimeBy(pass)
        runCurrent()

        assertEquals(2, llm.seen.count { it.first() is AgentHistory.UserInput && it.size == 1 }) // שני סבבים
        assertEquals(listOf<HostEvent>(HostEvent.RoomNoticed("כוסית")), woken)
    }

    /** פנו אליו כשהוא היה עסוק: לא מעירים באמצע — אבל הסבב הבא רואה את זה, גם בלי שום דבר חדש, ומנסה שוב. */
    @Test
    fun `a wake refused while he was busy is tried again in the next pass`() = runTest {
        val woken = woken()
        val llm = addressing()
        start(llm)
        appStateManager.updateHost { it.copy(phase = Phase.AWAKE) }
        room.addHeard("בדיקון, מה השעה?")

        advanceTimeBy(pass + 1)
        runCurrent()
        assertTrue(woken.isEmpty())

        appStateManager.updateHost { it.copy(phase = Phase.SLEEPING) }
        advanceTimeBy(pass) // לא נשמע כלום חדש
        runCurrent()

        val passes = llm.passes()
        assertEquals(2, passes.size)
        assertTrue(addressed in passes[1], passes[1])
        assertEquals(listOf<HostEvent>(HostEvent.RoomNoticed(addressed)), woken)
    }

    @Test
    fun `a missed wake is forgotten when the switch goes off`() = runTest {
        val woken = woken()
        val llm = addressing()
        start(llm)
        appStateManager.updateHost { it.copy(phase = Phase.AWAKE) }
        room.addHeard("בדיקון, מה השעה?")
        advanceTimeBy(pass + 1)
        runCurrent()

        appStateManager.updateHost { it.copy(phase = Phase.SLEEPING) }
        memory.setRoomListening(false)
        runCurrent()
        memory.setRoomListening(true)
        runCurrent()
        advanceTimeBy(pass)
        runCurrent()

        assertEquals(1, llm.passes().size)
        assertTrue(woken.isEmpty())
    }

    /** הסבב הבא רואה את מה שהוחמץ פעם אחת. הסוכן החליט לא לנסות שוב — זה נשכח. */
    @Test
    fun `a missed wake is offered once`() = runTest {
        var passNo = 0
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput && ++passNo == 1) {
                LlmResponse(functionCalls = listOf(FunctionCall("wake_host", mapOf("what" to addressed, "why" to "פנו אליו"))))
            } else LlmResponse(textReply = "אין חדש")
        }
        start(llm)
        appStateManager.updateHost { it.copy(phase = Phase.AWAKE) }
        room.addHeard("בדיקון, מה השעה?")

        advanceTimeBy(pass + 1)
        runCurrent()
        repeat(2) { // לא נשמע כלום חדש
            advanceTimeBy(pass)
            runCurrent()
        }

        assertEquals(2, llm.passes().size) // הסבב שבו הוחמץ, והסבב שראה אותו — ולא עוד
    }

    /** נדחה כי היה עסוק, ובאותו סבב התפנה והוער: מה שהוחמץ כבר נאמר לו — לא מעירים אותו שוב בסבב הבא. */
    @Test
    fun `a missed wake that succeeds later in the same pass is not tried again`() = runTest {
        val woken = woken()
        var call = 0
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput && call > 0) return@ScriptedLlm LlmResponse(textReply = "אין חדש")
            when (++call) {
                1 -> LlmResponse(functionCalls = listOf(FunctionCall("wake_host", mapOf("what" to addressed, "why" to "פנו אליו"))))
                2 -> { // נדחה — ובינתיים השיחה נגמרה, והוא חזר לישון
                    appStateManager.updateHost { it.copy(phase = Phase.SLEEPING) }
                    LlmResponse(functionCalls = listOf(FunctionCall("wake_host", mapOf("what" to addressed, "why" to "פנו אליו"))))
                }
                else -> LlmResponse(textReply = "סיימתי")
            }
        }
        start(llm)
        appStateManager.updateHost { it.copy(phase = Phase.AWAKE) }
        room.addHeard("בדיקון, מה השעה?")

        advanceTimeBy(pass + 1)
        runCurrent()
        advanceTimeBy(pass) // לא נשמע כלום חדש
        runCurrent()

        assertEquals(listOf<HostEvent>(HostEvent.RoomNoticed(addressed)), woken)
        assertEquals(1, llm.passes().size)
    }
}

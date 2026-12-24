package com.aigame

import com.aiagent.lib.agent.AgentHistory
import com.aiagent.lib.llm.FunctionCall
import com.aiagent.lib.llm.LlmClient
import com.aiagent.lib.llm.LlmResponse
import com.aigame.objects.CallTiming
import com.aigame.objects.ConversationLine
import com.aigame.objects.FillerExamples
import com.aigame.objects.HOST_NAME
import com.aigame.objects.HostEvent
import com.aigame.objects.Player
import com.aigame.repository.FillerRepository
import com.aigame.speech.NoTextToSpeech
import com.aigame.speech.SpeechStyle
import com.aigame.speech.TextToSpeech
import com.aigame.state.CallStage
import com.aigame.state.HostState
import com.aigame.state.Phase
import com.aigame.storage.DataFiles
import com.aigame.storage.FolderDataFiles
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * HostProcess עונה לקריאה בשם: המשפט המוכן, ורק אחריו מקשיב (LISTENING); התשובה — בלי משפט המתנה; "לא ענו" —
 * "טוב, לא משנה."; ובסוף הקריאה תמיד נסגרת. קריאה שאסור לענות עליה — נזרקת בשקט. המתג של ההקשבה לחדר פועל
 * (ברירת המחדל), אלא אם הבדיקה מכבה אותו.
 */
class HostProcessCallTest {

    private val dir = Files.createTempDirectory("host-call-test")
    private val parties = mutableListOf<TestParty>()

    @AfterTest
    fun close() = parties.forEach { it.close() }

    private fun TestScope.party(
        llm: LlmClient? = ScriptedLlm { LlmResponse(textReply = "תשובה.") },
        fillers: FillerRepository = FillerRepository(NoTextToSpeech, FolderDataFiles(dir), FillerExamples()),
    ) = TestParty(this, llm, dir, fillers).also { parties += it }

    /** "מקליט" את הטקסט עצמו. */
    private object TextTts : TextToSpeech {
        override suspend fun synthesize(text: String, style: SpeechStyle) = text.toByteArray()
    }

    /** משפט ההמתנה "רגע." מוקלט — כמו ב-HostProcessTest. */
    private suspend fun thinkingFillers() =
        FillerRepository(TextTts, FolderDataFiles(dir), FillerExamples(thinking = listOf("רגע."))).also { it.prepare() }

    private val TestParty.state: HostState get() = appStateManager.hostState.value

    /** קוראים לו עכשיו, והוא אומר את המשפט ומקשיב. מחזיר את at של הקריאה. */
    private fun TestScope.callAndListen(party: TestParty): Long {
        val at = testScheduler.currentTime
        party.host.called(at)
        runCurrent()
        assertEquals(CallStage.LISTENING, party.state.call?.stage, "הקריאה הייתה צריכה להגיע להקשבה")
        return at
    }

    @Test
    fun `called while asleep - he wakes, says the called line, and listens after it`() = runTest {
        val party = party()
        assertEquals(Phase.SLEEPING, party.state.phase)

        party.host.called(testScheduler.currentTime)
        advanceUntilIdle()

        assertEquals(listOf("מה אתה רוצה??"), party.spoken.map { it.first })
        assertEquals(CallStage.LISTENING, party.state.call?.stage)
        assertEquals(Phase.AWAKE, party.state.phase)
        assertEquals(
            listOf(ConversationLine.USER to HOST_NAME, ConversationLine.AGENT to "מה אתה רוצה??"),
            party.memory.conversation.map { it.who to it.text },
        )
    }

    @Test
    fun `called while awake - the awake line`() = runTest {
        val party = party()
        party.host.awake()
        runCurrent()

        party.host.called(testScheduler.currentTime)
        advanceUntilIdle()

        assertEquals(listOf("מה?"), party.spoken.map { it.first })
        assertEquals(CallStage.LISTENING, party.state.call?.stage)
        assertEquals(ConversationLine.AGENT to "מה?", party.memory.conversation.last().let { it.who to it.text })
    }

    @Test
    fun `the call listens only after he finished the line`() = runTest {
        val party = party()

        callAndListen(party)

        // בזמן שאמר את המשפט הקריאה עוד הייתה ב-CALLED: המיקרופון לא נפתח על הקול שלו.
        assertEquals(listOf<CallStage?>(CallStage.CALLED), party.stageWhileSpeaking)
    }

    @Test
    fun `the answer - no filler, and the call ends after he answered`() = runTest {
        lateinit var party: TestParty
        val stagesWhileThinking = mutableListOf<CallStage?>()
        val llm = ScriptedLlm {
            stagesWhileThinking += party.state.call?.stage
            LlmResponse(textReply = "משימה: לשיר.")
        }
        party = party(llm, thinkingFillers())
        callAndListen(party)

        party.host.heardAnswer("תן לי משימה", null)
        advanceUntilIdle()

        assertEquals(listOf("מה אתה רוצה??", "משימה: לשיר."), party.spoken.map { it.first })
        assertTrue(stagesWhileThinking.isNotEmpty() && stagesWhileThinking.all { it == CallStage.ANSWERING }, "$stagesWhileThinking")
        assertEquals(listOf<CallStage?>(CallStage.CALLED, CallStage.ANSWERING), party.stageWhileSpeaking)
        assertNull(party.state.call)
        assertEquals(
            listOf(HOST_NAME, "מה אתה רוצה??", "תן לי משימה", "משימה: לשיר."),
            party.memory.conversation.map { it.text },
        )
    }

    @Test
    fun `text typed while he still says the line - it is the answer, without a filler`() = runTest {
        val party = party(fillers = thinkingFillers())

        party.host.called(testScheduler.currentTime)
        party.host.hear("תן לי משימה") // מחכה בתור עד שהוא מסיים את המשפט
        advanceUntilIdle()

        assertEquals(listOf("מה אתה רוצה??", "תשובה."), party.spoken.map { it.first })
        assertEquals(listOf<CallStage?>(CallStage.CALLED, CallStage.ANSWERING), party.stageWhileSpeaking)
        assertNull(party.state.call)
    }

    @Test
    fun `text in the queue when nobody answered won the race - it is the answer, and nothing else is said`() = runTest {
        // משפט ההמתנה מוקלט — אחרת "בלי משפט המתנה" לא היה בודק כלום.
        val party = party(fillers = thinkingFillers())
        val at = callAndListen(party)

        // הטקסט מהפאנל מחכה בתור, ולפני ש-HostProcess מגיע אליו — האוזניים החליטו "לא ענו": ANSWERING, ו-NobodyAnswered אחריו.
        party.host.hear("תן לי משימה")
        party.host.nobodyAnswered(at)
        runCurrent()

        assertEquals(listOf("מה אתה רוצה??", "תשובה."), party.spoken.map { it.first })
        assertNull(party.state.call)
    }

    @Test
    fun `a button press outside a call still gets a filler`() = runTest {
        val party = party(fillers = thinkingFillers())

        party.host.hear("היי")
        advanceUntilIdle()

        assertEquals(listOf("רגע.", "תשובה."), party.spoken.map { it.first })
    }

    @Test
    fun `nobody answered - the nobody line, in the conversation, then awake 6 seconds and asleep`() = runTest {
        val llm = ScriptedLlm { error("לא אמור להיקרא") }
        val party = party(llm)
        val at = callAndListen(party)

        party.host.nobodyAnswered(at)
        runCurrent()

        assertEquals(listOf("מה אתה רוצה??", "טוב, לא משנה."), party.spoken.map { it.first })
        assertEquals(listOf<CallStage?>(CallStage.CALLED, CallStage.ANSWERING), party.stageWhileSpeaking)
        assertEquals(
            listOf(
                ConversationLine.USER to HOST_NAME,
                ConversationLine.AGENT to "מה אתה רוצה??",
                ConversationLine.AGENT to "טוב, לא משנה.",
            ),
            party.memory.conversation.map { it.who to it.text },
        )
        assertNull(party.state.call)
        assertTrue(llm.seen.isEmpty())

        // ואחר כך כמו אחרי כל תור: ער עוד 6 שניות, ונרדם.
        advanceTimeBy(5_900)
        assertEquals(Phase.AWAKE, party.state.phase)
        advanceTimeBy(200)
        assertEquals(Phase.SLEEPING, party.state.phase)
    }

    @Test
    fun `not understood from the button during a call - what, I did not understand`() = runTest {
        val party = party()
        callAndListen(party)

        party.appStateManager.events.addHostEvent(HostEvent.Misheard)
        advanceUntilIdle()

        assertEquals(listOf("מה אתה רוצה??", "מה? לא הבנתי."), party.spoken.map { it.first })
        assertEquals(listOf<CallStage?>(CallStage.CALLED, CallStage.ANSWERING), party.stageWhileSpeaking)
        assertNull(party.state.call)
    }

    @Test
    fun `a call heard before he finished speaking - dropped, nothing said, the call cleared`() = runTest {
        val party = party()
        party.host.hear("היי")
        advanceUntilIdle()
        val spokeUntil = party.state.spokeUntil!!

        // השם "נשמע" חצי שנייה אחרי שסיים — בתוך חלון ההד: הקול שלו, או קריאה שחיכתה בתור.
        party.host.called(spokeUntil + 500)
        advanceUntilIdle()

        assertEquals(listOf("תשובה."), party.spoken.map { it.first })
        assertNull(party.state.call)
        assertEquals(Phase.SLEEPING, party.state.phase)

        // אותה קריאה אחרי החלון — כן נענית: הזריקה הייתה בגלל ההד.
        party.host.called(spokeUntil + CallTiming.NAME_ECHO_MS)
        advanceUntilIdle()
        assertEquals("מה אתה רוצה??", party.spoken.last().first)
    }

    @Test
    fun `a call with the room switch off - dropped`() = runTest {
        val party = party()
        party.appStateManager.updateHostMemory { it.copy(clock = it.clock.copy(roomListening = false)) }

        party.host.called(testScheduler.currentTime)
        advanceUntilIdle()

        assertTrue(party.spoken.isEmpty(), "${party.spoken}")
        assertNull(party.state.call)
        assertEquals(Phase.SLEEPING, party.state.phase)
        assertTrue(party.memory.conversation.isEmpty())

        // המתג חזר — הקריאה הבאה נענית.
        party.appStateManager.updateHostMemory { it.copy(clock = it.clock.copy(roomListening = true)) }
        party.host.called(testScheduler.currentTime)
        runCurrent()
        assertEquals(listOf("מה אתה רוצה??"), party.spoken.map { it.first })
    }

    @Test
    fun `a call while the button is held - dropped`() = runTest {
        val party = party()
        party.appStateManager.updateMicrophone { it.copy(isListening = true) }
        runCurrent()

        party.host.called(testScheduler.currentTime)
        advanceUntilIdle()

        assertTrue(party.spoken.isEmpty(), "${party.spoken}")
        assertNull(party.state.call)

        // שחררו בלי להקליט כלום — הקריאה הבאה נענית.
        party.appStateManager.updateMicrophone { it.copy(isListening = false) }
        party.host.called(testScheduler.currentTime)
        runCurrent()
        assertEquals(1, party.spoken.size, "${party.spoken}")
        assertEquals(CallStage.LISTENING, party.state.call?.stage)
    }

    @Test
    fun `a call while a recording is understood or a voice is enrolled - dropped`() = runTest {
        val party = party()

        party.appStateManager.updateMicrophone { it.copy(isUnderstanding = true) }
        party.host.called(testScheduler.currentTime)
        advanceUntilIdle()
        party.appStateManager.updateMicrophone { it.copy(isUnderstanding = false) }

        party.appStateManager.updateVoiceprint { it.copy(enrolling = "רוני") }
        party.host.called(testScheduler.currentTime)
        advanceUntilIdle()

        assertTrue(party.spoken.isEmpty(), "${party.spoken}")
        assertNull(party.state.call)

        // האיתחול נגמר — הקריאה הבאה נענית.
        party.appStateManager.updateVoiceprint { it.copy(enrolling = null) }
        party.host.called(testScheduler.currentTime)
        runCurrent()
        assertEquals(1, party.spoken.size, "${party.spoken}")
    }

    @Test
    fun `a wake-up or a room wake during a call - dropped`() = runTest {
        val llm = ScriptedLlm { error("לא אמור להיקרא") }
        val party = party(llm)
        // שחקן נוכח — אחרת ההתעוררות הייתה נזרקת בכל מקרה.
        party.appStateManager.updateHostMemory { it.copy(players = mapOf("רוני" to Player("רוני"))) }
        callAndListen(party)

        party.host.wakeNow()
        party.host.roomNoticed("כוסית")
        advanceUntilIdle()

        assertTrue(llm.seen.isEmpty())
        assertEquals(listOf("מה אתה רוצה??"), party.spoken.map { it.first })
        assertEquals(0, party.memory.clock.wakeCount)
        // הקריאה לא נגעה — היא עדיין מקשיבה.
        assertEquals(CallStage.LISTENING, party.state.call?.stage)
    }

    /** קבצים בזיכרון שהקריאה הראשונה מהם נכשלת — כמו קובץ פגום. */
    private class FailingOnce : DataFiles {
        private val files = InMemoryDataFiles()
        private var failed = false

        override fun exists(name: String) = files.exists(name)

        override fun read(name: String): ByteArray? {
            if (!failed) {
                failed = true
                throw IOException("קובץ פגום: $name")
            }
            return files.read(name)
        }

        override fun write(name: String, bytes: ByteArray) = files.write(name, bytes)
    }

    @Test
    fun `the Called handling throws - the call is cleared, and the next call works`() = runTest {
        val fillers = FillerRepository(TextTts, FailingOnce(), FillerExamples(called = listOf("מה אתה רוצה??"))).also { it.prepare() }
        val party = party(fillers = fillers)

        party.host.called(testScheduler.currentTime)
        advanceUntilIdle()

        assertNull(party.state.call)
        assertTrue(party.spoken.isEmpty(), "${party.spoken}")

        party.host.called(testScheduler.currentTime)
        runCurrent()

        assertEquals(1, party.spoken.size, "${party.spoken}")
        assertEquals(CallStage.LISTENING, party.state.call?.stage)
    }

    @Test
    fun `during a call he does not fall asleep`() = runTest {
        val party = party()
        val at = callAndListen(party)

        advanceTimeBy(30_000)
        assertEquals(Phase.AWAKE, party.state.phase)

        party.host.callEnded(at)
        runCurrent()
        advanceTimeBy(5_900)
        assertEquals(Phase.AWAKE, party.state.phase)
        advanceTimeBy(200)
        assertEquals(Phase.SLEEPING, party.state.phase)
    }

    @Test
    fun `while the answer microphone is still open he does not fall asleep`() = runTest {
        val party = party()
        val at = callAndListen(party)

        // הקריאה נסגרה, אבל ההקשבה עוד מקליטה — עוד מדברים איתו.
        party.appStateManager.updateMicrophone { it.copy(isAnswering = true) }
        party.host.callEnded(at)
        advanceTimeBy(30_000)
        assertEquals(Phase.AWAKE, party.state.phase)

        party.appStateManager.updateMicrophone { it.copy(isAnswering = false) }
        runCurrent()
        advanceTimeBy(5_900)
        assertEquals(Phase.AWAKE, party.state.phase)
        advanceTimeBy(200)
        assertEquals(Phase.SLEEPING, party.state.phase)
    }

    // ============================================================
    //  הוא שאל שאלה
    // ============================================================

    /** בקלט "[question]" הוא שואל ומחכה לתשובה; בכל קלט אחר — רק עונה. זוכר את הקלטים. */
    private fun asksOn(question: String) = ScriptedLlm { history ->
        val input = history.last()
        when {
            input !is AgentHistory.UserInput -> LlmResponse(textReply = "ספר לי עליך.")
            "«$question»" in input.text -> LlmResponse(functionCalls = listOf(FunctionCall("wait_for_answer", emptyMap())))
            else -> LlmResponse(textReply = "אחלה.")
        }
    }

    @Test
    fun `he asked - listens right after he finished asking, and the answer comes back as one, without a filler`() = runTest {
        val llm = asksOn("אני רוני")
        val party = party(llm, thinkingFillers())

        party.host.hear("אני רוני")
        advanceUntilIdle()

        assertEquals(listOf("רגע.", "ספר לי עליך."), party.spoken.map { it.first })
        // לא מקשיב כשהוא עוד מדבר — אבל המיקרופון כבר שמור לתשובה (CALLED), שהחדר לא יתפוס אותו כשיסיים.
        assertEquals(listOf<CallStage?>(null, CallStage.CALLED), party.stageWhileSpeaking)
        assertEquals(CallStage.LISTENING to true, party.state.call?.let { it.stage to it.question })
        assertEquals(Phase.AWAKE, party.state.phase)

        party.host.heardAnswer("אני צולל", null)
        advanceUntilIdle()

        assertEquals("אחלה.", party.spoken.last().first)
        assertEquals(3, party.spoken.size)
        assertTrue("שאלת שאלה" in (llm.seen.last().last() as AgentHistory.UserInput).text)
        assertNull(party.state.call)
        assertEquals(Phase.SLEEPING, party.state.phase)
    }

    /** הוקלדו שתי הודעות ברצף: השנייה חיכתה בתור עוד לפני שהוא שאל, אז היא לא התשובה — עונים עליה כרגיל. */
    @Test
    fun `text that was already waiting when he asked is not the answer`() = runTest {
        val llm = asksOn("אני רוני")
        val party = party(llm, thinkingFillers())

        party.host.hear("אני רוני")
        party.host.hear("תן לי משימה")
        advanceUntilIdle()

        val second = (llm.seen.last().last() as AgentHistory.UserInput).text
        assertTrue("«תן לי משימה»" in second, second)
        assertTrue("שאלת שאלה" !in second && "לחץ על הכפתור" in second, second)
        assertEquals(listOf("רגע.", "ספר לי עליך.", "רגע.", "אחלה."), party.spoken.map { it.first })
        assertNull(party.state.call)
        assertEquals(Phase.SLEEPING, party.state.phase)
    }

    @Test
    fun `nobody answered his question - he says nothing, notes it, and falls asleep`() = runTest {
        val party = party(asksOn("אני רוני"))
        party.host.hear("אני רוני")
        advanceUntilIdle()

        party.host.heardAnswer(null, null)
        advanceUntilIdle()

        assertEquals(listOf("ספר לי עליך."), party.spoken.map { it.first })
        assertEquals(ConversationLine.AGENT, party.memory.conversation.last().who)
        assertTrue("לא ענו לי" in party.memory.conversation.last().text)
        assertNull(party.state.call)
        assertEquals(Phase.SLEEPING, party.state.phase)
    }

    @Test
    fun `he asks while answering a call - listens again`() = runTest {
        val party = party(asksOn("אני רוני"))
        val at = callAndListen(party)

        party.host.heardAnswer("אני רוני", null)
        advanceUntilIdle()

        val question = checkNotNull(party.state.call)
        assertTrue(question.at > at && question.stage == CallStage.LISTENING && question.question, "$question")
    }

    /** ההקשבה תפסה דיבור בחדר, ולא תשובה — הוא לא מתפרץ לשיחה של אחרים. */
    @Test
    fun `room chatter instead of an answer - he says nothing, the chatter is not kept, and he falls asleep`() = runTest {
        val asks = asksOn("אני רוני")
        val llm = ScriptedLlm { history ->
            val input = history.last()
            if (input is AgentHistory.UserInput && "הפותחן" in input.text.substringAfterLast("עכשיו:")) {
                LlmResponse(functionCalls = listOf(FunctionCall("stay_silent", emptyMap())))
            } else {
                asks.answer(history)
            }
        }
        val party = party(llm)
        party.host.hear("אני רוני")
        advanceUntilIdle()

        party.host.heardAnswer("מישהו ראה את הפותחן?", null)
        advanceUntilIdle()

        assertEquals(listOf("ספר לי עליך."), party.spoken.map { it.first })
        assertTrue("לא ענו לי" in party.memory.conversation.last().text)
        assertTrue(party.memory.conversation.none { "הפותחן" in it.text })
        assertNull(party.state.call)
        assertEquals(Phase.SLEEPING, party.state.phase)
    }

    /** המתג כבה בזמן שהוא שואל — המיקרופון לא נפתח, והקריאה לא נתקעת. */
    @Test
    fun `the room switch turned off while he asks - no listening`() = runTest {
        lateinit var party: TestParty
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) LlmResponse(functionCalls = listOf(FunctionCall("wait_for_answer", emptyMap())))
            else LlmResponse(textReply = "ספר לי עליך.")
        }
        party = party(llm)
        backgroundScope.launch {
            party.appStateManager.hostState.first { it.call?.question == true }
            party.appStateManager.updateHostMemory { it.copy(clock = it.clock.copy(roomListening = false)) }
        }
        party.host.hear("אני רוני")
        advanceUntilIdle()

        assertEquals(1, party.spoken.size)
        assertNull(party.state.call)
        assertEquals(Phase.SLEEPING, party.state.phase)
    }

    /** המתג כבוי, אין גלאי או אין זיהוי דיבור — אין מי שיקשיב. הוא רק שואל, ועונים לו עם הכפתור. */
    @Test
    fun `he asked, but there is nothing to listen with - no listening`() = runTest {
        fun TestScope.asks(off: (TestParty) -> Unit) {
            val party = party(asksOn("אני רוני"))
            off(party)
            party.host.hear("אני רוני")
            advanceUntilIdle()
            assertEquals(listOf("ספר לי עליך."), party.spoken.map { it.first })
            assertNull(party.state.call)
        }
        asks { p -> p.appStateManager.updateHostMemory { it.copy(clock = it.clock.copy(roomListening = false)) } }
        asks { p -> p.appStateManager.updateEnvironment { it.copy(isWakeWordConfigured = false) } }
        asks { p -> p.appStateManager.updateEnvironment { it.copy(isSpeechRecognitionConfigured = false) } }
    }
}

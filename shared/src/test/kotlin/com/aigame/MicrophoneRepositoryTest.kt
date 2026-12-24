package com.aigame

import com.aigame.repository.AnswerEnd
import com.aigame.repository.AnswerStart
import com.aigame.repository.MicrophoneRepository
import com.aigame.state.AppStateManager
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * המיקרופון, ומי מקליט: הכפתור, החדר, או ההקשבה לתשובה. הכפתור גובר — חתיכה של החדר נקטעת, ועדיין מגיעה
 * לחדר; הקשבה שהכפתור לקח — אותה הקלטה, של הכפתור. ההקשבה קוטעת חתיכה של החדר, כמו הכפתור.
 * את העיבוד של ההקלטות עושים RecordingProcess (הכפתור וההקשבה) ו-RoomProcess (החדר).
 */
class MicrophoneRepositoryTest {

    private val appStateManager = AppStateManager()
    private val mic = FakeMicrophone()
    private val microphone = MicrophoneRepository(appStateManager, InMemoryDataFiles(), mic)
    private val state get() = appStateManager.microphoneState.value

    private fun <T> TestScope.collected(flow: SharedFlow<T>): List<T> {
        val got = mutableListOf<T>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { got += it } }
        return got
    }

    private fun TestScope.collectedAudio() = collected(appStateManager.events.micAudio)

    @Test
    fun `the button records through the repository - and the recording goes on`() = runTest {
        val sent = collected(appStateManager.events.recordings)
        mic.next = { byteArrayOf(1, 2, 3) }

        microphone.startListening()
        microphone.startListening() // מקש מוחזק — נקרא שוב ושוב
        assertEquals(1, mic.starts)
        assertTrue(state.isListening)

        microphone.stopListening(keep = true)
        runCurrent()

        assertEquals(listOf(listOf<Byte>(1, 2, 3)), sent.map { it.toList() })
        assertFalse(state.isListening)
        assertTrue(state.isUnderstanding)
    }

    @Test
    fun `a press too short for a sentence - nothing is sent`() = runTest {
        val sent = collected(appStateManager.events.recordings)
        mic.next = { null }

        microphone.startListening()
        microphone.stopListening(keep = true)
        runCurrent()

        assertTrue(sent.isEmpty())
        assertFalse(state.isUnderstanding)
    }

    @Test
    fun `cancel throws the recording away`() = runTest {
        val sent = collected(appStateManager.events.recordings)

        microphone.startListening()
        microphone.stopListening(keep = false)
        runCurrent()

        assertTrue(sent.isEmpty())
        assertEquals(1, mic.stops)
        assertFalse(state.isUnderstanding)
    }

    @Test
    fun `no microphone - says so`() {
        mic.available = false

        microphone.startListening()

        assertFalse(appStateManager.environmentState.value.isMicrophoneAvailable)
        assertFalse(state.isListening)
    }

    @Test
    fun `a room chunk goes to the room when it ends`() = runTest {
        val chunks = collected(appStateManager.events.roomRecordings)
        mic.next = { byteArrayOf(7) }

        assertTrue(microphone.startRoomChunk())
        assertTrue(state.isRecordingRoom)
        microphone.endRoomChunk()
        runCurrent()

        assertEquals(listOf(listOf<Byte>(7)), chunks.map { it.toList() })
        assertFalse(state.isRecordingRoom)
    }

    @Test
    fun `the button cuts a room chunk - and the chunk still reaches the room`() = runTest {
        val chunks = collected(appStateManager.events.roomRecordings)
        mic.next = { byteArrayOf(9) }

        assertTrue(microphone.startRoomChunk())
        microphone.startListening()
        runCurrent()

        assertEquals(listOf(listOf<Byte>(9)), chunks.map { it.toList() })
        assertFalse(state.isRecordingRoom)
        assertTrue(state.isListening)
        assertEquals(2, mic.starts)
    }

    @Test
    fun `the room cannot start while the button records`() {
        microphone.startListening()

        assertFalse(microphone.startRoomChunk())
        assertEquals(1, mic.starts)
    }

    @Test
    fun `the level shows while the button records - not for the room`() {
        microphone.startListening()
        mic.level(0.5f)
        assertEquals(0.5f, state.level)

        microphone.stopListening(keep = true)
        assertEquals(0f, state.level)

        microphone.startRoomChunk()
        mic.level(0.7f)
        assertEquals(0f, state.level)
    }

    @Test
    fun `the level is computed from the audio`() {
        microphone.startListening()
        mic.audio(pcmOf(rms = 0.125))
        assertEquals(0.5f, state.level)
    }

    @Test
    fun `room pieces go out with when they were recorded and a number per chunk`() = runTest {
        val pieces = collectedAudio()
        var clock = 1_000L
        val microphone = MicrophoneRepository(appStateManager, InMemoryDataFiles(), mic, now = { clock })

        microphone.startRoomChunk(); mic.audio(pcmOf(0.1)); microphone.endRoomChunk()
        clock = 2_000L
        microphone.startRoomChunk(); mic.audio(pcmOf(0.1))
        runCurrent()

        assertEquals(listOf(1_000L, 2_000L), pieces.map { it.at })
        assertEquals(2, pieces.map { it.take }.distinct().size)
        assertTrue(pieces.none { it.forAnswer })
    }

    @Test
    fun `no pieces go out while the button records`() = runTest {
        val pieces = collectedAudio()
        microphone.startListening(); mic.audio(pcmOf(0.1)); runCurrent()
        assertTrue(pieces.isEmpty())
    }

    @Test
    fun `a discarded room chunk goes nowhere`() = runTest {
        val chunks = collected(appStateManager.events.roomRecordings)

        microphone.startRoomChunk()
        microphone.discardRoomChunk()
        runCurrent()

        assertTrue(chunks.isEmpty())
        assertFalse(state.isRecordingRoom)
        assertEquals(1, mic.stops)
    }

    @Test
    fun `listening for an answer - pieces for the answer, and the recording goes to answerRecordings`() = runTest {
        val pieces = collectedAudio()
        val answers = collected(appStateManager.events.answerRecordings)
        val sent = collected(appStateManager.events.recordings)
        mic.next = { byteArrayOf(4, 5) }

        assertIs<AnswerStart.Opened>(microphone.startAnswer())
        mic.audio(pcmOf(0.1))
        runCurrent()
        assertEquals(1, pieces.size)
        assertTrue(pieces.single().forAnswer)
        assertTrue(state.isAnswering)

        assertEquals(AnswerEnd.SENT, microphone.endAnswer(keep = true))
        runCurrent()

        assertEquals(listOf(listOf<Byte>(4, 5)), answers.map { it.toList() })
        assertTrue(sent.isEmpty())
        assertFalse(state.isAnswering)
        assertTrue(state.isUnderstanding)
    }

    @Test
    fun `the button takes over the answer - the same recording, sent as the button's`() = runTest {
        val answers = collected(appStateManager.events.answerRecordings)
        val sent = collected(appStateManager.events.recordings)
        mic.next = { byteArrayOf(6) }

        microphone.startAnswer()
        microphone.startListening()
        assertEquals(1, mic.starts)
        assertEquals(0, mic.stops)
        assertTrue(state.isListening)
        assertFalse(state.isAnswering)

        assertEquals(AnswerEnd.NOT_MINE, microphone.endAnswer(keep = true))
        assertTrue(state.isListening) // ההקשבה לא סגרה את מה שכבר של הכפתור
        microphone.stopListening(keep = true)
        runCurrent()

        assertEquals(listOf(listOf<Byte>(6)), sent.map { it.toList() })
        assertTrue(answers.isEmpty())
    }

    @Test
    fun `voice enrollment takes over the answer - a fresh recording`() {
        appStateManager.updateVoiceprint { it.copy(enrolling = "דנה") }

        microphone.startAnswer()
        microphone.startListening()

        assertEquals(1, mic.stops)
        assertEquals(2, mic.starts)
        assertTrue(state.isListening)
        assertFalse(state.isAnswering)
    }

    @Test
    fun `the button held - Button, nothing opened`() {
        microphone.startListening()

        assertEquals(AnswerStart.Button, microphone.startAnswer())
        assertEquals(1, mic.starts)
        assertTrue(state.isListening)
        assertFalse(state.isAnswering)
    }

    @Test
    fun `answering cuts a room chunk - and the chunk still goes to the room`() = runTest {
        val chunks = collected(appStateManager.events.roomRecordings)
        mic.next = { byteArrayOf(8) }

        assertTrue(microphone.startRoomChunk())
        assertIs<AnswerStart.Opened>(microphone.startAnswer())
        runCurrent()

        assertEquals(listOf(listOf<Byte>(8)), chunks.map { it.toList() })
        assertFalse(state.isRecordingRoom)
        assertTrue(state.isAnswering)
        assertEquals(2, mic.starts)
    }

    @Test
    fun `no microphone - NoMic`() {
        mic.available = false

        assertEquals(AnswerStart.NoMic, microphone.startAnswer())

        assertFalse(state.isAnswering)
        assertFalse(appStateManager.environmentState.value.isMicrophoneAvailable)
        assertEquals(AnswerEnd.NOT_MINE, microphone.endAnswer(keep = true)) // לא נשאר בעלים
    }

    @Test
    fun `ending without keeping, or too short - NOTHING`() = runTest {
        val answers = collected(appStateManager.events.answerRecordings)

        microphone.startAnswer()
        assertEquals(AnswerEnd.NOTHING, microphone.endAnswer(keep = false))
        microphone.startAnswer()
        mic.next = { null }
        assertEquals(AnswerEnd.NOTHING, microphone.endAnswer(keep = true))
        runCurrent()

        assertTrue(answers.isEmpty())
        assertFalse(state.isUnderstanding)
        assertFalse(state.isAnswering)
        assertEquals(2, mic.stops)
    }

    @Test
    fun `an answer that sends nothing does not hide a button recording still being understood`() {
        microphone.startListening()
        microphone.stopListening(keep = true)
        assertTrue(state.isUnderstanding) // ההקלטה של הכפתור עוד הופכת לטקסט

        microphone.startAnswer()
        assertEquals(AnswerEnd.NOTHING, microphone.endAnswer(keep = false))

        // רק RecordingProcess מוריד אותו, כשההקלטה של הכפתור עובדה.
        assertTrue(state.isUnderstanding)
    }

    @Test
    fun `the device fails while stopping - not left answering`() {
        microphone.startAnswer()
        mic.level(0.5f)
        mic.next = { error("נפל") }

        assertFailsWith<IllegalStateException> { microphone.endAnswer(keep = true) }

        assertFalse(state.isAnswering)
        assertEquals(0f, state.level)
    }

    @Test
    fun `the level shows while answering`() {
        microphone.startAnswer()
        mic.level(0.5f)
        assertEquals(0.5f, state.level)

        microphone.endAnswer(keep = false)
        assertEquals(0f, state.level)
    }

    @Test
    fun `every listening gets a new take`() = runTest {
        val pieces = collectedAudio()

        val first = microphone.startAnswer() as AnswerStart.Opened
        mic.audio(pcmOf(0.1))
        microphone.endAnswer(keep = false)
        val second = microphone.startAnswer() as AnswerStart.Opened
        mic.audio(pcmOf(0.1))
        runCurrent()

        assertTrue(first.take != second.take)
        assertEquals(listOf(first.take, second.take), pieces.map { it.take })
    }
}

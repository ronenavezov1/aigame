package com.aigame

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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * המיקרופון, ומי מקליט: הכפתור או החדר. הכפתור גובר — חתיכה של החדר נקטעת, ועדיין מגיעה לחדר.
 * את העיבוד של ההקלטות עושים RecordingProcess (הכפתור) ו-RoomProcess (החדר).
 */
class MicrophoneRepositoryTest {

    private val appStateManager = AppStateManager()
    private val mic = FakeMicrophone()
    private val microphone = MicrophoneRepository(appStateManager, InMemoryDataFiles(), mic)
    private val state get() = appStateManager.microphoneState.value

    private fun TestScope.collected(flow: SharedFlow<ByteArray>): List<ByteArray> {
        val got = mutableListOf<ByteArray>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { got += it } }
        return got
    }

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
    fun `the level shows only while the button records`() {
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
    fun `a discarded room chunk goes nowhere`() = runTest {
        val chunks = collected(appStateManager.events.roomRecordings)

        microphone.startRoomChunk()
        microphone.discardRoomChunk()
        runCurrent()

        assertTrue(chunks.isEmpty())
        assertFalse(state.isRecordingRoom)
        assertEquals(1, mic.stops)
    }
}

package com.aigame

import com.aigame.repository.MicrophoneRepository
import com.aigame.state.AppStateManager
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** הכפתור: מקשיב, משחרר, ושולח את ההקלטה הלאה. את העיבוד עושה RecordingProcess. */
class MicrophoneRepositoryTest {

    private val appStateManager = AppStateManager()
    private val microphone = MicrophoneRepository(appStateManager, Files.createTempDirectory("mic-test"))

    /** ההקלטות שנשלחו הלאה. */
    private fun TestScope.sent(): List<ByteArray> {
        val sent = mutableListOf<ByteArray>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { appStateManager.events.recordings.collect { sent += it } }
        return sent
    }

    @Test
    fun `releasing the button with a recording - sends it on, and shows thinking`() = runTest {
        val sent = sent()

        microphone.startListening()
        microphone.stopListening(recording = byteArrayOf(1, 2, 3))
        runCurrent()

        assertEquals(listOf(listOf<Byte>(1, 2, 3)), sent.map { it.toList() })
        assertFalse(appStateManager.microphoneState.value.isListening)
        assertTrue(appStateManager.microphoneState.value.isUnderstanding)
    }

    @Test
    fun `a press too short for a sentence - nothing is sent`() = runTest {
        val sent = sent()

        microphone.startListening()
        microphone.stopListening(recording = null)
        runCurrent()

        assertTrue(sent.isEmpty())
        assertFalse(appStateManager.microphoneState.value.isUnderstanding)
    }

    @Test
    fun `screen without a microphone - shown as missing`() {
        microphone.microphoneUnavailable()
        assertFalse(appStateManager.environmentState.value.isMicrophoneAvailable)
    }
}

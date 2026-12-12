package com.aigame

import com.aigame.state.AppStateManager
import com.aigame.state.EnvironmentState
import com.aigame.state.HostState
import com.aigame.state.MicrophoneState
import com.aigame.state.Phase
import com.aigame.state.Utterance
import com.aigame.state.VoiceprintState
import com.aigame.viewmodel.FaceMode
import com.aigame.viewmodel.PartyViewModel
import com.aigame.viewmodel.toPartyUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** הפרצוף: התרגום מ-states ל-PartyUi. */
class PartyViewModelTest {

    private fun ui(host: HostState = HostState(), mic: MicrophoneState = MicrophoneState(), env: EnvironmentState = EnvironmentState()) =
        toPartyUi(host, mic, env, VoiceprintState(), "בדיקון")

    @Test
    fun `the microphone level comes from the state`() {
        assertEquals(0.4f, ui(mic = MicrophoneState(level = 0.4f)).micLevel)
    }

    @Test
    fun `listening wins over whatever the host is doing`() {
        assertEquals(FaceMode.LISTENING, ui(HostState(phase = Phase.SPEAKING), MicrophoneState(isListening = true)).face.mode)
    }

    @Test
    fun `there is something to say only while the host is speaking`() {
        val hello = Utterance("שלום", audio = null)
        assertNull(ui(HostState(phase = Phase.AWAKE, utterance = hello)).speech)
        assertEquals(hello, ui(HostState(phase = Phase.SPEAKING, utterance = hello)).speech)
    }

    @Test
    fun `right after the button is released he already shows he is thinking`() {
        assertEquals(FaceMode.THINKING, ui(mic = MicrophoneState(isUnderstanding = true)).face.mode)
    }

    @Test
    fun `while he thinks or talks the button is locked`() {
        assertTrue(ui(HostState(phase = Phase.SLEEPING)).canTalk)
        assertTrue(ui(HostState(phase = Phase.AWAKE)).canTalk)
        assertFalse(ui(HostState(phase = Phase.THINKING)).canTalk)
        assertFalse(ui(HostState(phase = Phase.SPEAKING)).canTalk)
        assertFalse(ui(mic = MicrophoneState(isUnderstanding = true)).canTalk)
    }

    @Test
    fun `during voice setup the talk button is locked - a stray press cannot cut the recording`() {
        val ui = toPartyUi(HostState(), MicrophoneState(), EnvironmentState(), VoiceprintState(enrolling = "רוני"), "בדיקון")
        assertFalse(ui.canTalk)
    }

    @Test
    fun `notice lists what is missing`() {
        assertNull(ui().notice)
        assertEquals("אין ANTHROPIC_API_KEY · אין מיקרופון", ui(env = EnvironmentState(isBrainConfigured = false, isMicrophoneAvailable = false)).notice)
    }

    /** בטאבלט אין F1 — ההודעה מפנה למה שיש בשתי הפלטפורמות. */
    @Test
    fun `without speech recognition - the notice points to the evening screen, not a key`() {
        val notice = ui(env = EnvironmentState(isSpeechRecognitionConfigured = false)).notice.orEmpty()

        assertTrue("'ערב'" in notice, notice)
        assertFalse("F1" in notice, notice)
    }

    @Test
    fun `a saturated recording shows up in the notice`() {
        assertTrue(ui(env = EnvironmentState(isMicrophoneTooLoud = true)).notice!!.startsWith("המיקרופון חזק מדי"))
    }

    @Test
    fun `the ear shows while the room switch is on`() = runTest {
        val stateManager = AppStateManager()
        val app = testApp(stateManager)
        val viewModel = PartyViewModel(app, CoroutineScope(StandardTestDispatcher(testScheduler)))
        runCurrent()
        assertTrue(viewModel.state.value.roomListening)

        app.memory.setRoomListening(false)
        runCurrent()

        assertFalse(viewModel.state.value.roomListening)
        viewModel.close()
    }

    /** ה-ViewModel רץ ב-scope משלו: עוקב אחרי ה-states, ואחרי close מפסיק. */
    @Test
    fun `the view model follows the states, and stops after close`() = runTest {
        val stateManager = AppStateManager()
        val viewModel = PartyViewModel(testApp(stateManager), CoroutineScope(StandardTestDispatcher(testScheduler)))

        stateManager.updateEnvironment { it.copy(isMicrophoneAvailable = false) }
        runCurrent()
        assertTrue("אין מיקרופון" in viewModel.state.value.notice.orEmpty(), viewModel.state.value.notice)

        viewModel.close()
        stateManager.updateEnvironment { it.copy(isMicrophoneTooLoud = true) }
        runCurrent()
        assertFalse("חזק מדי" in viewModel.state.value.notice.orEmpty(), viewModel.state.value.notice)
    }
}

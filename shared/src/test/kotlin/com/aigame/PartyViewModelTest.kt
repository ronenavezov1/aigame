package com.aigame

import com.aigame.brain.AgentMemory
import com.aigame.brain.Brain
import com.aigame.brain.HostInput
import com.aigame.brain.HostOutput
import com.aigame.repository.AppRepository
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.NoSpeechToText
import com.aigame.speech.NoTextToSpeech
import com.aigame.objects.PartyClock
import com.aigame.objects.WakeSchedule
import com.aigame.state.AppStateManager
import com.aigame.state.EnvironmentState
import com.aigame.state.HostMemoryState
import com.aigame.state.HostState
import com.aigame.state.MicrophoneState
import com.aigame.state.Phase
import com.aigame.state.Utterance
import com.aigame.state.VoiceprintState
import com.aigame.viewmodel.FaceMode
import com.aigame.viewmodel.PartyViewModel
import com.aigame.viewmodel.UiEvent
import com.aigame.viewmodel.toUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** התרגום מ-states ל-UiState. */
class PartyViewModelTest {

    private fun ui(host: HostState = HostState(), mic: MicrophoneState = MicrophoneState(), env: EnvironmentState = EnvironmentState()) =
        toUi(HostMemoryState(), host, mic, env, VoiceprintState(), "בדיקון", DEFAULT_WAKE)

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
        val ui = toUi(HostMemoryState(), HostState(), MicrophoneState(), EnvironmentState(), VoiceprintState(enrolling = "רוני"), "בדיקון", DEFAULT_WAKE)
        assertFalse(ui.canTalk)
    }

    @Test
    fun `during setup the panel knows if it is recording or processing`() {
        val enrolling = VoiceprintState(enrolling = "רוני")
        fun voices(mic: MicrophoneState) = toUi(HostMemoryState(), HostState(), mic, EnvironmentState(), enrolling, "בדיקון", DEFAULT_WAKE).voices

        assertTrue(voices(MicrophoneState(isListening = true)).recording)
        assertTrue(voices(MicrophoneState(isUnderstanding = true)).processing)
        val idle = voices(MicrophoneState())
        assertFalse(idle.recording || idle.processing)
    }

    @Test
    fun `notice lists what is missing`() {
        assertNull(ui().notice)
        assertEquals("אין ANTHROPIC_API_KEY · אין מיקרופון", ui(env = EnvironmentState(isBrainConfigured = false, isMicrophoneAvailable = false)).notice)
    }

    /** בטאבלט אין F1 — ההודעה מפנה למה שיש בשתי הפלטפורמות. */
    @Test
    fun `without speech recognition - the notice points to the dev panel, not a key`() {
        val notice = ui(env = EnvironmentState(isSpeechRecognitionConfigured = false)).notice.orEmpty()

        assertTrue("פאנל הפיתוח" in notice, notice)
        assertFalse("F1" in notice, notice)
    }

    @Test
    fun `a saturated recording shows up in the notice`() {
        assertTrue(ui(env = EnvironmentState(isMicrophoneTooLoud = true)).notice!!.startsWith("המיקרופון חזק מדי"))
    }

    /** ה-ViewModel רץ ב-scope משלו: עוקב אחרי ה-states, ואחרי close מפסיק. */
    @Test
    fun `the view model follows the states, and stops after close`() = runTest {
        val stateManager = AppStateManager()
        val app = AppRepository(
            stateManager, NoBrain, NoSpeechToText, NoTextToSpeech, NoSpeakerRecognizer,
            InMemoryMemoryStore(), InMemoryVoiceprintStore(), InMemoryDataFiles(), "בדיקון", DEFAULT_WAKE,
        )
        val viewModel = PartyViewModel(app, CoroutineScope(StandardTestDispatcher(testScheduler)))

        stateManager.updateEnvironment { it.copy(isMicrophoneAvailable = false) }
        runCurrent()
        assertTrue("אין מיקרופון" in viewModel.state.value.notice.orEmpty(), viewModel.state.value.notice)

        viewModel.close()
        stateManager.updateEnvironment { it.copy(isMicrophoneTooLoud = true) }
        runCurrent()
        assertFalse("חזק מדי" in viewModel.state.value.notice.orEmpty(), viewModel.state.value.notice)
    }

    @Test
    fun `the panel shows the saved wake range, otherwise the default`() {
        val none = toUi(HostMemoryState(), HostState(), MicrophoneState(), EnvironmentState(), VoiceprintState(), "בדיקון", DEFAULT_WAKE)
        assertEquals(5 to 10, none.wakeMinMinutes to none.wakeMaxMinutes)

        val saved = HostMemoryState(clock = PartyClock(wakeMinMinutes = 2, wakeMaxMinutes = 4))
        val ui = toUi(saved, HostState(), MicrophoneState(), EnvironmentState(), VoiceprintState(), "בדיקון", DEFAULT_WAKE)
        assertEquals(2 to 4, ui.wakeMinMinutes to ui.wakeMaxMinutes)
    }

    @Test
    fun `saving a wake range from the panel reaches the clock`() = runTest {
        val stateManager = AppStateManager()
        val app = AppRepository(
            stateManager, NoBrain, NoSpeechToText, NoTextToSpeech, NoSpeakerRecognizer,
            InMemoryMemoryStore(), InMemoryVoiceprintStore(), InMemoryDataFiles(), "בדיקון", DEFAULT_WAKE,
        )
        val viewModel = PartyViewModel(app, CoroutineScope(StandardTestDispatcher(testScheduler)))

        viewModel.onEvent(UiEvent.SetWakeRange(2, 4))
        runCurrent()

        assertEquals(2 to 4, viewModel.state.value.let { it.wakeMinMinutes to it.wakeMaxMinutes })
        assertEquals(2 to 4, stateManager.hostMemoryState.value.clock.let { it.wakeMinMinutes to it.wakeMaxMinutes })
        viewModel.close()
    }

    private object NoBrain : Brain {
        override val isConfigured = false
        override suspend fun think(input: HostInput, memory: AgentMemory): HostOutput = error("לא בשימוש")
        override suspend fun profile(name: String, memory: AgentMemory) = Unit
    }

    private companion object {
        val DEFAULT_WAKE = WakeSchedule(5 * 60_000L, 10 * 60_000L)
    }
}

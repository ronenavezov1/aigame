package com.aigame

import com.aigame.objects.CallTiming
import com.aigame.process.whyNotFreeForName
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.VoiceprintRepository
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.state.AppStateManager
import com.aigame.state.Expression
import com.aigame.state.Utterance
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * השערים המשותפים של הקריאה בשם — מה ש-WakeWordProcess בודק לפני שהוא יוצר קריאה, ו-HostProcess לפני שהוא
 * עונה לה. נבדקים כאן פעם אחת, על רפוזיטורים אמיתיים. השעון — משתנה של הבדיקה.
 */
class NameGatesTest {

    private var clock = 10_000L
    private val appStateManager = AppStateManager()
    private val host = HostRepository(appStateManager, now = { clock })
    private val microphone = MicrophoneRepository(appStateManager, InMemoryDataFiles(), FakeMicrophone(), now = { clock })
    private val memory = MemoryRepository(appStateManager, InMemoryMemoryStore())
    private val voices = VoiceprintRepository(appStateManager, NoSpeakerRecognizer)

    private fun why(at: Long = clock): String? = appStateManager.whyNotFreeForName(at)

    @Test
    fun `nothing in the way - free`() {
        assertNull(why())
    }

    @Test
    fun `switch off, button held, understanding, enrolling - not free, and free again after`() {
        fun notFree(what: String, busy: () -> Unit, free: () -> Unit) {
            busy()
            assertNotNull(why(), what)
            free()
            assertNull(why(), "$what, then free")
        }

        notFree("switch off", busy = { memory.setRoomListening(false) }, free = { memory.setRoomListening(true) })
        notFree("button held", busy = { microphone.startListening() }, free = { microphone.stopListening(keep = false) })
        notFree(
            "understanding",
            busy = { microphone.startListening(); microphone.stopListening(keep = true) },
            free = { microphone.finishedUnderstanding() },
        )
        notFree("enrolling", busy = { voices.startEnrollment("דנה") }, free = { voices.cancelEnrollment() })
    }

    @Test
    fun `the echo - by when the piece was recorded, not by now`() {
        host.speak(Expression.NEUTRAL, Utterance("שלום", null))
        clock += 3_000
        host.speechFinished()
        val spokeUntil = clock
        clock += 60_000 // עכשיו — הרבה אחרי החלון

        assertNotNull(why(spokeUntil - 1), "while he spoke")
        assertNotNull(why(spokeUntil + CallTiming.NAME_ECHO_MS - 1), "in the echo")
        assertNull(why(spokeUntil + CallTiming.NAME_ECHO_MS), "right after the echo")
    }

    @Test
    fun `an open call is not a shared gate - HostProcess answers the call that is open`() {
        host.called(clock)
        assertNull(why())
    }
}

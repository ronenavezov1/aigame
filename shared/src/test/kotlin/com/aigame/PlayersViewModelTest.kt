package com.aigame

import com.aigame.objects.Ability
import com.aigame.objects.Address
import com.aigame.objects.Player
import com.aigame.state.AppStateManager
import com.aigame.state.HostMemoryState
import com.aigame.state.MicrophoneState
import com.aigame.state.VoiceprintState
import com.aigame.viewmodel.PlayerRow
import com.aigame.viewmodel.PlayersEvent
import com.aigame.viewmodel.PlayersViewModel
import com.aigame.viewmodel.toPlayersUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** מסך השחקנים: מי פה, טביעות קול, ומחיקה. */
class PlayersViewModelTest {

    @Test
    fun `the players screen shows who is here and who has a voiceprint`() {
        val memory = HostMemoryState(
            players = mapOf("דנה" to Player("דנה", voiceprint = listOf(1f)), "רוני" to Player("רוני", present = false)),
        )

        val rows = toPlayersUi(memory, MicrophoneState(), VoiceprintState(), "בדיקון").rows

        assertEquals(listOf(PlayerRow("דנה", present = true, enrolled = true), PlayerRow("רוני", present = false, enrolled = false)), rows)
    }

    /** בלחיצה על השם — מה שהמארח יודע עליו. יכולת — עם מה שהיא עושה; כתובת לא ידועה — לא מוצגת. */
    @Test
    fun `a player's row carries what is saved about him`() {
        val dana = Player(
            "דנה", background = "מורה מחיפה", character = "נחושה", address = Address.FEMALE,
            picks = 3, tasks = listOf("לשיר", "לרקוד"), abilities = listOf("חנינה"),
        )

        val row = toPlayersUi(HostMemoryState(players = mapOf("דנה" to dana, "רוני" to Player("רוני"))), MicrophoneState(), VoiceprintState(), "בדיקון").rows

        assertEquals(
            PlayerRow(
                "דנה", present = true, enrolled = false, address = "נקבה", background = "מורה מחיפה", character = "נחושה",
                abilities = listOf("חנינה — ${Ability.PARDON.description}"), tasks = listOf("לשיר", "לרקוד"), picks = 3,
            ),
            row[0],
        )
        assertEquals("", row[1].address)
    }

    @Test
    fun `during setup the screen knows if it is recording or processing`() {
        val enrolling = VoiceprintState(enrolling = "רוני")
        fun ui(mic: MicrophoneState) = toPlayersUi(HostMemoryState(), mic, enrolling, "בדיקון")

        assertTrue(ui(MicrophoneState(isListening = true)).recording)
        assertTrue(ui(MicrophoneState(isUnderstanding = true)).processing)
        val idle = ui(MicrophoneState())
        assertFalse(idle.recording || idle.processing)
    }

    @Test
    fun `deleting from the screen removes the player`() = runTest {
        val stateManager = AppStateManager()
        val store = InMemoryMemoryStore(players = listOf(Player("דנה"), Player("רוני")))
        val viewModel = PlayersViewModel(testApp(stateManager, store), CoroutineScope(StandardTestDispatcher(testScheduler)))

        viewModel.onEvent(PlayersEvent.DeletePlayer("דנה"))
        runCurrent()

        assertEquals(setOf("רוני"), stateManager.hostMemoryState.value.players.keys)
        assertEquals(listOf("רוני"), viewModel.state.value.rows.map { it.name })
        viewModel.close()
    }
}

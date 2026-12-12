package com.aigame

import com.aigame.objects.ConversationLine
import com.aigame.objects.PartyClock
import com.aigame.objects.Player
import com.aigame.state.AppStateManager
import com.aigame.state.HostMemoryState
import com.aigame.util.clockText
import com.aigame.viewmodel.EveningEvent
import com.aigame.viewmodel.EveningViewModel
import com.aigame.viewmodel.toEveningUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** מסך הערב: מי פה, היומן, השעון המעורר, וערב חדש. */
class EveningViewModelTest {

    @Test
    fun `the evening screen shows who is here, the log and the next wake`() {
        val lines = (1..14).map { ConversationLine(ConversationLine.USER, "שורה $it", at = 0) }
        val memory = HostMemoryState(
            players = mapOf("דנה" to Player("דנה"), "רוני" to Player("רוני", present = false)),
            conversation = lines,
            clock = PartyClock(nextWakeAt = 1_000_000L),
        )

        val ui = toEveningUi(memory, DEFAULT_WAKE)

        assertEquals(listOf("דנה"), ui.present)
        assertEquals(12, ui.recent.size)
        assertEquals("${ConversationLine.USER}: שורה 14", ui.recent.last())
        assertEquals(clockText(1_000_000L), ui.nextWake)
    }

    @Test
    fun `the evening screen shows the saved wake range, otherwise the default`() {
        val none = toEveningUi(HostMemoryState(), DEFAULT_WAKE)
        assertEquals(5 to 10, none.wakeMinMinutes to none.wakeMaxMinutes)

        val saved = toEveningUi(HostMemoryState(clock = PartyClock(wakeMinMinutes = 2, wakeMaxMinutes = 4)), DEFAULT_WAKE)
        assertEquals(2 to 4, saved.wakeMinMinutes to saved.wakeMaxMinutes)
    }

    @Test
    fun `the evening shows the room settings`() {
        val none = toEveningUi(HostMemoryState(), DEFAULT_WAKE)
        assertEquals(true to 5, none.roomListening to none.roomPassMinutes)

        val saved = toEveningUi(HostMemoryState(clock = PartyClock(roomListening = false, roomPassMinutes = 7)), DEFAULT_WAKE)
        assertEquals(false to 7, saved.roomListening to saved.roomPassMinutes)
    }

    @Test
    fun `the room switch and minutes go to the memory`() = runTest {
        val stateManager = AppStateManager()
        val viewModel = EveningViewModel(testApp(stateManager), CoroutineScope(StandardTestDispatcher(testScheduler)))

        viewModel.onEvent(EveningEvent.SetRoomListening(false))
        viewModel.onEvent(EveningEvent.SetRoomPassMinutes(7))
        runCurrent()

        assertEquals(false to 7, stateManager.hostMemoryState.value.clock.let { it.roomListening to it.roomPassMinutes })
        assertEquals(false to 7, viewModel.state.value.let { it.roomListening to it.roomPassMinutes })
        viewModel.close()
    }

    @Test
    fun `saving a wake range from the evening screen reaches the clock`() = runTest {
        val stateManager = AppStateManager()
        val viewModel = EveningViewModel(testApp(stateManager), CoroutineScope(StandardTestDispatcher(testScheduler)))

        viewModel.onEvent(EveningEvent.SetWakeRange(2, 4))
        runCurrent()

        assertEquals(2 to 4, viewModel.state.value.let { it.wakeMinMinutes to it.wakeMaxMinutes })
        assertEquals(2 to 4, stateManager.hostMemoryState.value.clock.let { it.wakeMinMinutes to it.wakeMaxMinutes })
        viewModel.close()
    }

    @Test
    fun `a new evening from the screen clears the evening`() = runTest {
        val stateManager = AppStateManager()
        val store = InMemoryMemoryStore(players = listOf(Player("דנה", tasks = listOf("לשיר"))), clock = PartyClock(wakeCount = 3))
        val viewModel = EveningViewModel(testApp(stateManager, store), CoroutineScope(StandardTestDispatcher(testScheduler)))

        viewModel.onEvent(EveningEvent.NewEvening)
        runCurrent()

        val memory = stateManager.hostMemoryState.value
        assertTrue(memory.players.getValue("דנה").tasks.isEmpty())
        assertEquals(0, memory.clock.wakeCount)
        viewModel.close()
    }
}

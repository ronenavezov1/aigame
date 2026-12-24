package com.aigame

import com.aigame.objects.HostEvent
import com.aigame.objects.PartyClock
import com.aigame.objects.WakeSchedule
import com.aigame.process.WakeUpProcess
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.state.AppStateManager
import com.aigame.state.Call
import com.aigame.state.CallStage
import com.aigame.state.Phase
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WakeUpProcessTest {

    private val store = InMemoryMemoryStore()
    private val appStateManager = AppStateManager()
    private lateinit var clock: WakeUpProcess

    private lateinit var memory: MemoryRepository

    /** שעון עם טיימר של דקה בדיוק. מחזיר את רשימת ההתעוררויות שנשלחו. */
    private fun TestScope.clockOfOneMinute(): List<HostEvent> {
        val rang = mutableListOf<HostEvent>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { appStateManager.events.hostEvents.collect { rang += it } }
        memory = MemoryRepository(appStateManager, store)
        clock = WakeUpProcess(backgroundScope, appStateManager, HostRepository(appStateManager), memory, WakeSchedule(minMs = 60_000, maxMs = 60_000))
        clock.start()
        runCurrent()
        return rang
    }

    @Test
    fun `while he sleeps - rings when the time comes, and the time is in the file`() = runTest {
        val rang = clockOfOneMinute()
        val first = assertNotNull(appStateManager.hostMemoryState.value.clock.nextWakeAt)
        assertTrue(rang.isEmpty())

        advanceTimeBy(60_001)
        assertEquals(listOf<HostEvent>(HostEvent.WakeUp), rang)
        // הטיימר הבא כבר רץ — והוא בקובץ, אז הוא ישרוד הפעלה מחדש.
        val next = assertNotNull(appStateManager.hostMemoryState.value.clock.nextWakeAt)
        assertTrue(next >= first)
        assertEquals(next, store.load().clock.nextWakeAt) // נשמר — ישרוד הפעלה מחדש
    }

    @Test
    fun `talking to him does not push the clock back`() = runTest {
        val rang = clockOfOneMinute()

        advanceTimeBy(30_000)
        appStateManager.updateHost { it.copy(phase = Phase.AWAKE) } // מישהו מדבר איתו
        advanceTimeBy(10_000)
        appStateManager.updateHost { it.copy(phase = Phase.SLEEPING) } // סיים ונרדם

        advanceTimeBy(21_000) // דקה מההתחלה — לא דקה מהשיחה
        assertEquals(listOf<HostEvent>(HostEvent.WakeUp), rang)
    }

    @Test
    fun `when the time comes mid-conversation he waits for it to end - then wakes right away`() = runTest {
        val rang = clockOfOneMinute()

        advanceTimeBy(50_000)
        appStateManager.updateHost { it.copy(phase = Phase.AWAKE) } // שיחה ארוכה
        advanceTimeBy(50_000) // הזמן הגיע באמצע
        assertTrue(rang.isEmpty(), "קם באמצע שיחה")

        appStateManager.updateHost { it.copy(phase = Phase.SLEEPING) } // השיחה נגמרה
        runCurrent()
        assertEquals(listOf<HostEvent>(HostEvent.WakeUp), rang)
    }

    /** קראו לו בשם כשהוא עוד ישן (HostProcess לא הגיע לתור): "ישן" לא מספיק — מחכים שהקריאה תיגמר, ושיירדם אחריה. */
    @Test
    fun `when the time comes during a call he waits for it to end and for sleep`() = runTest {
        val rang = clockOfOneMinute()

        advanceTimeBy(50_000)
        appStateManager.updateHost { it.copy(call = Call(at = 1, stage = CallStage.CALLED)) } // קראו לו — עוד ישן
        advanceTimeBy(50_000) // הזמן הגיע באמצע הקריאה
        assertTrue(rang.isEmpty(), "קם באמצע קריאה")

        appStateManager.updateHost { it.copy(phase = Phase.AWAKE, call = null) } // ענה, והקריאה נגמרה — עוד ער
        runCurrent()
        assertTrue(rang.isEmpty(), "קם לפני שנרדם")

        appStateManager.updateHost { it.copy(phase = Phase.SLEEPING) } // נרדם
        runCurrent()
        assertEquals(listOf<HostEvent>(HostEvent.WakeUp), rang)
    }

    @Test
    fun `after stop - the clock does not ring`() = runTest {
        val rang = clockOfOneMinute()

        clock.stop()
        advanceTimeBy(120_000)

        assertTrue(rang.isEmpty())
    }

    @Test
    fun `a saved range is used instead of the default`() = runTest {
        appStateManager.updateHostMemory { it.copy(clock = PartyClock(wakeMinMinutes = 3, wakeMaxMinutes = 3)) }
        val rang = clockOfOneMinute() // ברירת המחדל: דקה

        advanceTimeBy(60_001)
        assertTrue(rang.isEmpty(), "קם לפי ברירת המחדל ולא לפי הטווח השמור")
        advanceTimeBy(120_000)
        assertEquals(listOf<HostEvent>(HostEvent.WakeUp), rang)
    }

    @Test
    fun `a new range re-draws the next wake right away`() = runTest {
        val rang = clockOfOneMinute()

        advanceTimeBy(30_000)
        memory.setWakeRange(3, 3)
        advanceTimeBy(31_000) // הדקה המקורית עברה
        assertTrue(rang.isEmpty(), "קם לפי מה שהוגרל לפני השינוי")
        val left = assertNotNull(appStateManager.hostMemoryState.value.clock.nextWakeAt) - System.currentTimeMillis()
        assertTrue(left in 170_000..180_000, "ההתעוררות הבאה בעוד $left מילישניות")

        advanceTimeBy(150_000)
        assertEquals(listOf<HostEvent>(HostEvent.WakeUp), rang)
    }
}

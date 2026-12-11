package com.aigame

import com.aigame.objects.HostEvent
import com.aigame.state.AppEvents
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** האירועים: מגיעים למי שמאזין — ורק למי שכבר מאזין. */
class AppEventsTest {

    @Test
    fun `an event reaches whoever listens`() = runTest {
        val events = AppEvents()
        val got = mutableListOf<HostEvent>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { events.hostEvents.collect { got += it } }

        events.addHostEvent(HostEvent.WakeUp)
        runCurrent()

        assertEquals(listOf<HostEvent>(HostEvent.WakeUp), got)
    }

    @Test
    fun `an event with no listener is lost - that is why processes start first`() = runTest {
        val events = AppEvents()

        events.addHostEvent(HostEvent.WakeUp) // אף אחד עוד לא מאזין
        val got = mutableListOf<HostEvent>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { events.hostEvents.collect { got += it } }
        runCurrent()

        assertTrue(got.isEmpty())
    }
}

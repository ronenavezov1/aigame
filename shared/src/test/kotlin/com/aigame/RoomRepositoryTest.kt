package com.aigame

import com.aigame.objects.HeardLine
import com.aigame.repository.RoomRepository
import com.aigame.state.AppStateManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** מה שנשמע בחדר: נרשם עם השעה, נלקח פעם אחת לסבב של הסוכן, ומתרוקן כשמכבים את ההקשבה. */
class RoomRepositoryTest {

    private val appStateManager = AppStateManager()
    private var now = 0L
    private val room = RoomRepository(appStateManager, now = { now })

    @Test
    fun `heard lines are stamped and taken once`() {
        now = 1_000
        room.addHeard(" שלום ")
        room.addHeard("   ") // ריק — לא נרשם

        assertEquals(listOf(HeardLine(1_000, "שלום")), room.takeHeard())
        assertTrue(room.takeHeard().isEmpty())
        assertTrue(appStateManager.roomState.value.heard.isEmpty())
    }

    @Test
    fun `clearHeard drops what was heard`() {
        room.addHeard("סוד")

        room.clearHeard()

        assertTrue(appStateManager.roomState.value.heard.isEmpty())
    }
}

package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.ConversationLine
import com.aigame.objects.Moment
import com.aigame.objects.PartyClock
import com.aigame.objects.Player
import com.aigame.repository.MemoryRepository
import com.aigame.state.AppStateManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemoryRepositoryTest {

    private val appStateManager = AppStateManager()
    private var now = 0L
    private val store = InMemoryMemoryStore()
    private val memory = MemoryRepository(appStateManager, store, now = { now })

    @Test
    fun `a new message throws away what was said more than 15 minutes ago`() {
        memory.addConversation(line("שלום", at = 0), line("היי", at = 0))
        now = 10 * MINUTE
        memory.addConversation(line("מה נשמע", at = now), line("סבבה", at = now))

        now = 16 * MINUTE // הגיעה הודעה חדשה
        memory.forgetOldConversation()

        assertEquals(listOf("מה נשמע", "סבבה"), appStateManager.hostMemoryState.value.conversation.map { it.text })
    }

    @Test
    fun `a quiet half hour - the agent starts with a clean conversation`() {
        memory.addConversation(line("שלום", at = 0), line("היי", at = 0))

        now = 30 * MINUTE
        memory.forgetOldConversation()

        assertEquals(emptyList(), appStateManager.hostMemoryState.value.conversation)
    }

    @Test
    fun `a new wake range is saved, with at least one minute and max not below min`() {
        memory.setWakeRange(3, 7)
        assertEquals(3 to 7, appStateManager.hostMemoryState.value.clock.let { it.wakeMinMinutes to it.wakeMaxMinutes })
        assertEquals(3 to 7, store.load().clock.let { it.wakeMinMinutes to it.wakeMaxMinutes }) // נשמר

        memory.setWakeRange(0, 0)
        assertEquals(1 to 1, store.load().clock.let { it.wakeMinMinutes to it.wakeMaxMinutes })

        memory.setWakeRange(6, 2)
        assertEquals(6 to 6, store.load().clock.let { it.wakeMinMinutes to it.wakeMaxMinutes })
    }

    @Test
    fun `a moment is logged with the time and saved`() {
        now = 5_000
        memory.addMoment("  דנה שברה כוס  ")
        memory.addMoment("   ") // ריק — לא נרשם

        assertEquals(listOf(Moment(5_000, "דנה שברה כוס")), appStateManager.hostMemoryState.value.moments)
        assertEquals(listOf(Moment(5_000, "דנה שברה כוס")), store.load().moments) // נשמר
    }

    @Test
    fun `a voiceprint is saved on its player`() {
        memory.addPlayer(Player("דנה"))
        memory.setVoiceprint("דנה", listOf(1f, 2f))
        assertEquals(listOf(1f, 2f), appStateManager.hostMemoryState.value.player("דנה")?.voiceprint)
        assertEquals(listOf(1f, 2f), store.load().players.getValue("דנה").voiceprint) // נשמר

        memory.setVoiceprint("אין כזה", listOf(3f)) // נמחק באמצע איתחול — לא קורה כלום
        assertEquals(setOf("דנה"), store.load().players.keys)
    }

    @Test
    fun `updating a card does not touch who is here - and does not bring back a deleted player`() {
        memory.addPlayer(Player("דנה", background = "מורה"))
        memory.setPresent("דנה", false)

        memory.updateCard("דנה", background = "", character = "נחושה")
        memory.updateCard("נמחק", background = "נהג", character = "")

        val dana = store.load().players.getValue("דנה") // נשמר
        assertEquals(Player("דנה", present = false, background = "מורה", character = "נחושה"), dana)
        assertEquals(setOf("דנה"), store.load().players.keys)
    }

    /** "דנה הלכה, יש לה מבחן מחר": רק set_present קובע מי פה. */
    @Test
    fun `new details about a player do not change who is here - a new player is here`() {
        memory.addPlayer(Player("דנה"))
        memory.setPresent("דנה", false)

        memory.addPlayer(Player("דנה", background = "יש לה מבחן מחר"))

        assertEquals(Player("דנה", present = false, background = "יש לה מבחן מחר"), appStateManager.hostMemoryState.value.player("דנה"))
    }

    /** ההגרלה מעדיפה את מי שנבחר פחות. מי שהגיע מאוחר עם 0 היה נבחר שוב ושוב, עד שהשלים את הפער. */
    @Test
    fun `whoever arrives late starts level with the others in the draw`() {
        listOf("דנה", "אורן", "רוני").forEach { memory.addPlayer(Player(it)) }
        memory.setPresent("רוני", false)
        repeat(5) { memory.markPicked(listOf("דנה", "אורן")) }
        memory.markPicked(listOf("דנה"))
        fun picks(name: String) = appStateManager.hostMemoryState.value.player(name)?.picks

        memory.setPresent("רוני", true)
        memory.addPlayer(Player("חדשה"))
        assertEquals(listOf(5, 5), listOf("רוני", "חדשה").map(::picks))

        memory.setPresent("דנה", false) // הלכה וחזרה — לא מתאפסת
        memory.setPresent("דנה", true)
        assertEquals(6, picks("דנה"))
    }

    @Test
    fun `deleting a player removes them and their voiceprint`() {
        memory.addPlayer(Player("דנה"))
        memory.setVoiceprint("דנה", listOf(1f))
        memory.addPlayer(Player("רוני"))

        memory.deletePlayer("דנה")

        assertEquals(setOf("רוני"), appStateManager.hostMemoryState.value.players.keys)
        assertEquals(setOf("רוני"), store.load().players.keys)
    }

    @Test
    fun `room settings are saved, and a new evening keeps them`() {
        memory.setRoomListening(false)
        memory.setRoomPassMinutes(0) // לפחות דקה
        memory.setRoomWakeMinutes(3)
        memory.setRoomMomentMinutes(4)

        val clock = appStateManager.hostMemoryState.value.clock
        assertEquals(false, clock.roomListening)
        assertEquals(1, clock.roomPassMinutes)
        assertEquals(3, clock.roomWakeMinutes)
        assertEquals(4, clock.roomMomentMinutes)
        assertEquals(clock, store.load().clock) // נשמר

        memory.newEvening()

        val after = appStateManager.hostMemoryState.value.clock
        assertEquals(false, after.roomListening)
        assertEquals(1, after.roomPassMinutes)
        assertEquals(3, after.roomWakeMinutes)
        assertEquals(4, after.roomMomentMinutes)
    }

    @Test
    fun `room wake minutes - at least one`() {
        memory.setRoomWakeMinutes(0)
        memory.setRoomMomentMinutes(0)

        assertEquals(1, appStateManager.hostMemoryState.value.clock.roomWakeMinutes)
        assertEquals(1, appStateManager.hostMemoryState.value.clock.roomMomentMinutes)
    }

    @Test
    fun `a new evening keeps who they are and clears the evening`() {
        val dana = Player(
            "דנה", present = true, background = "חוגגת", character = "שובבה", address = Address.FEMALE,
            picks = 3, tasks = listOf("לשיר"), abilities = listOf("חסינות"), voiceprint = listOf(1f),
        )
        appStateManager.updateHostMemory {
            it.copy(
                players = mapOf("דנה" to dana),
                conversation = listOf(line("שלום", at = 0)),
                moments = listOf(Moment(0, "רוני הרים כוסית")),
                clock = PartyClock(startedAt = 1, nextWakeAt = 99, wakeCount = 4, wakeMinMinutes = 2, wakeMaxMinutes = 5),
            )
        }
        now = 50_000

        memory.newEvening()

        val after = appStateManager.hostMemoryState.value
        assertEquals(dana.copy(present = false, picks = 0, tasks = emptyList(), abilities = emptyList()), after.players.getValue("דנה"))
        assertEquals(PartyClock(startedAt = 50_000, wakeMinMinutes = 2, wakeMaxMinutes = 5), after.clock)
        assertTrue(after.conversation.isEmpty())
        assertTrue(after.moments.isEmpty()) // הרגעים של הערב הקודם — לא של הערב הזה
        assertTrue(store.load().moments.isEmpty())
        assertEquals(after.players, store.load().players) // נשמר
        assertEquals(after.clock, store.load().clock)
    }

    private fun line(text: String, at: Long) = ConversationLine(ConversationLine.USER, text, at)

    private companion object {
        const val MINUTE = 60_000L
    }

    @Test
    fun `updating a card - the address changes only when it is known`() {
        memory.addPlayer(Player("דנה", address = Address.FEMALE))

        memory.updateCard("דנה", background = "מורה", character = "")
        assertEquals(Address.FEMALE, store.load().players.getValue("דנה").address)

        memory.updateCard("דנה", background = "", character = "", address = Address.MALE)
        assertEquals(Player("דנה", background = "מורה", address = Address.MALE), store.load().players.getValue("דנה"))
    }
}

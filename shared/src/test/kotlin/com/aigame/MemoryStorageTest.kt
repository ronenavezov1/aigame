package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.Moment
import com.aigame.objects.Player
import com.aigame.objects.WakeSchedule
import com.aigame.storage.MemoryStorage
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryStorageTest {

    private val dir = Files.createTempDirectory("memory-test")

    @Test
    fun `players and the clock come back after a restart - the conversation does not`() {
        val storage = MemoryStorage(dir)
        val startedAt = storage.load().clock.startedAt
        storage.savePlayers(listOf(Player("דנה", background = "חוגגת יום הולדת", tasks = listOf("לשיר"))))

        // "הפעלה מחדש": קריאה טרייה של אותם קבצים.
        val memory = MemoryStorage(dir).load()
        assertEquals("חוגגת יום הולדת", memory.players.getValue("דנה").background)
        assertEquals(listOf("לשיר"), memory.players.getValue("דנה").tasks)
        assertTrue(memory.conversation.isEmpty())
        // המסיבה לא התחילה מחדש.
        assertEquals(startedAt, memory.clock.startedAt)
        // הקובץ נקרא גם בעין: מפתחות בעברית.
        assertTrue("\"רקע\"" in Files.readString(dir.resolve("players.json")))
    }

    @Test
    fun `an old party_json without the room settings still loads`() {
        Files.writeString(dir.resolve("party.json"), """{ "התחלה": 1000, "התעוררות מדקה": 2, "התעוררות עד דקה": 5 }""")

        val clock = MemoryStorage(dir).load().clock
        assertEquals(true, clock.roomListening)
        assertEquals(5, clock.roomPassMinutesOrDefault)
        assertEquals(10, clock.roomWakeMinutesOrDefault)
        assertEquals(3, clock.roomMomentMinutesOrDefault)
    }

    @Test
    fun `a zero wake limit in a hand-edited party_json still means a minute`() {
        Files.writeString(dir.resolve("party.json"), """{ "התחלה": 1000, "השכמה מהחדר כל דקות": 0 }""")

        assertEquals(1, MemoryStorage(dir).load().clock.roomWakeMinutesOrDefault)
    }

    @Test
    fun `a zero pass in a hand-edited party_json still waits a minute`() {
        Files.writeString(dir.resolve("party.json"), """{ "התחלה": 1000, "סבב הקשבה כל דקות": 0 }""")

        assertEquals(1, MemoryStorage(dir).load().clock.roomPassMinutesOrDefault)
    }

    @Test
    fun `an old party file without a wake range loads with none`() {
        Files.writeString(dir.resolve("party.json"), """{ "התחלה": 1000, "התעוררות הבאה": 2000, "התעוררויות": 3 }""")

        val clock = MemoryStorage(dir).load().clock
        assertEquals(2000L, clock.nextWakeAt)
        assertNull(clock.wakeMinMinutes)
        assertEquals(WakeSchedule(1, 2), clock.wakeSchedule(WakeSchedule(1, 2)))
    }

    @Test
    fun `a player's voiceprint is saved inside players json`() {
        MemoryStorage(dir).savePlayers(listOf(Player("דנה", voiceprint = listOf(1f, 2f))))

        assertEquals(listOf(1f, 2f), MemoryStorage(dir).load().players.getValue("דנה").voiceprint)
        assertTrue("\"טביעת קול\"" in Files.readString(dir.resolve("players.json")))
    }

    @Test
    fun `moments come back after a restart`() {
        MemoryStorage(dir).saveMoments(listOf(Moment(at = 1_000L, what = "דנה שברה כוס")))

        assertEquals(listOf(Moment(1_000L, "דנה שברה כוס")), MemoryStorage(dir).load().moments)
        val file = Files.readString(dir.resolve("moments.json"))
        assertTrue("\"שעה\"" in file && "\"מקרה\"" in file, file)
    }

    @Test
    fun `a hand-edited player with a wrong address still loads`() {
        Files.writeString(dir.resolve("players.json"), """[{ "שם": "רוני", "רקע": "כתב את הסוכן", "פנייה": "גבר" }]""")

        val roni = MemoryStorage(dir).load().players.getValue("רוני")
        assertEquals("כתב את הסוכן", roni.background)
        assertEquals(Address.UNKNOWN, roni.address)
    }

    @Test
    fun `a player without a name is skipped, a repeated name keeps the last`() {
        Files.writeString(
            dir.resolve("players.json"),
            """[{ "שם": "" }, { "שם": "רוני", "רקע": "ישן" }, { "שם": " רוני ", "רקע": "חדש" }, { "שם": "דנה" }]""",
        )

        val players = MemoryStorage(dir).load().players
        assertEquals(listOf("רוני", "דנה"), players.keys.toList())
        assertEquals("חדש", players.getValue("רוני").background)
    }

    @Test
    fun `corrupt players file is moved aside instead of crashing`() {
        Files.writeString(dir.resolve("players.json"), "{ זה לא JSON")

        assertTrue(MemoryStorage(dir).load().players.isEmpty())
        assertTrue(Files.list(dir).anyMatch { it.fileName.toString().startsWith("players.json.broken-") })
    }
}

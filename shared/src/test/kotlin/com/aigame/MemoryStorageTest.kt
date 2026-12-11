package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.Player
import com.aigame.objects.WakeSchedule
import com.aigame.storage.MemoryStorage
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    fun `an old voices json moves into the players and is kept as voices json old`() {
        Files.writeString(dir.resolve("players.json"), """[{ "שם": "דנה" }, { "שם": "רוני" }]""")
        Files.writeString(dir.resolve("voices.json"), """[{ "שם": "דנה", "טביעה": [1.0, 2.0] }, { "שם": "זר", "טביעה": [3.0] }]""")

        val players = MemoryStorage(dir).load().players
        assertEquals(listOf(1f, 2f), players.getValue("דנה").voiceprint)
        assertNull(players.getValue("רוני").voiceprint)
        assertEquals(setOf("דנה", "רוני"), players.keys) // "זר" לא נוסף
        assertFalse(Files.exists(dir.resolve("voices.json")))
        assertTrue(Files.exists(dir.resolve("voices.json.old")))
        assertTrue("\"טביעת קול\"" in Files.readString(dir.resolve("players.json"))) // כבר נשמר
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

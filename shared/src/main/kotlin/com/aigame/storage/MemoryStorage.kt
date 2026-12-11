package com.aigame.storage

import com.aigame.objects.PartyClock
import com.aigame.objects.Player
import com.aigame.objects.Voiceprint
import com.aigame.state.HostMemoryState
import kotlinx.serialization.builtins.ListSerializer
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

private val log = LoggerFactory.getLogger("MemoryStorage")

// ============================================================
//  הזיכרון על הדיסק. שני קבצים ב-data/:
//
//      players.json   כל השחקנים, עם הרקע, האופי, המשימות וטביעת הקול
//      party.json     השעון: התחלה, ההתעוררות הבאה, כמה היו, הטווח
//
//  voices.json הישן — טביעות הקול בקובץ נפרד — נכנס לשחקנים בטעינה
//  הראשונה, ונשאר בצד בשם voices.json.old.
//
//  הקבצים הם מצב התחלה וגיבוי. בזמן ריצה הזיכרון הוא ב-state.
//  השיחה לא נשמרת: היא רק רבע השעה האחרונה, ואחרי הפעלה מחדש
//  ממילא לא רלוונטית.
// ============================================================

class MemoryStorage(dataDir: Path) : MemoryStore {

    private val players = FileStore(dataDir.resolve("players.json"), ListSerializer(Player.serializer()))
    private val clock = FileStore(dataDir.resolve("party.json"), PartyClock.serializer())
    private val oldVoicesFile = dataDir.resolve("voices.json")
    private val oldVoices = FileStore(oldVoicesFile, ListSerializer(Voiceprint.serializer()))

    override fun load(): HostMemoryState {
        val memory = HostMemoryState(
            players = withOldVoices(loadPlayers()),
            // אין שעון: המסיבה מתחילה עכשיו — ונכתב מיד, אחרת כל הדלקה תתחיל אותה מחדש.
            clock = clock.read() ?: PartyClock().also(clock::write),
        )
        log.info("הזיכרון נטען: {} שחקנים", memory.players.size)
        return memory
    }

    /** הקובץ נערך גם ביד: שחקן בלי שם לא נטען, ושם כפול — נשאר האחרון. */
    private fun loadPlayers(): Map<String, Player> {
        val all = players.read().orEmpty().map { it.copy(name = it.name.trim()) }
        val named = all.filter { it.name.isNotEmpty() }
        if (named.size < all.size) log.warn("ב-players.json יש {} שחקנים בלי שם — דולגו", all.size - named.size)
        val twice = named.groupBy { it.name }.filterValues { it.size > 1 }.keys
        if (twice.isNotEmpty()) log.warn("ב-players.json יש שמות כפולים — נשאר רק האחרון: {}", twice)
        return named.associateBy { it.name }
    }

    /**
     * voices.json מגרסה קודמת: כל טביעה נכנסת לשחקן עם אותו שם, players.json נשמר,
     * והקובץ הישן זז ל-voices.json.old (לא נמחק). טביעה של שם בלי שחקן — נשארת רק שם.
     */
    private fun withOldVoices(players: Map<String, Player>): Map<String, Player> {
        if (!Files.exists(oldVoicesFile)) return players
        val voices = oldVoices.read().orEmpty().associate { it.name.trim() to it.vector }
        val merged = players.mapValues { (name, player) -> voices[name]?.let { player.copy(voiceprint = it) } ?: player }
        savePlayers(merged.values)
        Files.move(oldVoicesFile, oldVoicesFile.resolveSibling("voices.json.old"), StandardCopyOption.REPLACE_EXISTING)
        log.info("טביעות הקול עברו מ-voices.json לתוך השחקנים: {} מתוך {}", voices.keys.count { it in players }, voices.size)
        return merged
    }

    override fun savePlayers(players: Collection<Player>) = this.players.write(players.toList())

    override fun saveClock(clock: PartyClock) = this.clock.write(clock)
}

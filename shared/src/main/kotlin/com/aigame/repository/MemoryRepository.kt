package com.aigame.repository

import com.aigame.objects.Ability
import com.aigame.objects.Address
import com.aigame.objects.ConversationLine
import com.aigame.objects.Moment
import com.aigame.objects.PartyClock
import com.aigame.objects.Player
import com.aigame.objects.Task
import com.aigame.state.AppStateManager
import com.aigame.state.HostMemoryState
import com.aigame.storage.MemoryStore

// כמה זמן משפט נשאר בשיחה. מה שנאמר לפני כן כבר לא רלוונטי — מה שחשוב
// ממנו נשאר אצל השחקנים, ברקע, באופי ובמשימות.
private const val CONVERSATION_WINDOW_MS = 15 * 60_000L

// ============================================================
//  הזיכרון: כל שינוי בו עובר כאן.
//
//    שחקנים ושעון   ל-state, ומיד לקובץ — כיבוי לא מאבד כלום.
//    שיחה           רק ב-state, רק רבע השעה האחרונה.
//
//  לקבצים נכתב תמיד הערך העדכני מה-state — לא עותק שנלקח לפני
//  השינוי — כך ששני שינויים קרובים לא דורסים זה את זה.
// ============================================================

class MemoryRepository(
    private val stateManager: AppStateManager,
    private val storage: MemoryStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** בהדלקה: מה שבקבצים נכנס ל-state. */
    fun load() = stateManager.updateHostMemory { storage.load() }

    /**
     * שחקן חדש, או עדכון של קיים לפי שם. פרט ריק לא מוחק את מה שכבר ידוע. חדש — הוא כאן; אצל קיים
     * הנוכחות לא משתנה, כי אפשר לספר גם על מי שכבר הלך. היא משתנה רק ב-setPresent.
     */
    fun addPlayer(player: Player) {
        stateManager.updateHostMemory { memory ->
            val old = memory.player(player.name)
            val merged = old?.copy(
                background = player.background.ifBlank { old.background },
                character = player.character.ifBlank { old.character },
                address = if (player.address == Address.UNKNOWN) old.address else player.address,
            ) ?: levelInDraw(player, memory)
            memory.copy(players = memory.players + (merged.name to merged))
        }
        savePlayers()
    }

    /**
     * מה שהסוכנים למדו על שחקן קיים — ותו לא. בשונה מ-addPlayer לא נוגע בנוכחות: מנתח השחקנים
     * רץ ברקע גם אחרי "ביי, הלכתי". פרט ריק לא מוחק; השחקן נמחק בינתיים — לא קורה כלום.
     */
    fun updateCard(name: String, background: String, character: String, address: Address = Address.UNKNOWN) {
        updatePlayer(name) {
            it.copy(
                background = background.ifBlank { it.background },
                character = character.ifBlank { it.character },
                address = if (address == Address.UNKNOWN) it.address else address,
            )
        }
    }

    /** משימה (גם קנס): אצל כל שחקן שקיבל אותה. */
    fun addTask(task: Task) {
        stateManager.updateHostMemory { memory ->
            memory.copy(players = memory.players.mapValues { (name, player) ->
                if (name in task.players) player.copy(tasks = player.tasks + task.text) else player
            })
        }
        savePlayers()
    }

    /** טביעת הקול מהאיתחול — על השחקן. השחקן נמחק בינתיים? לא קורה כלום. */
    fun setVoiceprint(name: String, vector: List<Float>) {
        updatePlayer(name) { it.copy(voiceprint = vector) }
    }

    /** מחיקה מהמסך: השחקן, וטביעת הקול שבתוכו. */
    fun deletePlayer(name: String) {
        stateManager.updateHostMemory { it.copy(players = it.players - name) }
        savePlayers()
    }

    /**
     * ערב חדש עם אותם אנשים: מי שהם (שם, רקע, אופי, פנייה, טביעת קול) נשאר; מה שקרה
     * בערב — משימות, יכולות, הגרלות, מי הגיע — מתאפס. השעון מתחיל עכשיו (הטווח והגדרות ההקשבה נשארים),
     * והשיחה והרגעים מתרוקנים. ההתעוררות הבאה: null — השעון המעורר מגריל חדשה.
     */
    fun newEvening() {
        stateManager.updateHostMemory { memory ->
            memory.copy(
                players = memory.players.mapValues { (_, player) ->
                    player.copy(present = false, picks = 0, tasks = emptyList(), abilities = emptyList())
                },
                conversation = emptyList(),
                moments = emptyList(),
                clock = PartyClock(
                    startedAt = now(),
                    wakeMinMinutes = memory.clock.wakeMinMinutes,
                    wakeMaxMinutes = memory.clock.wakeMaxMinutes,
                    roomListening = memory.clock.roomListening,
                    roomPassMinutes = memory.clock.roomPassMinutes,
                    roomWakeMinutes = memory.clock.roomWakeMinutes,
                    roomMomentMinutes = memory.clock.roomMomentMinutes,
                ),
            )
        }
        savePlayers()
        storage.saveClock(stateManager.hostMemoryState.value.clock)
        storage.saveMoments(emptyList())
    }

    /** נמצא פה עכשיו, או לא: סימון במסך השחקנים, או שאמרו למארח "הגעתי" / "הלכתי". */
    fun setPresent(player: String, present: Boolean) {
        stateManager.updateHostMemory { memory ->
            val old = memory.player(player) ?: return@updateHostMemory memory
            val marked = if (present && !old.present) levelInDraw(old, memory) else old
            memory.copy(players = memory.players + (old.name to marked.copy(present = present)))
        }
        savePlayers()
    }

    /**
     * מי שמצטרף באמצע הערב מתחיל בהגרלה בשורה עם מי שנבחר הכי פחות ממי שכבר פה. ההגרלה מעדיפה את מי
     * שנבחר פחות, ובלי זה הוא היה נבחר בכל התעוררות עד שהשלים את הפער.
     */
    private fun levelInDraw(player: Player, memory: HostMemoryState): Player {
        val least = memory.present.minOfOrNull { it.picks } ?: return player
        return player.copy(picks = maxOf(player.picks, least))
    }

    /** פרס: עוד יכולת לשחקן. */
    fun grantAbility(player: String, ability: Ability) {
        updatePlayer(player) { it.copy(abilities = it.abilities + ability.hebrew) }
    }

    /** השחקן השתמש ביכולת — אחת מהן נמחקת. false = אין לו אותה. */
    fun useAbility(player: String, ability: Ability): Boolean {
        val has = stateManager.hostMemoryState.value.player(player)?.abilities?.contains(ability.hebrew) == true
        if (has) updatePlayer(player) { it.copy(abilities = it.abilities - ability.hebrew) }
        return has
    }

    /** הגיעה הודעה חדשה: מה שנאמר לפני יותר מרבע שעה — לפח. */
    fun forgetOldConversation() {
        val since = now() - CONVERSATION_WINDOW_MS
        stateManager.updateHostMemory { memory -> memory.copy(conversation = memory.conversation.filter { it.at >= since }) }
    }

    /** רגע מהערב — עכשיו, ומיד לקובץ. ריק — לא נרשם. */
    fun addMoment(what: String) {
        val clean = what.trim()
        if (clean.isEmpty()) return
        stateManager.updateHostMemory { it.copy(moments = it.moments + Moment(now(), clean)) }
        storage.saveMoments(stateManager.hostMemoryState.value.moments)
    }

    /** תור אחד בשיחה: מה נאמר לסוכן, ומה הוא ענה. */
    fun addConversation(input: ConversationLine, answer: ConversationLine) {
        stateManager.updateHostMemory { it.copy(conversation = it.conversation + input + answer) }
    }

    /** שורה אחת של המארח, בלי קלט לפניה — "טוב, לא משנה." כשקראו לו ולא ענו. */
    fun addHostLine(line: ConversationLine) {
        stateManager.updateHostMemory { it.copy(conversation = it.conversation + line) }
    }

    /** ההגרלה בחרה אותם — עוד פעם אחת לכל אחד. */
    fun markPicked(names: Collection<String>) {
        stateManager.updateHostMemory { memory ->
            memory.copy(players = memory.players.mapValues { (name, player) ->
                if (name in names) player.copy(picks = player.picks + 1) else player
            })
        }
        savePlayers()
    }

    fun countWakeUp() {
        stateManager.updateHostMemory { it.copy(clock = it.clock.copy(wakeCount = it.clock.wakeCount + 1)) }
        storage.saveClock(stateManager.hostMemoryState.value.clock)
    }

    /** טווח ההתעוררות מהפאנל: לפחות דקה, והמקסימום לא קטן מהמינימום. נשמר מיד. */
    fun setWakeRange(minMinutes: Int, maxMinutes: Int) {
        val min = minMinutes.coerceAtLeast(1)
        val max = maxMinutes.coerceAtLeast(min)
        stateManager.updateHostMemory { it.copy(clock = it.clock.copy(wakeMinMinutes = min, wakeMaxMinutes = max)) }
        storage.saveClock(stateManager.hostMemoryState.value.clock)
    }

    /** המתג במסך הערב: ההקשבה לחדר פועלת, או כבויה. */
    fun setRoomListening(on: Boolean) {
        stateManager.updateHostMemory { it.copy(clock = it.clock.copy(roomListening = on)) }
        storage.saveClock(stateManager.hostMemoryState.value.clock)
    }

    /** כל כמה דקות הסוכן המאזין עובר על מה שנשמע — לפחות דקה. */
    fun setRoomPassMinutes(minutes: Int) {
        stateManager.updateHostMemory { it.copy(clock = it.clock.copy(roomPassMinutes = minutes.coerceAtLeast(1))) }
        storage.saveClock(stateManager.hostMemoryState.value.clock)
    }

    /** "השכמה מהחדר כל ... דקות" במסך הערב: לפחות דקה. נשמר ב-party.json ותופס מהקריאה הבאה לכלי. */
    fun setRoomWakeMinutes(minutes: Int) {
        stateManager.updateHostMemory { it.copy(clock = it.clock.copy(roomWakeMinutes = minutes.coerceAtLeast(1))) }
        storage.saveClock(stateManager.hostMemoryState.value.clock)
    }

    /** "רגע לזכור כל ... דקות" במסך הערב: לפחות דקה. נשמר ב-party.json ותופס מהקריאה הבאה לכלי. */
    fun setRoomMomentMinutes(minutes: Int) {
        stateManager.updateHostMemory { it.copy(clock = it.clock.copy(roomMomentMinutes = minutes.coerceAtLeast(1))) }
        storage.saveClock(stateManager.hostMemoryState.value.clock)
    }

    fun setNextWake(at: Long) {
        stateManager.updateHostMemory { it.copy(clock = it.clock.copy(nextWakeAt = at)) }
        storage.saveClock(stateManager.hostMemoryState.value.clock)
    }

    /** שינוי בשחקן אחד, לפי שם — ומיד לקובץ. */
    private fun updatePlayer(name: String, change: (Player) -> Player) {
        stateManager.updateHostMemory { memory ->
            val player = memory.player(name) ?: return@updateHostMemory memory
            memory.copy(players = memory.players + (player.name to change(player)))
        }
        savePlayers()
    }

    private fun savePlayers() = storage.savePlayers(stateManager.hostMemoryState.value.players.values)
}

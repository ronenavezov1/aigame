package com.aigame.storage

import com.aigame.objects.PartyClock
import com.aigame.objects.Player
import com.aigame.state.HostMemoryState

// ============================================================
//  האחסון, מבחוץ: הקוד המשותף לא יודע איפה הזיכרון נשמר. במחשב —
//  קבצים בתיקייה data/ (services/storage). בבדיקות — בזיכרון.
// ============================================================

/** הזיכרון של המארח: שחקנים ושעון המסיבה. השיחה לא נשמרת. */
interface MemoryStore {
    fun load(): HostMemoryState

    fun savePlayers(players: Collection<Player>)

    fun saveClock(clock: PartyClock)
}

/** טביעות הקול של השחקנים, לפי שם. */
interface VoiceprintStore {
    fun load(): Map<String, List<Float>>

    fun save(voiceprints: Map<String, List<Float>>)
}

/** קבצים לפי שם יחסי — "last-recording.wav", "fillers/0.wav". */
interface DataFiles {
    fun exists(name: String): Boolean

    /** התוכן, או null אם אין קובץ כזה. */
    fun read(name: String): ByteArray?

    /** כותב (ודורס). יוצר את התיקיות בדרך. */
    fun write(name: String, bytes: ByteArray)
}

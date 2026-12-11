package com.aigame.storage

import com.aigame.objects.Moment
import com.aigame.objects.PartyClock
import com.aigame.objects.Player
import com.aigame.state.HostMemoryState

// ============================================================
//  האחסון, מבחוץ: הקוד המשותף לא יודע איפה הזיכרון נשמר. במחשב —
//  קבצים בתיקייה data/ (storage/). בבדיקות — בזיכרון.
// ============================================================

/** הזיכרון של המארח: שחקנים (עם טביעות הקול שלהם), שעון המסיבה, ורגעים מהערב. השיחה לא נשמרת. */
interface MemoryStore {
    fun load(): HostMemoryState

    fun savePlayers(players: Collection<Player>)

    fun saveClock(clock: PartyClock)

    fun saveMoments(moments: List<Moment>)
}

/** קבצים לפי שם יחסי — "last-recording.wav", "fillers/0.wav". */
interface DataFiles {
    fun exists(name: String): Boolean

    /** התוכן, או null אם אין קובץ כזה. */
    fun read(name: String): ByteArray?

    /** כותב (ודורס). יוצר את התיקיות בדרך. */
    fun write(name: String, bytes: ByteArray)
}

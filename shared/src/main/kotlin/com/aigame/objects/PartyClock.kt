package com.aigame.objects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** כל כמה דקות הסוכן המאזין עובר על מה שנשמע, כשלא נשמר אחרת. */
const val DEFAULT_ROOM_PASS_MINUTES = 5

// הזמנים של המסיבה. נשמר ב-party.json, כדי שהשעון המעורר ישרוד כיבוי.
@Serializable
data class PartyClock(
    @SerialName("התחלה") val startedAt: Long = System.currentTimeMillis(),
    // מתי הסוכן מתעורר מעצמו בפעם הבאה. null = עוד לא נקבע.
    @SerialName("התעוררות הבאה") val nextWakeAt: Long? = null,
    @SerialName("התעוררויות") val wakeCount: Int = 0,
    // הטווח שנשמר במסך הערב, בדקות. null = לא נשמר, וקובע הטווח מההגדרות.
    @SerialName("התעוררות מדקה") val wakeMinMinutes: Int? = null,
    @SerialName("התעוררות עד דקה") val wakeMaxMinutes: Int? = null,
    // ההקשבה לחדר: פועלת, או כבויה (מהמתג במסך הערב).
    @SerialName("הקשבה לחדר") val roomListening: Boolean = true,
    // כל כמה דקות הסוכן המאזין עובר על מה שנשמע. null = לא נשמר, וקובע DEFAULT_ROOM_PASS_MINUTES.
    @SerialName("סבב הקשבה כל דקות") val roomPassMinutes: Int? = null,
) {
    /** כל כמה דקות הסוכן המאזין עובר על מה שנשמע: מה שנשמר במסך הערב, ואם לא — 5. לפחות דקה, גם בקובץ שנערך ביד. */
    val roomPassMinutesOrDefault: Int get() = (roomPassMinutes ?: DEFAULT_ROOM_PASS_MINUTES).coerceAtLeast(1)

    /** הטווח שפועל: מה שנשמר בפאנל, ואם לא נשמר — [default]. */
    fun wakeSchedule(default: WakeSchedule): WakeSchedule =
        if (wakeMinMinutes != null && wakeMaxMinutes != null) WakeSchedule(wakeMinMinutes * 60_000L, wakeMaxMinutes * 60_000L)
        else default
}

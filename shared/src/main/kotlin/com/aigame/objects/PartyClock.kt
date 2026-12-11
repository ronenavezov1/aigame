package com.aigame.objects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// הזמנים של המסיבה. נשמר ב-party.json, כדי שהשעון המעורר ישרוד כיבוי.
@Serializable
data class PartyClock(
    @SerialName("התחלה") val startedAt: Long = System.currentTimeMillis(),
    // מתי הסוכן מתעורר מעצמו בפעם הבאה. null = עוד לא נקבע.
    @SerialName("התעוררות הבאה") val nextWakeAt: Long? = null,
    @SerialName("התעוררויות") val wakeCount: Int = 0,
    // הטווח שנשמר בפאנל הפיתוח, בדקות. null = לא נשמר, וקובע הטווח מההגדרות.
    @SerialName("התעוררות מדקה") val wakeMinMinutes: Int? = null,
    @SerialName("התעוררות עד דקה") val wakeMaxMinutes: Int? = null,
) {
    /** הטווח שפועל: מה שנשמר בפאנל, ואם לא נשמר — [default]. */
    fun wakeSchedule(default: WakeSchedule): WakeSchedule =
        if (wakeMinMinutes != null && wakeMaxMinutes != null) WakeSchedule(wakeMinMinutes * 60_000L, wakeMaxMinutes * 60_000L)
        else default
}

package com.aigame.objects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** כל כמה דקות הסוכן המאזין עובר על מה שנשמע, כשלא נשמר אחרת. */
const val DEFAULT_ROOM_PASS_MINUTES = 5

/** הסוכן המאזין מעיר את המארח לכל היותר פעם בכמה דקות, כשלא נשמר אחרת. פנייה ישירה אליו — בלי הגבלה. */
const val DEFAULT_ROOM_WAKE_MINUTES = 10

/** בין רגע לרגע שהסוכן המאזין שומר עוברות לפחות כמה דקות, כשלא נשמר אחרת — שהרגעים לא יתפוצצו. */
const val DEFAULT_ROOM_MOMENT_MINUTES = 3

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
    // הסוכן המאזין מעיר את המארח לכל היותר פעם בכמה דקות. null = לא נשמר, וקובע DEFAULT_ROOM_WAKE_MINUTES.
    @SerialName("השכמה מהחדר כל דקות") val roomWakeMinutes: Int? = null,
    // בין רגע לרגע שהסוכן המאזין שומר — לפחות כמה דקות. null = לא נשמר, וקובע DEFAULT_ROOM_MOMENT_MINUTES.
    @SerialName("רגע לזכור כל דקות") val roomMomentMinutes: Int? = null,
) {
    /** כל כמה דקות הסוכן המאזין עובר על מה שנשמע: מה שנשמר במסך הערב, ואם לא — 5. לפחות דקה, גם בקובץ שנערך ביד. */
    val roomPassMinutesOrDefault: Int get() = (roomPassMinutes ?: DEFAULT_ROOM_PASS_MINUTES).coerceAtLeast(1)

    /** כל כמה דקות לכל היותר הסוכן המאזין מעיר את המארח: מה שנשמר במסך הערב, ואם לא — 10. לפחות דקה. */
    val roomWakeMinutesOrDefault: Int get() = (roomWakeMinutes ?: DEFAULT_ROOM_WAKE_MINUTES).coerceAtLeast(1)

    /** כמה דקות לפחות בין רגע לרגע שהסוכן המאזין שומר: מה שנשמר במסך הערב, ואם לא — 3. לפחות דקה. */
    val roomMomentMinutesOrDefault: Int get() = (roomMomentMinutes ?: DEFAULT_ROOM_MOMENT_MINUTES).coerceAtLeast(1)

    /** הטווח שפועל: מה שנשמר בפאנל, ואם לא נשמר — [default]. */
    fun wakeSchedule(default: WakeSchedule): WakeSchedule =
        if (wakeMinMinutes != null && wakeMaxMinutes != null) WakeSchedule(wakeMinMinutes * 60_000L, wakeMaxMinutes * 60_000L)
        else default
}

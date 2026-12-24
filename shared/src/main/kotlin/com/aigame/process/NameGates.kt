package com.aigame.process

import com.aigame.objects.CallTiming
import com.aigame.state.AppStates

// ============================================================
//  השערים של הקריאה בשם — מקום אחד לשני התהליכים: WakeWordProcess לא
//  יוצר קריאה כשהוא לא פנוי, ו-HostProcess זורק קריאה שהוא כבר לא פנוי
//  לה. שער שמשתנה כאן — משתנה בשניהם, ולא קורה שאחד יוצר קריאה שהשני
//  זורק מיד.
//  קריאה בלבד (AppStates): לא תהליך, ולא כותב כלום.
//  מה ששייך רק לאחד מהם — שם, אחרי השערים האלה: WakeWordProcess בודק
//  גם שלא חושב / מדבר ושאין קריאה; HostProcess — שהקריאה עדיין מחכה.
// ============================================================

/**
 * למה אי אפשר לקרוא לו על השם שבקטע שהוקלט ב-[at]. null — פנוי.
 * ההד — לפי מתי הקטע הוקלט; כל השאר — לפי המצב עכשיו.
 */
internal fun AppStates.whyNotFreeForName(at: Long): String? {
    val mic = microphoneState.value
    val spokeUntil = hostState.value.spokeUntil
    return when {
        // לפי מתי הקטע הוקלט, לא מתי הגיע: גלאי שמפגר לא יעיר אותו על הקול (או ההד) של עצמו.
        spokeUntil != null && at < spokeUntil + CallTiming.NAME_ECHO_MS -> "השם הוקלט לפני שסיים לדבר, או בהד שאחריו"
        // ולפי עכשיו:
        !hostMemoryState.value.clock.roomListening -> "ההקשבה לחדר כבויה"
        mic.isListening -> "מחזיקים את הכפתור"
        mic.isUnderstanding -> "הקלטה בעיבוד"
        voiceprintState.value.enrolling != null -> "באמצע איתחול קול"
        else -> null
    }
}

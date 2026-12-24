package com.aigame.orchestrator

import com.aigame.state.HostMemoryState

/** wake_host שנדחה בסבב הקודם רק כי המארח לא היה פנוי: מה, למה, ולפני כמה דקות. */
data class MissedWake(val what: String, val why: String, val minutesAgo: Long)

/**
 * כל מה שהסוכן המאזין מקבל מבחוץ — ואין לו שום דבר אחר. את כל זה נותן RoomProcess,
 * שבונה את הסוכן בכל סבב: הזיכרון, הכתיבה אליו (ל-state ולקובץ), ה-LLM-ים, וההשכמה.
 */
interface RoomOrchestratorContext {
    /** הזיכרון העדכני — בכל קריאה מחדש. */
    val memory: HostMemoryState

    val llms: Llms

    /** השם של המארח — כדי לזהות שפנו אליו, או שמדברים עליו. */
    val hostName: String

    /** רגע מהערב — עם השעה של עכשיו. */
    fun addMoment(what: String)

    /** כמה דקות עברו מהרגע האחרון שנשמר. null = עוד אין רגעים הערב. */
    fun minutesSinceLastMoment(): Long?

    /** מה שלמדו על שחקן קיים. פרט ריק לא מוחק, והנוכחות לא משתנה. */
    fun updateCard(name: String, background: String, character: String)

    /** כמה דקות עברו מאז שהסוכן המאזין העיר את המארח. null = עוד לא העיר. */
    fun minutesSinceHostWoke(): Long?

    /**
     * אפשר להעיר אותו עכשיו: הוא ישן, אף אחד לא מחזיק את הכפתור ולא מחכה לתשובה,
     * וההקשבה לחדר דלוקה. לא פנוי — לא מעירים, ולא מחכים שיתפנה.
     */
    fun hostIsFree(): Boolean

    /** wake_host שנדחה בסבב הקודם רק כי המארח לא היה פנוי — הסוכן יכול לנסות שוב. null = אין. */
    val missedWake: MissedWake?

    /** wake_host נדחה רק כי המארח לא פנוי: נשמר לסבב הבא. רק האחרון — חדש מחליף את הקודם. */
    fun keepMissedWake(what: String, why: String)

    /** מעיר את המארח עכשיו: HostEvent.RoomNoticed(what). */
    fun wakeHost(what: String)
}

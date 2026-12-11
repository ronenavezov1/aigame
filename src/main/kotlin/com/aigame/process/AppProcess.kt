package com.aigame.process

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// ============================================================
//  תהליך: משהו שחי בלי מסך. מאזין ל-states ולאירועים, ומגיב.
//
//    start()   מפעיל את הלולאות (onStart). כשהוא חוזר — מי שנרשם
//              ב-UNDISPATCHED כבר מאזין, אז אפשר לשלוח לו מיד.
//    stop()    מבטל כל מה שהתהליך הפעיל. ה-scope עצמו נשאר חי.
//
//  Main מפעיל ועוצר. תהליך לא קורא לתהליך אחר — רק דרך states ואירועים.
// ============================================================

abstract class AppProcess(private val scope: CoroutineScope) {

    private var job: Job? = null

    fun start() {
        check(job == null) { "${this::class.simpleName} כבר רץ" }
        // UNDISPATCHED: onStart רץ עכשיו, לא "בהזדמנות הבאה" — ההרשמה קורית לפני ש-start חוזר.
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) { onStart() }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** כאן מפעילים את הלולאות. מי שמאזין לאירועים — עם CoroutineStart.UNDISPATCHED. */
    protected abstract fun CoroutineScope.onStart()
}

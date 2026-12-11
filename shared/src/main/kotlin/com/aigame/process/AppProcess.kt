package com.aigame.process

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("AppProcess")

// ============================================================
//  תהליך: משהו שחי בלי מסך. מאזין ל-states ולאירועים, ומגיב.
//
//    start()   מפעיל את הלולאות (onStart). כשהוא חוזר — מי שנרשם
//              ב-UNDISPATCHED כבר מאזין, אז אפשר לשלוח לו מיד.
//    stop()    מבטל כל מה שהתהליך הפעיל. ה-scope עצמו נשאר חי.
//
//  לולאה שנופלת נרשמת ביומן, ושאר הלולאות של התהליך ממשיכות לרוץ.
//
//  Main מפעיל ועוצר. תהליך לא קורא לתהליך אחר — רק דרך states ואירועים.
// ============================================================

abstract class AppProcess(private val scope: CoroutineScope) {

    private var job: Job? = null

    fun start() {
        val name = this::class.simpleName
        check(job == null) { "$name כבר רץ" }
        val onCrash = CoroutineExceptionHandler { _, e -> log.error("לולאה ב-{} נפלה", name, e) }
        // UNDISPATCHED: onStart רץ עכשיו, לא "בהזדמנות הבאה" — ההרשמה קורית לפני ש-start חוזר.
        // supervisorScope: לולאה שנופלת לא מבטלת את האחיות שלה.
        job = scope.launch(onCrash, start = CoroutineStart.UNDISPATCHED) { supervisorScope { onStart() } }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** כאן מפעילים את הלולאות. מי שמאזין לאירועים — עם CoroutineStart.UNDISPATCHED. */
    protected abstract fun CoroutineScope.onStart()
}

package com.aigame.process

import com.aigame.objects.WakeSchedule
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.state.AppStates
import com.aigame.state.HostState
import com.aigame.state.Phase
import com.aigame.util.clockText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import kotlin.random.Random

private val log = LoggerFactory.getLogger("WakeUpProcess")
// מינימום המתנה: אם המחשב היה כבוי והמועד עבר, לא קופצים ברגע שהחלון נפתח.
private const val GRACE_MS = 10_000L

// ישן, ואין קריאה. "ישן" לבד לא מספיק: מהשם ועד שהוא קם (התור של HostProcess) הוא עוד נראה ישן.
private val HostState.isAsleep get() = phase == Phase.SLEEPING && call == null

// הטווח שממנו מוגרל הזמן עד ההתעוררות הבאה.

// ============================================================
//  השעון המעורר: כל 5–10 דקות, בלי קשר לשיחות. הטווח — מה שנשמר בפאנל
//  הפיתוח, ואם לא נשמר, מההגדרות (.env). טווח חדש מגריל מחדש מיד.
//
//  שיחה לא מאפסת את הספירה. כשהזמן מגיע ומישהו באמצע שיחה איתו, או
//  שקראו לו בשם — מחכים שהשיחה (או הקריאה) תיגמר והוא יירדם (כמה שניות
//  של שקט), ורק אז קם. ככה הוא קם בקצב קבוע, ואף פעם לא קוטע מישהו באמצע.
//
//  המועד שמור בזיכרון (party.json): אחרי הפעלה מחדש ממשיכים ממנו.
// ============================================================

class WakeUpProcess(
    scope: CoroutineScope,
    private val states: AppStates,
    private val host: HostRepository,
    private val memory: MemoryRepository,
    private val schedule: WakeSchedule,
    private val random: Random = Random.Default,
) : AppProcess(scope) {

    override fun CoroutineScope.onStart() {
        launch { ringOnSchedule() }
        launch { redrawWhenTheRangeChanges() }
    }

    private suspend fun ringOnSchedule() {
        // המועד מההפעלה הקודמת, אם יש.
        var at = states.hostMemoryState.value.clock.nextWakeAt
            ?.also { log.info("ממשיך מההפעלה הקודמת: ההתעוררות הבאה ב-{}", clockText(it)) }
            ?: schedule()
        while (true) { // ההמתנה נעצרת ב-stop()
            // מחכים למועד — או לשינוי שלו: טווח חדש מהפאנל הגריל מועד חדש, ומחכים לו.
            val wait = (at - System.currentTimeMillis()).coerceAtLeast(GRACE_MS)
            val moved = withTimeoutOrNull(wait) { states.hostMemoryState.first { it.clock.nextWakeAt != at } }
            if (moved != null) {
                at = moved.clock.nextWakeAt ?: schedule()
                continue
            }
            // הזמן הגיע. מדברים איתו עכשיו, או שקראו לו בשם? מחכים שיסיים ויירדם — לא קם באמצע שיחה.
            if (!states.hostState.value.isAsleep) log.info("הזמן הגיע — מחכה שהשיחה תיגמר")
            states.hostState.first { it.isAsleep }
            log.info("הזמן הגיע — קם מעצמו")
            // הבאה נקבעת מעכשיו. שיחות לא יזיזו אותה.
            at = schedule()
            host.wakeNow()
        }
    }

    /** טווח חדש מהפאנל: מגרילים מחדש מיד, בלי לחכות למה שהוגרל מהטווח הקודם. */
    private suspend fun redrawWhenTheRangeChanges() {
        states.hostMemoryState
            .map { it.clock.wakeMinMinutes to it.clock.wakeMaxMinutes }
            .distinctUntilChanged()
            .drop(1) // הטווח שהיה כשהתחלנו
            .collect { (min, max) ->
                log.info("טווח התעוררות חדש: {}–{} דקות", min, max)
                schedule()
            }
    }

    /** ההתעוררות הבאה: בעוד זמן אקראי מעכשיו, בטווח שפועל. */
    private fun schedule(): Long {
        val range = states.hostMemoryState.value.clock.wakeSchedule(schedule)
        val at = System.currentTimeMillis() + random.nextLong(range.minMs, range.maxMs + 1)
        memory.setNextWake(at)
        log.info("ההתעוררות הבאה ב-{}", clockText(at))
        return at
    }
}

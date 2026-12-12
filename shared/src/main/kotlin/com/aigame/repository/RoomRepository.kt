package com.aigame.repository

import com.aigame.objects.HeardLine
import com.aigame.state.AppStateManager

// ============================================================
//  מה שנשמע בחדר. RoomProcess מוסיף כל חתיכה שתומללה, ולוקח הכל בסבב
//  של הסוכן המאזין. RAM בלבד — שום דבר מכאן לא נשמר לדיסק.
//
//    addHeard     חתיכה שתומללה, עם השעה של עכשיו
//    takeHeard    מה שנשמע מאז הסבב הקודם — ומתרוקן
//    clearHeard   ההקשבה כובתה: מה שעוד לא עבר לסוכן — נזרק
// ============================================================

class RoomRepository(
    private val stateManager: AppStateManager,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** ריק — לא נרשם. */
    fun addHeard(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        stateManager.updateRoom { it.copy(heard = it.heard + HeardLine(now(), clean)) }
    }

    fun takeHeard(): List<HeardLine> {
        var taken = emptyList<HeardLine>()
        stateManager.updateRoom {
            taken = it.heard
            it.copy(heard = emptyList())
        }
        return taken
    }

    fun clearHeard() {
        stateManager.updateRoom { it.copy(heard = emptyList()) }
    }
}

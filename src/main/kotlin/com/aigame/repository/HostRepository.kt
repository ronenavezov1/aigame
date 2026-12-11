package com.aigame.repository

import com.aigame.objects.HostEvent
import com.aigame.state.AppStateManager
import com.aigame.state.Phase

// ============================================================
//  הפקודות למארח. מה שהוא עושה איתן — HostProcess.
//
//      hear / wakeNow     הקלט — נכנס ל-events.hostEvents
//      speechFinished     המסך סיים להקריא
// ============================================================

class HostRepository(private val stateManager: AppStateManager) {

    /** טקסט מהפאנל — עובר בדיוק כמו משפט שנאמר במיקרופון. */
    fun hear(text: String) {
        val clean = text.trim()
        if (clean.isNotEmpty()) stateManager.events.addHostEvent(HostEvent.Heard(clean))
    }

    fun wakeNow() = stateManager.events.addHostEvent(HostEvent.WakeUp)

    /** המסך סיים להקריא — אפשר לעבור לאירוע הבא. */
    fun speechFinished() {
        stateManager.updateHost { if (it.phase == Phase.SPEAKING) it.copy(phase = Phase.AWAKE, utterance = null) else it }
    }
}

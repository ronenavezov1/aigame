package com.aigame.repository

import com.aigame.objects.HostEvent
import com.aigame.objects.SpeakerGuess
import com.aigame.state.AppStateManager
import com.aigame.state.Expression
import com.aigame.state.Phase
import com.aigame.state.Utterance

// ============================================================
//  המארח: כל שינוי במצב שלו, וכל קלט שמעיר אותו, עובר כאן.
//  מי מחליט מתי — HostProcess (ו-RecordingProcess / WakeUpProcess
//  לקלט). הם רק מאזינים וקוראים לכאן; הכתיבה עצמה — רק כאן.
//
//      hear / heardRecording / wakeNow    הקלט — נכנס ל-events.hostEvents
//      awake / fallAsleep                 ער / ישן
//      thinking / preparingToSpeak        המוח חושב, הקול בהכנה
//      speak / speechFinished             מדבר, והמסך סיים להקריא
// ============================================================

class HostRepository(private val stateManager: AppStateManager) {

    /** טקסט מהפאנל — עובר בדיוק כמו משפט שנאמר במיקרופון. */
    fun hear(text: String) {
        val clean = text.trim()
        if (clean.isNotEmpty()) stateManager.events.addHostEvent(HostEvent.Heard(clean))
    }

    /** מה שהמיקרופון שמע: טקסט — Heard, עם מי שזיהוי הקול חושב שדיבר; כלום — Misheard. */
    fun heardRecording(text: String?, speaker: SpeakerGuess?) {
        stateManager.events.addHostEvent(if (text.isNullOrBlank()) HostEvent.Misheard else HostEvent.Heard(text.trim(), speaker))
    }

    fun wakeNow() = stateManager.events.addHostEvent(HostEvent.WakeUp)

    /** הסוכן המאזין שמע משהו בחדר ששווה תגובה. */
    fun roomNoticed(what: String) = stateManager.events.addHostEvent(HostEvent.RoomNoticed(what))

    /** ער: מישהו התחיל לדבר איתו, או שתור נכשל והוא חוזר לעצמו. */
    fun awake() {
        stateManager.updateHost { it.copy(phase = Phase.AWAKE) }
    }

    /** חוזר לישון — רק אם הוא עדיין ער ולא באמצע משהו אחר. */
    fun fallAsleep() {
        stateManager.updateHost {
            if (it.phase == Phase.AWAKE) it.copy(phase = Phase.SLEEPING, expression = Expression.NEUTRAL, subtitle = null)
            else it
        }
    }

    /** המוח חושב. הכתובית הקודמת יורדת. */
    fun thinking() {
        stateManager.updateHost { it.copy(phase = Phase.THINKING, subtitle = null) }
    }

    /** הקול בהכנה: נראה חושב — אלא אם הוא כבר מדבר (משפט המתנה). */
    fun preparingToSpeak() {
        stateManager.updateHost { if (it.phase == Phase.SPEAKING) it else it.copy(phase = Phase.THINKING) }
    }

    /** מדבר: ההבעה, והמשפט — הכתובית והקול. המסך מקריא, ובסוף speechFinished. */
    fun speak(expression: Expression, utterance: Utterance) {
        stateManager.updateHost {
            it.copy(phase = Phase.SPEAKING, expression = expression, subtitle = utterance.text, utterance = utterance)
        }
    }

    /** המוח ענה — השגיאה הקודמת יורדת מהמסך. */
    fun brainAnswered() {
        stateManager.updateEnvironment { it.copy(brainError = null) }
    }

    /** המוח נכשל — רשת, מפתח, מכסה. ההודעה מוצגת על המסך. */
    fun brainFailed(message: String) {
        stateManager.updateEnvironment { it.copy(brainError = message) }
    }

    /** המסך סיים להקריא — אפשר לעבור לאירוע הבא. */
    fun speechFinished() {
        stateManager.updateHost { if (it.phase == Phase.SPEAKING) it.copy(phase = Phase.AWAKE, utterance = null) else it }
    }
}

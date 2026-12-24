package com.aigame.orchestrator

import com.aigame.objects.Group
import com.aigame.objects.Player
import com.aigame.objects.SpeakerGuess
import com.aigame.speech.SpeechStyle
import com.aigame.state.Expression

// ============================================================
//  תור אחד של HostOrchestrator: זיכרון + קלט → פלט. הסוכן לא זוכר
//  כלום בין תורות — מה שהוא החליט על המסך ועל הקול יוצא כאן, והמארח
//  (HostProcess) מיישם את זה.
// ============================================================

/** מה שקרה עכשיו. */
sealed interface HostInput {
    /**
     * מישהו לחץ על הכפתור ואמר את זה (או הקליד בפאנל). speaker — מה זיהוי הקול חושב.
     * toQuestion — הוא שאל שאלה והקשיב, וזה מה שנשמע: כנראה התשובה. handsFree — בלי כפתור, אז אולי זה סתם
     * דיבור בחדר, ומותר לו לשתוק.
     */
    data class Heard(
        val text: String,
        val speaker: SpeakerGuess? = null,
        val toQuestion: Boolean = false,
        val handsFree: Boolean = false,
    ) : HostInput

    /** הסוכן התעורר לבד. השחקנים כבר נבחרו בהגרלה; group — אם יצאה קבוצה. */
    data class WakeUp(val chosen: List<Player>, val group: Group? = null) : HostInput

    /** הסוכן המאזין העיר אותו: זה מה שקרה בחדר. */
    data class RoomNoticed(val what: String) : HostInput
}

/** מה שהסוכן החליט להגיד, ואיך. */
data class HostOutput(
    val speech: String,                         // מה שהוא אומר בקול
    val expression: Expression = Expression.NEUTRAL,
    val style: SpeechStyle = SpeechStyle(),     // איך להגיד: טון, ואיזה מודל קול
    val speaker: String? = null,                // מי דיבר, אם הסוכן תיקן את זיהוי הקול
    val awaitsAnswer: Boolean = false,          // שאל שאלה, ומחכה לתשובה עליה
    val silent: Boolean = false,                // מה ששמע לא היה תשובה ולא נאמר אליו — לא אומר כלום
)

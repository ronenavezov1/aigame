package com.aigame.objects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// הדוגמאות שאתה כותב לסוכן (src/main/resources): משימות, משפטים וסלנג באופי שלו, ומשפטי ההמתנה.
data class HostExamples(
    val tasks: List<TaskExample> = emptyList(),
    val style: StyleExamples = StyleExamples(),
    val fillers: FillerExamples = FillerExamples(),
)

// משימה לדוגמה — שורה ב-task-examples.json.
@Serializable
data class TaskExample(
    @SerialName("משימה") val text: String,
    // למי: מספר ("2" — מי שיצא, ועוד מישהו), מילים ("בן", "בת ובן" — הראשון הוא זה שהיא פונה אליו), או
    // קבוצה ("כל הבנים", "כל הבנות", "כולם").
    @SerialName("שחקנים") val players: String = "1",
    // נועזת — מיניות, מגע, מי נמשך למי. בלי הסימון: משימה רגילה. כמה מכל סוג — BOLD_PERCENT, ב-TaskInventorAgent.
    @SerialName("נועזת") val bold: Boolean = false,
) {
    /** אפשר לתת אותה למי שיצא — [chosen], או [group] — עם מי שנמצא עכשיו בחדר? */
    fun fits(chosen: List<Player>, group: Group?, present: List<Player>): Boolean {
        val who = players.trim()
        if (group != null || Group.parse(who) != null) return Group.parse(who) == group

        val genders = when (who) {
            "בן" -> listOf(Address.MALE)
            "בת" -> listOf(Address.FEMALE)
            "בן ובת" -> listOf(Address.MALE, Address.FEMALE)
            "בת ובן" -> listOf(Address.FEMALE, Address.MALE)
            else -> null
        }
        // לאחד: גם משימה לשניים, אם יש פה עם מי. לזוג: רק משימה לשניים.
        if (chosen.size == 1) {
            if (genders == null) return who.toIntOrNull()?.let { it <= present.size } == true
            return chosen.single().address == genders.first() && genders.all { gender -> present.any { it.address == gender } }
        }
        if (genders == null) return who.toIntOrNull() == chosen.size
        return genders.size == chosen.size && chosen.map { it.address }.toSet() == genders.toSet()
    }

    /** איך זה נקרא לסוכן: "לשחקן אחד", "ל-3 שחקנים", "כל הבנים". */
    val forWhom: String
        get() = players.trim().toIntOrNull()?.let { if (it == 1) "לשחקן אחד" else "ל-$it שחקנים" } ?: players.trim()
}

// איך הוא נשמע — style-examples.json. השם שלו קבוע בקוד: HOST_NAME.
@Serializable
data class StyleExamples(
    @SerialName("משפטים") val lines: List<String> = emptyList(),
    @SerialName("סלנג") val slang: List<String> = emptyList(),
)

// משפטי ההמתנה — filler-examples.json: מה הוא אומר מיד, בלי לחכות למוח, ובאיזה קול.
// כל משפט מוקלט פעם אחת ונשמר; משפט ששונה — מוקלט מחדש.
@Serializable
data class FillerExamples(
    // מיד כשמשחררים את הכפתור, בזמן שהמוח עוד חושב.
    @SerialName("בזמן שהוא חושב") val thinking: List<String> = emptyList(),
    // כשלא הובן כלום מההקלטה.
    @SerialName("כשלא הבין") val misheard: List<String> = emptyList(),
    // כשקוראים לו בשם (HOST_NAME) והוא ישן. ריק — "מה אתה רוצה??".
    @SerialName("כשקוראים לו") val called: List<String> = emptyList(),
    // כשקוראים לו בשם והוא כבר ער. ריק — "מה?".
    @SerialName("כשקוראים לו והוא ער") val calledAwake: List<String> = emptyList(),
    // קראו לו, והוא הקשיב — ואף אחד לא ענה. ריק — "טוב, לא משנה.".
    @SerialName("כשלא ענו לו") val nobodyAnswered: List<String> = emptyList(),
    // אחד הקולות: PUCK, FENRIR, CHARON_PRO. קול לא מוכר — PUCK.
    @SerialName("קול") val voice: String = "PUCK",
    // הוראת משחק קצרה באנגלית, למשל "dry and deadpan". ריק — טון רגיל.
    @SerialName("הקראה") val delivery: String = "",
)

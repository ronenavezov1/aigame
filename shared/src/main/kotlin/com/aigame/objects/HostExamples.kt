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
    // למי: מספר ("2"), או מילים ("כולם", "כל הבנים").
    @SerialName("שחקנים") val players: String = "1",
) {
    /** איך זה נקרא לסוכן: "לשחקן אחד", "ל-3 שחקנים", "כל הבנים". */
    val forWhom: String
        get() = players.trim().toIntOrNull()?.let { if (it == 1) "לשחקן אחד" else "ל-$it שחקנים" } ?: players.trim()
}

// מה השם שלו ואיך הוא נשמע — style-examples.json.
@Serializable
data class StyleExamples(
    // איך הוא קורא לעצמו, ואיך החבר'ה פונים אליו. רק כאן — בכל מקום אחר הוא נקרא מכאן.
    @SerialName("שם") val name: String = DEFAULT_HOST_NAME,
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
    // אחד הקולות: PUCK, FENRIR, CHARON_PRO. קול לא מוכר — PUCK.
    @SerialName("קול") val voice: String = "PUCK",
    // הוראת משחק קצרה באנגלית, למשל "dry and deadpan". ריק — טון רגיל.
    @SerialName("הקראה") val delivery: String = "",
)

/** אם בקובץ אין שם (או שהוא חסר או שבור) — ככה קוראים לו. */
const val DEFAULT_HOST_NAME = "המארח"

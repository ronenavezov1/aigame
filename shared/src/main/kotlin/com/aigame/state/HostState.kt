package com.aigame.state

// מה שהמארח עושה ומראה עכשיו. ב-RAM בלבד — אין טעם להתעורר באמצע משפט שנקטע.
data class HostState(
    val phase: Phase = Phase.SLEEPING,
    val expression: Expression = Expression.NEUTRAL,
    // מה שכתוב על המסך
    val subtitle: String? = null,
    // המשפט שהמסך צריך להקריא עכשיו. null = המארח לא מדבר.
    val utterance: Utterance? = null,
    // קראו לו בשם, או שהוא שאל שאלה — מהרגע הזה ועד שסיים לענות. null = אין קריאה.
    val call: Call? = null,
    // מתי סיים לדבר בפעם האחרונה. לחלונות ההד, ולזרוק קריאה שנשמעה לפני שסיים. null = עוד לא דיבר.
    val spokeUntil: Long? = null,
)

/**
 * קריאה אחת: מקשיבים בלי ידיים לתשובה של מישהו. [at] — מתי נשמע השם, וגם המזהה של הקריאה: כל פונקציה
 * ב-HostRepository מקבלת אותו, ומשנה רק את הקריאה הזו.
 * [question] — לא קראו לו: הוא שואל שאלה, ומקשיב לתשובה. אותם שלבים, ו-[at] הוא מתי התחיל לשאול.
 */
data class Call(val at: Long, val stage: CallStage, val question: Boolean = false) {
    fun isIn(at: Long, stage: CallStage) = this.at == at && this.stage == stage
}

// לכל שלב בעלים אחד, שתמיד מעביר אותו הלאה או סוגר את הקריאה.
enum class CallStage {
    CALLED,    // השם נשמע (או שהוא שואל), והוא עוד לא סיים לדבר. של HostProcess.
    LISTENING, // סיים את המשפט; מקשיב, ומחכה לתשובה. של WakeWordProcess.
    ANSWERING, // התשובה (או "לא ענו") הגיעה; חושב ואומר. של HostProcess.
}

/**
 * משפט אחד של המארח: הטקסט, והאודיו שלו (null = אין קול, רק כתובית).
 * לא data class בכוונה — כל משפט הוא אובייקט חדש, גם כשהטקסט חוזר על עצמו,
 * וככה המסך יודע שצריך להקריא שוב.
 */
class Utterance(val text: String, val audio: ByteArray?)

enum class Phase {
    SLEEPING, // עיניים סגורות. מחכה לכפתור או להתעוררות.
    AWAKE,    // ער, לא עושה כלום. חוזר לישון אחרי כמה שניות.
    THINKING,
    SPEAKING,
}

// ההבעות שהמארח יכול לבחור לעצמו. השמות הם מה שהמודל רואה.
enum class Expression {
    NEUTRAL,
    HAPPY,
    LAUGHING,
    EVIL,
    SUSPICIOUS,
    SURPRISED,
    BORED;

    companion object {
        fun parse(text: String): Expression? = entries.firstOrNull { it.name.equals(text.trim(), ignoreCase = true) }
    }
}

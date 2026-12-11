package com.aigame.brain

import com.aigame.objects.Ability
import com.aigame.objects.Player
import com.aigame.objects.Task
import com.aigame.state.HostMemoryState

// ============================================================
//  המוח, מבחוץ: הקוד המשותף לא יודע שיש Claude, סוכן או ספרייה.
//  הוא שולח קלט וזיכרון, ומקבל פלט. המימוש — ב-orchestrator/
//  (OrchestratorBrain), כי הספרייה של הסוכן קיימת רק ב-JVM.
// ============================================================

interface Brain {
    /** יש מוח (יש מפתח). בלעדיו המארח אומר משפט קבוע. */
    val isConfigured: Boolean

    /** תור אחד: קלט → פלט. נכשל — [BrainException]. ביטול עובר הלאה כמו שהוא. */
    suspend fun think(input: HostInput, memory: AgentMemory): HostOutput

    /** מנתח השחקנים: מעדכן רקע ואופי של [name]. נכשל — [BrainException]. */
    suspend fun profile(name: String, memory: AgentMemory)
}

/** מה המוח רואה מהזיכרון, ומה מותר לו לכתוב בו. כל כתיבה — ל-state ולקובץ. */
interface AgentMemory {
    /** הזיכרון העדכני — בכל קריאה מחדש. */
    val memory: HostMemoryState

    /** שחקן חדש, או עדכון של שחקן קיים לפי שם. */
    fun addPlayer(player: Player)

    /** משימה (גם קנס): אצל כל שחקן שקיבל אותה. */
    fun addTask(task: Task)

    /** פרס: יכולת מיוחדת לשחקן. */
    fun grantAbility(player: String, ability: Ability)

    /** השחקן השתמש ביכולת — היא נמחקת ממנו. false = אין לו אותה. */
    fun useAbility(player: String, ability: Ability): Boolean
}

/** למה המוח לא ענה. */
sealed interface BrainError {
    /** המודל סירב — בטיחות, או פלט שלא עבר בדיקה. */
    data object Refused : BrainError

    /** הסוכן לא סיים בזמן. */
    data object Slow : BrainError

    /** השירות נכשל — רשת, מפתח, מכסה. ההודעה מוצגת על המסך. */
    data class Failed(val message: String) : BrainError
}

class BrainException(val error: BrainError) : Exception(error.toString())

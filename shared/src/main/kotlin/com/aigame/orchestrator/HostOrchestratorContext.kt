package com.aigame.orchestrator

import com.aigame.objects.Ability
import com.aigame.objects.Address
import com.aigame.objects.HostExamples
import com.aigame.objects.Player
import com.aigame.objects.Task
import com.aigame.state.HostMemoryState

/**
 * כל מה שהסוכן מקבל מבחוץ — ואין לו שום דבר אחר. הוא רץ כמו בארגז חול:
 * בלי גישה לקבצים, ל-state או לעולם. את כל זה נותן HostProcess, שבונה את
 * הסוכן בכל תור: הזיכרון, הכתיבה אליו (ל-state ולקובץ), ה-LLM-ים והדוגמאות.
 */
interface HostOrchestratorContext {
    /** הזיכרון העדכני — בכל קריאה מחדש. */
    val memory: HostMemoryState

    /** שחקן חדש, או עדכון של שחקן קיים לפי שם. */
    fun addPlayer(player: Player)

    /** מה שלמדו על שחקן קיים. פרט ריק (או פנייה לא ידועה) לא מוחק, והנוכחות לא משתנה. */
    fun updateCard(name: String, background: String, character: String, address: Address = Address.UNKNOWN)

    /** השחקן הגיע, או הלך. */
    fun setPresent(player: String, present: Boolean)

    /** משימה (גם קנס): אצל כל שחקן שקיבל אותה. */
    fun addTask(task: Task)

    /** פרס: יכולת מיוחדת לשחקן. */
    fun grantAbility(player: String, ability: Ability)

    /** השחקן השתמש ביכולת — היא נמחקת ממנו. false = אין לו אותה. */
    fun useAbility(player: String, ability: Ability): Boolean

    val llms: Llms

    /** המשימות מהדוגמאות שכבר ניתנו מילה במילה — כדי לא לחזור עליהן הערב. */
    val givenExamples: MutableSet<String>

    /** הדוגמאות שכתבת לו: השם שלו, משימות, ומשפטים וסלנג באופי שלו. */
    val examples: HostExamples
}

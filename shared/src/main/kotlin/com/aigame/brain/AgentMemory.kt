package com.aigame.brain

import com.aigame.objects.Ability
import com.aigame.objects.Player
import com.aigame.objects.Task
import com.aigame.state.HostMemoryState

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

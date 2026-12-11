package com.aigame.objects

import kotlin.random.Random

// ============================================================
//  ההגרלה: מי מקבל משימה כשהמארח קם מעצמו.
//
//  פעם בעשר — קבוצה: כל הבנים, כל הבנות, או כולם. אחרת, כמו
//  תמיד: מי שנבחר הכי מעט, ולפעמים זוג.
// ============================================================

/** כמה פעמים מתוך 100 יוצאת קבוצה. */
const val GROUP_PERCENT = 10

/** כמה פעמים מתוך 100 (כשלא יצאה קבוצה) יוצא זוג. */
const val PAIR_PERCENT = 30

/** קבוצה שאפשר להגריל. השם כמו בדוגמאות למשימות (`task-examples.json`). */
enum class Group(val hebrew: String) {
    BOYS("כל הבנים"),
    GIRLS("כל הבנות"),
    EVERYONE("כולם");

    companion object {
        /** לפי השם, כמו שהסוכן כותב אותו. לא קבוצה — null. */
        fun parse(text: String): Group? = entries.firstOrNull { it.hebrew == text.trim() }
    }
}

/** מי מבין הנוכחים בקבוצה. מי שהפנייה שלו "לא ידוע" — רק ב"כולם". */
fun Group.members(present: List<Player>): List<Player> = when (this) {
    Group.BOYS -> present.filter { it.address == Address.MALE }
    Group.GIRLS -> present.filter { it.address == Address.FEMALE }
    Group.EVERYONE -> present
}

/** מה שיצא בהגרלה: השחקנים, והקבוצה אם יצאה קבוצה. */
data class Draw(val players: List<Player>, val group: Group? = null)

/**
 * מגריל מבין הנוכחים. קבוצה — רק אם יש בה לפחות 2. בלי קבוצה: מי שנבחר הכי מעט קודם,
 * ובין שווים — אקראי.
 */
fun drawPlayers(
    present: List<Player>,
    random: Random,
    groupPercent: Int = GROUP_PERCENT,
    pairPercent: Int = PAIR_PERCENT,
): Draw {
    val groups = Group.entries.filter { it.members(present).size >= 2 }
    if (groups.isNotEmpty() && random.nextInt(100) < groupPercent) {
        val group = groups.random(random)
        return Draw(group.members(present), group)
    }
    val count = if (present.size >= 2 && random.nextInt(100) < pairPercent) 2 else 1
    return Draw(present.shuffled(random).sortedBy { it.picks }.take(count))
}

package com.aigame.orchestrator

import com.aiagent.lib.agent.AgentConfig
import com.aiagent.lib.agent.AiAgent
import com.aiagent.lib.agent.Tool
import com.aiagent.lib.llm.LlmClient
import com.aiagent.lib.llm.ModelTier
import com.aigame.objects.Group
import com.aigame.objects.Player
import com.aigame.objects.members
import com.aigame.objects.TaskExample
import kotlin.random.Random

// ============================================================
//  תת-סוכן: ממציא משימות.
//
//  הסוכן הראשי שואל "משימה לרוני ולדנה" (invent_task), ומקבל משימה אחת.
//  לפעמים (EXAMPLE_PERCENT) — ממש אחת מהדוגמאות שכתבת, שמתאימה למי שיצא
//  ועוד לא ניתנה. אחרת — מהממציא: בסגנון של הדוגמאות ובאותה רמת תעוזה.
//  את הניסוח בקול ואת הרישום (create_task) עושה הסוכן הראשי.
//
//  את המודל והדרגה בוחר HostOrchestrator.
// ============================================================

/** כמה פעמים מתוך 100 המשימה היא ממש אחת מהדוגמאות, ולא המצאה. */
private const val EXAMPLE_PERCENT = 40

internal class TaskInventorAgent(
    private val context: HostOrchestratorContext,
    private val llm: LlmClient,
    private val tier: ModelTier,
) {
    /** @param direction דוגמה אחת ככיוון להמצאה — אחרת הוא חוזר שוב ושוב לאותו רעיון. null — אין מתאימה. */
    suspend fun run(players: List<Player>, group: Group? = null, direction: String? = null): String {
        val agent = AiAgent(
            AgentConfig(
                agentId = "task-inventor",
                llmClient = llm,
                tier = tier,
                systemPrompt = PROMPT + examples(context.examples.tasks),
                timeoutMs = 30_000,
                maxDepth = 1,
            )
        )
        return agent.processInput(input(players, group, direction)).trim()
    }

    private fun input(players: List<Player>, group: Group?, direction: String?): String = buildString {
        appendLine(if (group == null) "משימה ל-${players.size} שחקנים:" else "משימה ל${group.hebrew} (${players.size} שחקנים):")
        players.forEach { p ->
            appendLine("- ${p.name} (פנייה: ${p.address.hebrew})")
            if (p.background.isNotBlank()) appendLine("  רקע: ${p.background}")
            if (p.character.isNotBlank()) appendLine("  אופי: ${p.character}")
            if (p.tasks.isNotEmpty()) appendLine("  כבר קיבל: ${p.tasks.joinToString("; ")}")
        }
        // כדי שתהיה עם מי: משימה בין בן לבת צריכה לדעת מי עוד פה.
        val others = context.memory.present.filterNot { other -> players.any { it.name == other.name } }
        if (others.isNotEmpty()) appendLine("עוד בחדר: ${others.joinToString { nameAndAddress(it) }}")
        val given = others.flatMap { it.tasks }.distinct()
        if (given.isNotEmpty()) appendLine("כבר ניתנו הערב לאחרים: ${given.joinToString("; ")}")
        if (direction != null) appendLine("הפעם בכיוון הזה, אבל משימה אחרת: $direction")
    }

    private fun examples(tasks: List<TaskExample>): String =
        if (tasks.isEmpty()) "" else "\n\nהדוגמאות — הסגנון ורמת התעוזה שלך. תמציא חדשה כמוהן, לא להעתיק:" + tasks.joinToString("") { "\n- ${it.forWhom}: ${it.text}" }

    private companion object {
        val PROMPT = """
            אתה ממציא משימות לערב משחקי שתייה של רווקים ורווקות — חברים, כולם מבוגרים, שבאו לפלרטט, להביך אחד את
            השני ולהתפרע. אתה לא מדבר עם אף אחד — רק מחזיר משימה אחת.
            - נועזת כמו הדוגמאות: מגע, נשיקות, פלרטוט, וידויים, מי נמשך למי, שתייה מהגוף של מישהו. הן גם הגבול — לא
              עדין מהן, ולא מעבר להן.
            - בין בן לבת, כשיש בחדר עם מי. אפשר לנקוב בשם של מי שנמצא פה.
            - לא מעפנות: לא הצגות, לא נאומים, לא שיעורים, לא פנטומימה, לא חידונים, ולא "תעשה כאילו אתה שף".
            - לא לבנות את המשימה על המקצוע או על הרקע. הם שם רק כדי שלא תיתן משהו שלא מתאים: מי שכתוב עליו שהוא
              בזוגיות, או שביקש גבול — כבד את זה.
            - משפט אחד או שניים, ברור מי עושה מה, ואפשר לבצע עכשיו בסלון.
            - תמיד יש מחיר: מי שלא מעז שותה צ'ייסר — גם מי שהמשימה נעשית איתו או עליו.
            - לא משימה שכבר ניתנה הערב, למי שלא יהיה, ולא כמעט אותה.
            החזר רק את המשימה, בלי הקדמה.
        """.trimIndent()
    }
}

/** הכלי שהסוכן הראשי רואה: invent_task — ומאחוריו התת-סוכן. */
internal class InventTaskTool(
    private val context: HostOrchestratorContext,
    private val inventor: TaskInventorAgent,
    private val random: Random,
) : Tool {

    override val name = "invent_task"

    override val description =
        "מביא משימה לשחקנים, בסגנון של הערב. מחזיר משימה אחת — " +
            "אתה מנסח אותה בסגנון שלך, ורושם עם create_task."

    override val parameters = mapOf(
        "players" to "למי: שמות של שחקנים רשומים, מופרדים בפסיק — או קבוצה אחת: " +
            Group.entries.joinToString { it.hebrew } + ".",
    )

    override suspend fun execute(args: Map<String, Any>): String {
        val text = args["players"]?.toString().orEmpty()
        // קבוצה: החברים שלה מבין הנוכחים — כמו בהגרלה. אחרת: שמות.
        val group = Group.parse(text)
        val players = group?.members(context.memory.present)
            ?: text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { context.memory.player(it) }
        if (players.isEmpty()) return "אין שחקנים כאלה. הרשומים: ${context.memory.players.keys.joinToString()}"

        val example = nextExample(players, group) ?: return inventor.run(players, group)
        if (random.nextInt(100) >= EXAMPLE_PERCENT) return inventor.run(players, group, direction = example)
        context.givenExamples += example
        return "$example\n(תן בדיוק אותה: רק התאם את השמות והפנייה למי שנמצא פה, ותגיד בסגנון שלך. אל תרכך ואל תחליף.)"
    }

    /** דוגמה אקראית שמתאימה למי שיצא, ועוד לא ניתנה הערב. null — אין דוגמה שמתאימה. */
    private fun nextExample(players: List<Player>, group: Group?): String? {
        val fitting = context.examples.tasks.filter { it.fits(players, group, context.memory.present) }.map { it.text }
        // כל מה שמתאים כבר ניתן — מתחילים מחדש.
        if (context.givenExamples.containsAll(fitting)) context.givenExamples.removeAll(fitting.toSet())
        return (fitting - context.givenExamples).randomOrNull(random)
    }
}

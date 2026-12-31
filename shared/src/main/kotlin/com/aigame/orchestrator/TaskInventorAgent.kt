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
//  קודם הגרלה: נועזת או רגילה (BOLD_PERCENT) — הערב הוא גם וגם, והמודל לבד הולך תמיד לנועזת.
//  לפעמים (EXAMPLE_PERCENT) — ממש אחת מהדוגמאות שכתבת, שמתאימה למי שיצא
//  ועוד לא ניתנה. אחרת — מהממציא, שרואה רק דוגמאות מהסוג שיצא.
//  את הניסוח בקול ואת הרישום (create_task) עושה הסוכן הראשי.
//
//  את המודל והדרגה בוחר HostOrchestrator.
// ============================================================

/** כמה פעמים מתוך 100 המשימה היא ממש אחת מהדוגמאות, ולא המצאה. */
private const val EXAMPLE_PERCENT = 40

/** כמה משימות מתוך 100 הן נועזות. השאר רגילות: מצחיקות, מביכות, תחרויות. */
private const val BOLD_PERCENT = 40

internal class TaskInventorAgent(
    private val context: HostOrchestratorContext,
    private val llm: LlmClient,
    private val tier: ModelTier,
) {
    /**
     * @param bold נועזת או רגילה.
     * @param direction דוגמה אחת ככיוון להמצאה — אחרת הוא חוזר שוב ושוב לאותו רעיון. null — אין מתאימה.
     */
    suspend fun run(players: List<Player>, group: Group? = null, bold: Boolean, direction: String? = null): String {
        val agent = AiAgent(
            AgentConfig(
                agentId = "task-inventor",
                llmClient = llm,
                tier = tier,
                systemPrompt = prompt(bold) + examples(context.examples.tasks.filter { it.bold == bold }),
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
        if (tasks.isEmpty()) "" else "\n\nהדוגמאות — הסגנון שלך. תמציא חדשה כמוהן, לא להעתיק:" + tasks.joinToString("") { "\n- ${it.forWhom}: ${it.text}" }

    private companion object {
        val BOLD = """
            - הפעם נועזת, כמו הדוגמאות: מגע, נשיקות, פלרטוט, וידויים, מי נמשך למי, שתייה מהגוף של מישהו. הן גם
              הגבול — לא עדין מהן, ולא מעבר להן.
            - בין בן לבת, כשיש בחדר עם מי. אפשר לנקוב בשם של מי שנמצא פה.
        """.trimIndent()

        val REGULAR = """
            - הפעם רגילה, כמו הדוגמאות: מעניינת, מצחיקה ומביכה. כזו שמגלים בה משהו על מישהו, או ששני אנשים נתקעים בה
              זה מול זה: וידוי, שקר שצריך לתפוס, הצבעה של כולם על מישהו, מה באמת חושבים אחד על השני, עקיצה הדדית, חוק
              שמישהו חייב לשמור עד התור הבא.
            - בלי שום דבר מיני: לא נשיקות, לא מגע אינטימי, לא פלרטוט, לא מי נמשך למי, לא דייטים ולא אקסים. גם לא
              ברמז. ובכל זאת חצופה — משהו שלא נעים לעשות או לספר, ולכולם כיף לראות.
            - אפשר לנקוב בשם של מי שנמצא פה.
        """.trimIndent()

        fun prompt(bold: Boolean) = """
            אתה ממציא משימות לערב משחקי שתייה של רווקים ורווקות — חברים, כולם מבוגרים, שבאו לצחוק, להביך אחד את
            השני ולהתפרע. אתה לא מדבר עם אף אחד — רק מחזיר משימה אחת.
        """.trimIndent() + "\n" + (if (bold) BOLD else REGULAR) + "\n" + """
            - לא מעפנות: לא הצגות, לא נאומים, לא שיעורים, לא פנטומימה, לא חידונים, ולא "תעשה כאילו אתה שף".
            - לא תרגילי כושר ושיווי משקל: לא להחזיק קוביית קרח ביד, לא לעמוד או לקפוץ על רגל אחת, לא מי מחזיק יותר זמן.
            - בלי הטלפון: לא להתקשר, לא לשלוח או להקריא הודעות, ולא להעלות שום דבר לרשתות.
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
        "מביא משימה לשחקנים, בסגנון של הערב — פעם נועזת ופעם רגילה. מחזיר משימה אחת — " +
            "אתה מנסח אותה בסגנון שלך, ורושם עם create_task."

    override val parameters = mapOf(
        "players" to "למי: שמות של שחקנים רשומים, מופרדים בפסיק — או קבוצה אחת: " +
            Group.entries.joinToString { it.hebrew } + ".",
        "kind" to "רק אם ביקשו ממך במפורש: $BOLD | $REGULAR. אחרת ריק — יש הגרלה, שהערב יהיה גם וגם.",
    )

    override suspend fun execute(args: Map<String, Any>): String {
        val text = args["players"]?.toString().orEmpty()
        // קבוצה: החברים שלה מבין הנוכחים — כמו בהגרלה. אחרת: שמות.
        val group = Group.parse(text)
        val players = group?.members(context.memory.present)
            ?: text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { context.memory.player(it) }
        if (players.isEmpty()) return "אין שחקנים כאלה. הרשומים: ${context.memory.players.keys.joinToString()}"

        val bold = when (args["kind"]?.toString()?.trim()) {
            BOLD -> true
            REGULAR -> false
            else -> random.nextInt(100) < BOLD_PERCENT
        }
        val example = nextExample(players, group, bold) ?: return inventor.run(players, group, bold)
        if (random.nextInt(100) >= EXAMPLE_PERCENT) return inventor.run(players, group, bold, direction = example)
        context.givenExamples += example
        return "$example\n(תן בדיוק אותה: רק התאם את השמות והפנייה למי שנמצא פה, ותגיד בסגנון שלך. אל תרכך, אל תחליף, ואל תוסיף לה מיניות שאין בה.)"
    }

    /** דוגמה אקראית מהסוג שיצא, שמתאימה לשחקנים ועוד לא ניתנה הערב. null — אין דוגמה שמתאימה. */
    private fun nextExample(players: List<Player>, group: Group?, bold: Boolean): String? {
        val fitting = context.examples.tasks.filter { it.bold == bold && it.fits(players, group, context.memory.present) }.map { it.text }
        // כל מה שמתאים כבר ניתן — מתחילים מחדש.
        if (context.givenExamples.containsAll(fitting)) context.givenExamples.removeAll(fitting.toSet())
        return (fitting - context.givenExamples).randomOrNull(random)
    }

    private companion object {
        const val BOLD = "נועזת"
        const val REGULAR = "רגילה"
    }
}

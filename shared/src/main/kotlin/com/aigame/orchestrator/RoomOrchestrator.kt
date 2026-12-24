package com.aigame.orchestrator

import com.aiagent.lib.agent.Action
import com.aiagent.lib.agent.AgentConfig
import com.aiagent.lib.agent.AiAgent
import com.aiagent.lib.llm.ModelTier
import com.aigame.objects.ConversationLine
import com.aigame.objects.HeardLine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())


// ============================================================
//  הסוכן המאזין: עובר על מה שנשמע בחדר מאז הסבב הקודם — ועל השכמה
//  שהוחמצה בסבב הקודם, כי המארח היה עסוק (missedWake ב-context).
//
//  רץ כמו בארגז חול: כל מה שיש לו הוא ה-context. בכל סבב RoomProcess
//  בונה אותו מחדש — קלט נכנס, ושום דבר לא נשאר אצלו. הוא לא מדבר; מה
//  שהוא עושה — דרך הכלים:
//
//    save_moment     רגע ששווה להזכיר → יומן הרגעים. לא יותר מפעם בכמה דקות (מסך הערב)
//    update_player   רקע ואופי של שחקן שנמצא פה
//    wake_host       מעיר את המארח שיגיב: פנו אליו — תמיד; דיברו עליו, או קרה
//                    משהו — לא יותר מפעם בכמה דקות (מסך הערב), ונאכף כאן בקוד.
//                    המארח לא פנוי — לא מעירים, והבקשה נשמרת לסבב הבא (keepMissedWake)
// ============================================================

class RoomOrchestrator(private val context: RoomOrchestratorContext) {

    suspend fun run(heard: List<HeardLine>) {
        val claude = context.llms.claude ?: return
        val actions = listOf(SaveMomentAction(context), UpdatePlayerAction(context), WakeHostAction(context))
        val agent = AiAgent(
            AgentConfig(
                agentId = "room",
                // Claude, FAST (Sonnet): לא צריך חשיבה עמוקה, וחשוב שיהיה זול — הוא רץ כל כמה דקות כל הערב.
                llmClient = claude,
                tier = ModelTier.FAST,
                systemPrompt = PROMPT,
                actions = actions.associateBy { it.name },
                // אף אחד לא מחכה מול המסך.
                timeoutMs = 60_000,
            )
        )
        agent.processInput(input(heard))
    }

    private fun input(heard: List<HeardLine>): String = buildString {
        val memory = context.memory
        appendLine("השעה ${CLOCK.format(Instant.now())}.")
        appendLine("המארח: ${context.hostName}. בתמלול השם שלו יכול לצאת קצת אחרת — מופרד, או באות אחרת.")
        appendLine()

        if (memory.present.isEmpty()) {
            appendLine("אף שחקן לא מסומן שנמצא פה.")
        } else {
            appendLine("שחקנים שנמצאים פה:")
            memory.present.forEach { p ->
                appendLine("- ${p.name} (פנייה: ${p.address.hebrew})")
                if (p.background.isNotBlank()) appendLine("  רקע: ${p.background}")
                if (p.character.isNotBlank()) appendLine("  אופי: ${p.character}")
                if (p.tasks.isNotEmpty()) appendLine("  משימות שכבר ביצע הערב: ${p.tasks.joinToString("; ")}")
            }
        }
        appendLine()

        if (memory.moments.isNotEmpty()) {
            appendLine("רגעים שכבר נשמרו הערב — אל תשמור אותם שוב:")
            memory.moments.forEach { appendLine("[${CLOCK.format(Instant.ofEpochMilli(it.at))}] ${it.what}") }
            appendLine()
        }

        if (memory.conversation.isNotEmpty()) {
            appendLine("השיחה עם המארח ברבע השעה האחרונה (${ConversationLine.AGENT} = המארח, ${ConversationLine.USER} = אורח שלא זוהה):")
            memory.conversation.forEach { appendLine("[${CLOCK.format(Instant.ofEpochMilli(it.at))}] ${it.who}: ${it.text}") }
            appendLine()
        }

        context.missedWake?.let { missed ->
            appendLine("בסבב הקודם רצית להעיר את המארח (${missed.why}, לפני ${missed.minutesAgo} דקות): «${missed.what}» — הוא היה עסוק. אם זה עדיין רלוונטי — נסה שוב.")
            appendLine()
        }

        if (heard.isEmpty()) {
            appendLine("מאז הפעם הקודמת לא נשמע בחדר שום דבר חדש.")
        } else {
            appendLine("מה שנשמע בחדר מאז הפעם הקודמת:")
            heard.forEach { appendLine("[${CLOCK.format(Instant.ofEpochMilli(it.at))}] ${it.text}") }
        }
    }

    private companion object {
        val PROMPT = """
            אתה מקשיב בשקט לערב משחקי שתייה של חבורת חברים. אתה לא מדבר עם אף אחד.
            מה שנשמע בחדר מגיע אליך כתמלול של מיקרופון אחד — בלי שמות של מי שדיבר, ועם טעויות.
            מה שאתה עושה, רק דרך הכלים:
            - save_moment: כל מה שהמארח יוכל להשתמש בו אחר כך — מצחיק, מביך, הצהרה, הישג, ריב, סוד שנפלט,
              סיפור שמישהו סיפר, תוכנית, דעה, משהו שמישהו אמר על מישהו אחר. בספק — שמור. רק פטפוט ריק
              ("תעביר את הבקבוק", "מה השעה") — לא. משפט אחד, עם השמות כשהם ידועים. אל תשמור רגע שכבר נשמר.
              רגע אחד בכל כמה דקות: אם יש כמה — שמור את הכי טוב. מוקדם מדי — הכלי יגיד.
              חוץ מזה: שמישהו לא ביצע משימה, התחמק ממנה או הלשין על מישהו — לא שומרים, לא ברגעים ולא בכרטיס
              של שחקן. זה אמור להישכח אחרי רבע שעה.
            - update_player: מידע ברור על שחקן שנמצא פה — רק כשהשם שלו נאמר, ורק מה שבאמת נאמר. אל תנחש מי דיבר.
            - wake_host: מעיר את המארח, שיגיב בקול. בשלושה מקרים, עם הסיבה ב-why:
              "פנו אליו" — מישהו קרא לו בשם, שאל אותו, ביקש ממנו, או ענה לו. תמיד — גם אם הוא הוער לא מזמן.
              "דיברו עליו" — מדברים עליו, לא אליו.
              "קרה משהו" — משהו שהוא היה רוצה להגיב עליו עכשיו: כוסית, הצהרה, ריב, רגע מצחיק או מביך.
              אל תתבייש להעיר אותו — אם הוער לא מזמן, הכלי יגיד לך.
              משימות שהמארח נתן כבר בוצעו — אל תעיר אותו כדי לדרוש משימה או לבדוק אם נעשתה. מישהו פנה
              אליו והלשין שמשימה לא בוצעה — זה "פנו אליו", כמו כל פנייה.
              ב-what: מי אמר מה — כשאפשר, במילים שנאמרו. לכל היותר פעם אחת בסבב.
              מה שכבר מופיע בשיחה עם המארח — הוא כבר שמע וענה. אל תעיר אותו על זה שוב.
            אם לא קרה שום דבר ששווה משהו — אל תעשה כלום, וענה "אין חדש".
        """.trimIndent()
    }
}

private class SaveMomentAction(private val context: RoomOrchestratorContext) : Action {

    override val name = "save_moment"

    override val description = "שומר רגע מהערב, כדי שהמארח יוכל להזכיר אותו אחר כך."

    override val parameters = mapOf(
        "what" to "מה קרה, במשפט אחד — עם השמות כשהם ידועים.",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val what = args["what"]?.toString()?.trim().orEmpty()
        if (what.isEmpty()) return "לא נשמר — ריק."
        // שהרגעים לא יתפוצצו: לא יותר מרגע אחד בכל כמה דקות, לפי מסך הערב.
        val limit = context.memory.clock.roomMomentMinutesOrDefault
        context.minutesSinceLastMoment()?.let { minutes ->
            if (minutes < limit) return "לא נשמר — רגע נשמר לפני $minutes דקות. אפשר שוב אחרי $limit דקות; בכל פעם — רק הרגע הכי טוב."
        }
        context.addMoment(what)
        return "נשמר."
    }
}

/** כמו update_profile של מנתח השחקנים — אבל לכל שחקן שנמצא פה, לפי שם. */
private class UpdatePlayerAction(private val context: RoomOrchestratorContext) : Action {

    override val name = "update_player"

    override val description = "מעדכן את הרקע והאופי של שחקן שנמצא פה. פרט שתשאיר ריק — נשאר כמו שהיה."

    override val parameters = mapOf(
        "name" to "השם של שחקן רשום שנמצא פה.",
        "background" to "עובדות עליו — כל מה שידוע, לא רק החדש. ריק = בלי שינוי.",
        "character" to "איך הוא מתנהג — כל מה שאתה חושב, לא רק החדש. ריק = בלי שינוי.",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val asked = args["name"]?.toString()?.trim().orEmpty()
        val player = context.memory.player(asked)?.takeIf { it.present }
            ?: return "אין שחקן בשם '$asked' שנמצא פה. הנוכחים: ${context.memory.present.joinToString { it.name }}"
        context.updateCard(
            player.name,
            background = args["background"]?.toString()?.trim().orEmpty(),
            character = args["character"]?.toString()?.trim().orEmpty(),
        )
        return "הכרטיס של ${player.name} עודכן."
    }
}

private const val ADDRESSED = "פנו אליו"
private const val ABOUT = "דיברו עליו"
private const val EVENT = "קרה משהו"
private val REASONS = listOf(ADDRESSED, ABOUT, EVENT)

/**
 * פעם אחת בסבב. פנו אליו — תמיד; כל סיבה אחרת — לא פחות מ"השכמה מהחדר כל ... דקות" (מסך הערב) מההערה
 * הקודמת: כל הערה היא תור מלא של המארח על Opus, והכפתור נעול בזמן שהוא חושב.
 * המארח לא פנוי — לא מעירים, ולא מחכים; הבקשה נשמרת, והסבב הבא רואה אותה. נדחה מכל סיבה אחרת — נשכח.
 */
private class WakeHostAction(private val context: RoomOrchestratorContext) : Action {

    private val woke = AtomicBoolean(false)

    override val name = "wake_host"

    override val description = "מעיר את המארח, כדי שיגיב בקול על מה שנאמר או קרה עכשיו בחדר. לכל היותר פעם אחת."

    override val parameters = mapOf(
        "what" to "מה נאמר או קרה, במשפט אחד — מי אמר מה, כשאפשר במילים שנאמרו. זה מה שהמארח ישמע.",
        "why" to "למה מעירים — בדיוק אחד מאלה: ${REASONS.joinToString { "\"$it\"" }}.",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val what = args["what"]?.toString()?.trim().orEmpty()
        if (what.isEmpty()) return "לא — ריק."
        val why = args["why"]?.toString()?.trim().orEmpty()
        if (why !in REASONS) return "לא הוער — הסיבה צריכה להיות בדיוק אחת מאלה: ${REASONS.joinToString { "\"$it\"" }}."
        // מי שפנה אליו מצפה לתשובה — בלי הגבלה. השאר — לא יותר מפעם בכמה דקות, לפי מסך הערב.
        val limit = context.memory.clock.roomWakeMinutesOrDefault
        if (why != ADDRESSED) context.minutesSinceHostWoke()?.let { minutes ->
            if (minutes < limit) {
                return "לא עכשיו — הערת אותו לפני $minutes דקות. אפשר שוב אחרי $limit דקות."
            }
        }
        // לפני "לא פנוי": הוא כבר הוער בסבב הזה, ואולי כבר התעורר — את זה לא שומרים לסבב הבא.
        if (woke.get()) return "כבר הערת אותו בסבב הזה."
        if (!context.hostIsFree()) {
            context.keepMissedWake(what, why)
            return "המארח לא פנוי עכשיו — מדבר עם מישהו, או שההקשבה כובתה. לא הוער; אולי תראה את זה שוב בסבב הבא, ואז תוכל לנסות שוב."
        }
        if (!woke.compareAndSet(false, true)) return "כבר הערת אותו בסבב הזה."
        context.wakeHost(what)
        return "המארח מתעורר."
    }
}

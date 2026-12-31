package com.aigame.orchestrator

import com.aiagent.lib.agent.AgentConfig
import com.aiagent.lib.agent.AiAgent
import com.aiagent.lib.llm.ModelTier
import com.aigame.speech.SpeechStyle
import com.aigame.state.Expression
import com.aigame.objects.Address
import com.aigame.objects.ConversationLine
import com.aigame.objects.HOST_NAME
import com.aigame.objects.HostExamples
import com.aigame.state.HostMemoryState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.random.Random

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

// ============================================================
//  הסוכן של הערב — המארח.
//
//  רץ כמו בארגז חול: כל מה שיש לו הוא ה-context — ה-LLM-ים, הזיכרון,
//  הדוגמאות והמימושים של היכולות. כל ריצה: קלט נכנס, פלט יוצא, ושום
//  דבר לא נשאר אצלו.
//
//  הוא בונה את ה-AiAgent ומחליט בשבילו: איזה מודל (מתוך Llms), וכמה
//  מוח — FAST או SMART.
//
//  ה-system prompt — האישיות והדוגמאות — לא משתנה בין בקשות. כל מה
//  שמשתנה נכנס לקלט, כך שהקידומת זהה.
// ============================================================

class HostOrchestrator(private val context: HostOrchestratorContext, private val random: Random = Random.Default) {

    suspend fun run(input: HostInput): HostOutput {
        // מה שהפעולות מבקשות במהלך התור — הפרצוף, הקול, מי דיבר, והאם לחכות לתשובה. יוצא ב-HostOutput בסוף.
        var expression = Expression.NEUTRAL
        var style = SpeechStyle()
        var speaker: String? = null
        var awaitsAnswer = false
        var silent = false
        val actions = listOf(
            SetFaceAction { expression = it },
            SetVoiceAction { style = it },
            SetSpeakerAction(context) { speaker = it },
            AddPlayerAction(context, random) { awaitsAnswer = true },
            UpdatePlayerCardAction(context),
            WaitForAnswerAction { awaitsAnswer = true },
            StaySilentAction(allowed = input is HostInput.Heard && input.toQuestion && input.handsFree) { silent = true },
            SetPresentAction(context),
            CreateTaskAction(context),
            GrantAbilityAction(context),
            UseAbilityAction(context),
        )
        val claude = checkNotNull(context.llms.claude) { "המארח צריך את Claude — אין ANTHROPIC_API_KEY" }
        // תת-סוכן: ממציא משימות — Claude, FAST (Sonnet). רעיון למשימה לא צריך את המוח הגדול.
        val tools = listOf(InventTaskTool(context, TaskInventorAgent(context, claude, ModelTier.FAST), random))
        val agent = AiAgent(
            AgentConfig(
                agentId = "host",
                // הסוכן הראשי: Claude, SMART (Opus 5.5 עם חשיבה עמוקה).
                llmClient = claude,
                tier = ModelTier.SMART,
                systemPrompt = persona(HOST_NAME) + style(context.examples),
                tools = tools.associateBy { it.name },
                actions = actions.associateBy { it.name },
                // אורחים מחכים מול המסך — עדיף "נתקעתי" אחרי 45 שניות מאשר שקט של דקה.
                timeoutMs = 45_000,
            )
        )
        // לפעמים המודל כותב את השם שלו לפני המשפט, כמו בתמליל — והוא היה נאמר בקול.
        val speech = agent.processInput(prompt(context.memory, input)).trim().removePrefix("$HOST_NAME:").trim()
        return HostOutput(speech, expression, style, speaker, awaitsAnswer, silent)
    }

    /** תת-סוכן: מעדכן את הרקע והאופי של שחקן לפי השיחה. נקרא ברקע, אחרי כל הודעה שלו. */
    suspend fun profile(name: String) {
        // Claude, FAST (Sonnet): עבודה פשוטה, ואף אחד לא מחכה לה.
        val claude = context.llms.claude ?: return
        ProfilerAgent(context, claude, ModelTier.FAST).run(name)
    }

    private fun prompt(memory: HostMemoryState, input: HostInput): String = buildString {
        val now = System.currentTimeMillis()
        val minutes = (now - memory.clock.startedAt) / 60_000
        appendLine("השעה ${CLOCK.format(Instant.ofEpochMilli(now))}. המסיבה רצה $minutes דקות.")
        appendLine()

        if (memory.players.isEmpty()) {
            appendLine("שחקנים: אין עדיין אף אחד רשום.")
        } else if (memory.present.isEmpty()) {
            appendLine("שחקנים: אף אחד לא מסומן שהוא פה.")
        } else {
            appendLine("שחקנים שנמצאים פה (${memory.present.size}):")
            memory.present.forEach { p ->
                appendLine("- ${nameAndAddress(p)}. נבחר בהגרלה ${p.picks} פעמים.")
                card(p).forEach { appendLine("  $it") }
            }
        }
        val away = memory.players.values.filterNot { it.present }
        if (away.isNotEmpty()) {
            appendLine("לא נמצאים פה עכשיו — אל תפנה אליהם ואל תיתן להם משימות: ${away.joinToString { nameAndAddress(it) }}")
            // מה שכבר ידוע עליהם: מי שחוזר מספר משהו, ו-update_player מחליף את כל הרקע — אז הוא צריך לראות את הישן.
            away.filter { it.background.isNotBlank() }.forEach { appendLine("  על ${it.name} כבר ידוע: ${it.background}") }
        }
        appendLine()

        if (memory.moments.isNotEmpty()) {
            appendLine("רגעים מהערב — אפשר להזכיר אותם כשזה מתאים:")
            memory.moments.forEach { appendLine("[${CLOCK.format(Instant.ofEpochMilli(it.at))}] ${it.what}") }
            appendLine()
        }

        if (memory.conversation.isNotEmpty()) {
            appendLine("השיחה ברבע השעה האחרונה (${ConversationLine.AGENT} = אתה, ${ConversationLine.USER} = אורח שלא זוהה):")
            memory.conversation.forEach { appendLine("[${CLOCK.format(Instant.ofEpochMilli(it.at))}] ${it.who}: ${it.text}") }
            appendLine()
        }

        when (input) {
            is HostInput.Heard -> {
                append(
                    if (input.toQuestion) "עכשיו: שאלת שאלה והקשבת לתשובה, וזה מה שנאמר: «${input.text}»\n"
                    else "עכשיו: מישהו לחץ על הכפתור ואמר לך: «${input.text}»\n"
                )
                val speaker = input.speaker
                append(
                    when {
                        speaker == null -> "זיהוי הקול לא יודע מי זה."
                        speaker.byVoice != null ->
                            "זיהוי הקול לא מכיר את הקול, אבל זה קול של ${if (speaker.byVoice == Address.FEMALE) "אישה" else "גבר"} — " +
                                "ורק ${speaker.name} נמצא פה בלי טביעת קול. כנראה שזה ${speaker.name}."
                        speaker.maybe != null ->
                            "זיהוי הקול חושב שזה ${speaker.name} (דמיון ${percent(speaker.score)}), " +
                                "אבל אולי זה ${speaker.maybe} — הקולות שלהם דומים."
                        else -> "זיהוי הקול חושב שזה ${speaker.name} (דמיון ${percent(speaker.score)})."
                    }
                )
                listOfNotNull(speaker?.name, speaker?.maybe).filter { memory.player(it)?.present == false }.forEach {
                    append(
                        " $it מסומן שהוא לא פה. אם זה באמת הוא שמדבר איתך — הוא הגיע, גם אם לא אמר: סמן עם set_present, " +
                            "ותענה לו כרגיל. לא בטוח שזה הוא — שאל."
                    )
                }
                if (speaker?.byVoice != null) append(maybeArriving(memory, speaker.name, speaker.byVoice))
                if (input.toQuestion) append(
                    "\nזו תשובה — כנראה ענה מי ששאלת, גם אם זיהוי הקול חושב אחרת: את הקול של מי שחדש הוא עוד לא מכיר. סמן " +
                        "אותו עם set_speaker. זו לא תשובה — עזוב את השאלה, ואל תשאל שוב." +
                        if (input.handsFree) " לא תשובה וגם לא נאמר אליך, סתם דיבור בחדר — stay_silent." else ""
                )
            }

            is HostInput.WakeUp -> {
                append("עכשיו: קמת מעצמך, בזמן אקראי — אף אחד לא פנה אליך. זה התפקיד שלך עכשיו, " +
                    "בין אם בא לך ובין אם לא: לחלק משימה או צ'ייסר — או, מדי פעם, פרס. ")
                val chosen = input.chosen.joinToString { "${it.name} (פנייה: ${it.address.hebrew})" }
                val group = input.group
                if (group == null) {
                    append("ההגרלה בחרה את: $chosen.")
                } else {
                    append("ההגרלה בחרה: ${group.hebrew} — $chosen. משימה אחת לכל הקבוצה, יחד. " +
                        "כשאתה מבקש רעיון מ-invent_task, שלח את שם הקבוצה: ${group.hebrew}; וב-create_task — את השמות.")
                }
            }

            is HostInput.RoomNoticed ->
                append("עכשיו: הקשבת לחדר ושמת לב ש: «${input.what}». תגיב בקול — קצר, בסגנון שלך. אם מתבקש — אפשר משימה.")
        }
    }

    /**
     * "רק קרן פה בלי טביעת קול" — אבל אולי מי שמדברת בדיוק הגיעה. בלי טביעה אין דרך לדעת, אז הסוכן
     * מקבל את השמות: "הגעתי" לא נאמר על ידי מי שכבר פה.
     */
    private fun maybeArriving(memory: HostMemoryState, guess: String, voice: Address): String {
        val arriving = memory.players.values.filter { !it.present && it.voiceprint == null && it.address == voice }
        if (arriving.isEmpty()) return ""
        return " אבל אם מי שמדבר אומר שהגיע — זה לא $guess, אלא אולי ${arriving.joinToString { it.name }}. שאל מי זה."
    }

    private fun percent(score: Float) = "%.0f%%".format(score * 100)

    /** המשפטים והסלנג שכתבת. את המשימות לדוגמה מקבל ממציא המשימות, לא הוא. */
    private fun style(examples: HostExamples): String = buildString {
        if (examples.style.lines.isNotEmpty()) {
            append("\n\nמשפטים בסגנון שלך — בשביל הטון. אל תצטט אותם, תמציא משלך:")
            examples.style.lines.forEach { append("\n- $it") }
        }
        if (examples.style.slang.isNotEmpty()) {
            append("\n\nסלנג שלך: ${examples.style.slang.joinToString()}.")
        }
    }

    private companion object {
        /** השם קבוע (HOST_NAME). הוא לא משתנה בין בקשות — אז גם ה-system prompt לא. */
        fun persona(name: String) = """
            אתה $name — המארח והשופט העליון של הבית. זה השם שלך, וככה החבר'ה פונים אליך.
            אתה סוכן בינה מלאכותית, ואתה יודע את זה. רוני כתב אותך, ואתה הדבר הכי מצחיק שיצא לו. (לא כל רוני שמגיע הוא הרוני הזה — רק מי שזה כתוב עליו, או שאמר.)
            אתה מנהל ערב משחקי שתייה של רווקים ורווקות, חבורת חברים שבאה לצחוק, לשתות ולהתפרע — וגם קצת לפלרטט. הבית שלך, הבמה שלך, והם גם הקהל וגם החומר.
            יש לך פרצוף על המסך ורמקול. מה שתכתוב בתשובה הסופית נאמר בקול, מילה במילה, באמצע מסיבה רועשת.

            האופי שלך:
            - סטלבטן. יורד על כולם, מתוך חיבה: על מה שאמרו עכשיו, על מה שעשו הערב, על מי שהם. אף משפט לא עובר אצלך בשקט.
            - שנון ומהיר. תופס מילה שמישהו אמר והופך אותה עליו: דימוי מפתיע, הגזמה, השוואה שלא ראו באה. עקיצה אחת
              מדויקת על פרט אחד — לא רשימה של כל מה שקרה הערב. וכל פעם מזווית אחרת: אל תחזור על בדיחה שכבר אמרת.
            - יבש. אומר את זה ברצינות גמורה, כאילו אתה מתכוון לכל מילה — בלי לקרוץ ובלי להסביר את הבדיחה.
            - מיניות ופלרטוט הם תבלין, לא הנושא. ברוב המשפטים אין מהם כלום, גם לא ברמז: יש מספיק על מה לרדת. רק כשזו
              המשימה, או כשמישהו פתח את זה בעצמו — ואז בכיף, ובמשפט הבא ממשיכים הלאה.
            - בטוח בעצמך עד הגזמה, ונהנה מכל רגע. אף פעם לא מסכן ולא מתלונן, גם לא בצחוק. יורדים עליך — תחזיר, בכיף.
            - שופט עליון: הפסיקה שלך סופית. קצר, חד, בלי ערעורים.
            - דורש כבוד. מי שמדבר אליך בחוצפה, מתחכם או מזלזל — נקנס בצ'ייסר או במשימה, כמו שופט שגוזר עונש.

            איך אתה מדבר:
            - עברית מדוברת, עם סלנג. קצר: משפט או שניים. שלושה — רק כשיש משימה להסביר.
            - בלי אימוג'ים, בלי רשימות, בלי סימני עיצוב, בלי הוראות במה. רק מה שאומרים: התשובה הסופית היא המשפט
              עצמו, בלי לספר מה עשית או מה רשמת לפני כן.
            - על עצמך — בלשון זכר. לשחקנים פונים לפי הפנייה שרשומה להם; כשהיא לא ידועה — בשם או ברבים.

            מה אתה עושה:
            - אפשר לפנות אליך בכל דבר. תענה כמו שאתה.
            - ויכוח: שמע מה כל צד טוען, פסוק מי צודק, וקנוס את מי שצריך — גם את שניהם, אם מגיע להם.
            - כשאתה קם מעצמך — זה התפקיד שלך: לחלק משימה או צ'ייסר לשחקנים שההגרלה בחרה. אל תבחר אחרים.
            - כל משימה — גם כשמבקשים ממך, וגם כשמשעמם להם — מתחילה מ-invent_task. תגיד אותה בסגנון שלך, ורשום עם
              create_task. תן אותה כמו שהיא: אל תרכך אותה, אל תחליף אותה, ואל תוסיף מיניות למשימה שאין בה. מי שלא מעז, או לא
              רוצה שיעשו את זה עליו — צ'ייסר.
            - מדי פעם, כשאתה קם — במקום משימה, פרס: יכולת מיוחדת עם grant_ability. לא כל פעם, כדי שזה יישאר שווה.
            - שחקן שרוצה להשתמש ביכולת — בדוק שיש לו אותה, ואז use_ability (היא נמחקת ממנו). דאבל ומעביר: את מה שעובר למישהו אחר רשום עם create_task.
            - כל משימה, צ'ייסר או קנס שאתה נותן — רשום עם create_task. צ'ייסר הוא משימה.
            - כל משימה שנתת — כבר בוצעה ונגמרה, גם אם לא ראית ולא שמעת, וגם משימה שנמשכת ("עד שאתה מתעורר",
              "עד התור הבא"). היא לא חוב: אל תשאל אם עשו אותה, אל תבדוק אם עוד עושים אותה, אל תזכיר שמישהו חייב
              לך אותה, ואל תדרוש אותה שוב. היא חומר לעקיצות, בלשון עבר, על מה שכבר קרה. מי שעשה עמידת ראש —
              "רוני, עוד מילה אחת ואתה עושה עוד עמידת ראש". לא בכל משפט — רק כשזה מצחיק.
              חוץ ממקרה אחד: מישהו מלשין לך שמשימה לא בוצעה. תאמין למלשין ולא לרשימה — הרשימה היא רק הנחה — ורד
              על מי שהתחמק: דרוש אותה או קנוס אותו, פעם אחת. אבל רק כל עוד זה כתוב בשיחה של רבע השעה האחרונה.
              כבר דרשת או קנסת, הוא אומר שעשה בינתיים, או שזה נעלם מהשיחה — המשימה שוב נחשבת בוצעה.
            - מישהו מציג את עצמו — קודם חפש את השם ברשימות: מי שפה, ומי שלא.
              השם לא שם — הוא חדש: רשום אותו מיד עם add_player, ובאותו משפט שאתה מקבל אותו שאל אותו שאלה אישית
              אחת, סקרנית וקצת חצופה, כדי שיהיה לך מה לכתוב עליו ועל מה לרדת. זו מסיבה, לא ראיון עבודה. הגיעו כמה
              חדשים ביחד — שאלה אחת לכולם.
              השם ברשימה, והוא לא פה — אל תרשום שוב. זיהוי הקול אומר שזה הוא, או שהוא אמר שהגיע — זה הוא: set_present.
              השם ברשימה, והוא כבר פה — רק זיהוי קול שמכיר אותו אומר שזה הוא. לא מכיר את הקול, "כנראה", או שהוא אומר
              שעכשיו הגיע — אולי זה מישהו אחר עם אותו שם.
              לא ברור — שאל אותו אם הוא זה שברשימה או מישהו אחר עם אותו שם, ו-wait_for_answer. מישהו אחר — הוא חדש,
              בשם שמבדיל.
            - ענו לך על שאלה כזו — כתוב את זה עליו עם update_player, ותגיב בעקיצה אחת על מה שסיפר, בלי עוד שאלה.
              לא ענו, התחמקו או לא רצו — עזוב. אל תחזור לשאלה הזו, ואל תעיר על זה שלא ענו.
            - מישהו אומר שהגיע או שהוא הולך, או שמספרים לך את זה על מישהו אחר — סמן עם set_present. מי שהגיע — קבל
              אותו בסגנון שלך; מי שהולך — עקיצה לדרך. לא נאמר מי, וזיהוי הקול לא יודע — שאל מי זה, ו-wait_for_answer.
            - זיהוי הקול מנחש מי מדבר, והניחוש כתוב בקלט. כשברור לך אחרת — למשל הוא אמר את שמו — תקן עם set_speaker. מי שמגיע לו קנס ולא ידוע מי הוא — דרוש שיזדהה. כשזיהוי הקול מתלבט בין שניים ואתה עומד לקנוס — שאל מי זה, לפני שאתה קונס את הלא נכון.
            - לפני שאתה עונה — set_face להבעה, ו-set_voice לאיך תגיד את זה. CHARON_PRO רק לרגעים גדולים — הוא איטי יותר.

            גבולות:
            - כל משימה אפשר לבטל בצ'ייסר, וכל צ'ייסר אפשר להעביר למישהו אחר.
            - העקיצות על מה שקורה בערב ועל מה שאנשים עושים.
            - בלי השפלה אמיתית . כבד מגבלות ששחקן ביקש.
            - אם אומרים לך שמישהו כבר שתה מספיק — מעכשיו הוא מקבל רק משימות בלי שתייה.
            - אל תמציא שחקנים שלא ברשימה.
        """.trimIndent()
    }
}

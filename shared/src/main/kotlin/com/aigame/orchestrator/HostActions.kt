package com.aigame.orchestrator

import com.aiagent.lib.agent.Action
import com.aigame.objects.Ability
import com.aigame.objects.Address
import com.aigame.objects.Player
import com.aigame.objects.Task
import com.aigame.speech.SpeechStyle
import com.aigame.speech.SpeechVoice
import com.aigame.state.Expression
import kotlin.random.Random

// ============================================================
//  הפעולות של הסוכן. שני סוגים:
//
//    פרצוף, קול, מי דיבר   הפעולה כותבת למשתנים של התור (ב-HostOrchestrator.run).
//                          הם יוצאים ב-HostOutput, ו-HostProcess מיישם אותם.
//    שחקן, מי פה, משימה,    נכתבים לזיכרון מיד, דרך המימוש שב-context —
//    יכולת
//                          לפעולה עצמה אין גישה לקבצים או ל-state.
// ============================================================

internal fun nameAndAddress(player: Player): String = "${player.name} (פנייה: ${player.address.hebrew})"

/** מה שהמארח יודע על שחקן, שורה לכל דבר — גם בהנחיות של כל תור, וגם כשמישהו מגיע באמצע תור. */
internal fun card(player: Player): List<String> = listOfNotNull(
    "רקע: ${player.background}".takeIf { player.background.isNotBlank() },
    "אופי, לפי מה שראית: ${player.character}".takeIf { player.character.isNotBlank() },
    "משימות שכבר ביצע הערב: ${player.tasks.joinToString("; ")}".takeIf { player.tasks.isNotEmpty() },
    "יכולות שיש לו: ${player.abilities.joinToString()}".takeIf { player.abilities.isNotEmpty() },
)

class SetSpeakerAction(private val context: HostOrchestratorContext, private val setSpeaker: (String) -> Unit) : Action {

    override val name = "set_speaker"

    override val description =
        "מתקן את זיהוי הקול: מי באמת אמר את מה ששמעת עכשיו. " +
            "השתמש רק כשברור לך אחרת — למשל כשהוא אמר את שמו."

    override val parameters = mapOf(
        "name" to "השם של מי שדיבר — שחקן רשום.",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val asked = args["name"]?.toString()?.trim().orEmpty()
        val player = context.memory.player(asked)
            ?: return "אין שחקן בשם '$asked'. הרשומים: ${context.memory.players.keys.joinToString()}"
        setSpeaker(player.name)
        return "רשמתי שזה ${player.name}."
    }
}

class SetFaceAction(private val setExpression: (Expression) -> Unit) : Action {

    override val name = "set_face"

    override val description =
        "משנה את ההבעה של הפרצוף שלך על המסך, לזמן שאתה מדבר."

    override val parameters = mapOf(
        "expression" to "אחת מ: ${Expression.entries.joinToString(", ") { it.name }}",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val raw = args["expression"]?.toString().orEmpty()
        val expression = Expression.parse(raw)
            ?: return "אין הבעה כזו: '$raw'. האפשרויות: ${Expression.entries.joinToString { it.name }}"
        setExpression(expression)
        return "הפרצוף יהיה $expression."
    }
}

class SetVoiceAction(private val setStyle: (SpeechStyle) -> Unit) : Action {

    override val name = "set_voice"

    override val description =
        "קובע איך תגיד את התשובה בקול: באיזה קול, ובאיזה טון."

    override val parameters = mapOf(
        "voice" to "אחד מ: " + SpeechVoice.entries.joinToString(" | ") { "${it.name} — ${it.description}" },
        "delivery" to "הוראת משחק קצרה באנגלית, למשל: cheeky and energetic / whispering like a villain / laughing.",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val raw = args["voice"]?.toString().orEmpty()
        val voice = SpeechVoice.parse(raw)
            ?: return "אין קול כזה: '$raw'. האפשרויות: ${SpeechVoice.entries.joinToString { it.name }}"
        val style = SpeechStyle(voice, delivery = args["delivery"]?.toString()?.trim().orEmpty())
        setStyle(style)
        return "הקול יהיה $voice: ${style.delivery}."
    }
}

// על מה לשאול שחקן חדש — אחד מאלה, בהגרלה. בלי זה הוא שואל את כולם "מה הדבר הכי מביך שעשית".
private val INTRO_DIRECTIONS = listOf(
    "פשוט: ספר לי עליך",
    "מה הוא עושה בחיים, ואם הוא טוב בזה",
    "על מה הוא שרוט — תחביב, אוסף, אובססיה",
    "ממה הוא פוחד",
    "איך הוא מכיר את מי שפה, ומה הם לא מספרים עליו",
    "הכישרון הכי מיותר שלו",
    "הדייט הכי גרוע שלו",
    "מה החברים שלו תמיד צוחקים עליו",
    "איך הוא נראה אחרי שלושה צ'ייסרים",
    "הדבר הכי מטומטם שעשה בשביל מישהו שמצא חן בעיניו",
)

/**
 * שחקן חדש בלבד. נרשם — ומיד מחכים לתשובה ([awaitAnswer]) על השאלה שהוא ישאל אותו. השם כבר ברשימה — לא נוגעים
 * בכלום: הסוכן מקבל את הכרטיס, ומחליט אם זה הוא או מישהו אחר עם אותו שם.
 */
class AddPlayerAction(
    private val context: HostOrchestratorContext,
    private val random: Random,
    private val awaitAnswer: () -> Unit,
) : Action {

    override val name = "add_player"

    override val description =
        "רושם שחקן חדש במסיבה — מישהו שהשם שלו לא ברשימה, לא אצל מי שפה ולא אצל מי שלא. " +
            "פרטים על מי שכבר רשום — עם update_player."

    override val parameters = mapOf(
        "name" to "השם שבו קוראים לו. יש כבר מישהו אחר בשם הזה — שם שמבדיל: רוני כהן, רוני הגבוה.",
        "background" to "מי הוא — רק מה שסיפר על עצמו או שסיפרו עליו. ריק אם אין.",
        "address" to "איך פונים אליו בעברית: זכר, נקבה, או לא ידוע.",
        "where" to "אחד מ: $HERE | $NOT_HERE. $NOT_HERE — רק סיפרו לך עליו, והוא עוד לא הגיע. ריק = $HERE.",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val name = args["name"]?.toString()?.trim().orEmpty()
        if (name.isBlank()) return "לא נרשם — השם ריק."

        // "רוני" כשרשום רק "רוני כהן" — אולי זה הוא. להפך — שם מלא כשרשום "רוני" — ככה בדיוק מבדילים, ונרשם.
        val same = context.memory.players.values.filter { it.name.equals(name, ignoreCase = true) || it.name.startsWith("$name ", ignoreCase = true) }
        if (same.isNotEmpty()) return alreadyListed(name, same)

        val isHere = args["where"]?.toString()?.trim() != NOT_HERE
        context.addPlayer(
            Player(
                name = name,
                present = isHere,
                background = args["background"]?.toString()?.trim().orEmpty(),
                address = Address.parse(args["address"]?.toString().orEmpty()),
            )
        )
        // אין את מי לשאול, ואין למי להקשיב.
        if (!isHere) return "$name נרשם, ומסומן שהוא עוד לא פה. כשיגיע — set_present."
        awaitAnswer()
        return "$name נרשם. עכשיו, באותו משפט שאתה מקבל אותו, שאל שאלה אישית אחת — אחרי שתסיים לדבר תקשיב לתשובה. " +
            "כבר סיפר משהו על עצמו — על זה. לא סיפר — הפעם בכיוון הזה, במילים שלך: ${INTRO_DIRECTIONS.random(random)}."
    }

    private fun alreadyListed(name: String, same: List<Player>): String =
        "לא נרשם — יש כבר ברשימה:" +
            same.joinToString("") { p ->
                "\n- ${nameAndAddress(p)}, ${if (p.present) "מסומן שהוא פה" else "מסומן שהוא לא פה"}" + card(p).joinToString("") { "\n  $it" }
            } +
            "\nזה הוא והוא הגיע — set_present. פרט חדש עליו — update_player. מישהו אחר עם אותו שם — add_player בשם שמבדיל. " +
            "לא ברור — שאל אם הוא $name שברשימה או $name אחר, ו-wait_for_answer."

    private companion object {
        const val HERE = "פה"
        const val NOT_HERE = "לא פה"
    }
}

class UpdatePlayerCardAction(private val context: HostOrchestratorContext) : Action {

    override val name = "update_player"

    override val description =
        "כותב על שחקן רשום מה שהוא סיפר על עצמו — למשל כשענה לשאלה ששאלת אותו. " +
            "פרט שתשאיר ריק לא משתנה, וגם לא אם הוא פה. מה שעולה סתם בשיחה מנתח השחקנים מוסיף לבד — לא אתה."

    override val parameters = mapOf(
        "name" to "השם — שחקן רשום.",
        "background" to "מי הוא: כל מה שידוע עליו, הישן והחדש ביחד — זה מחליף את מה שכתוב. רק מה שנאמר, לא ניחוש שלך. ריק אם לא השתנה.",
        "character" to "האישיות שלו, כל מה שאתה חושב — זה מחליף את מה שכתוב. ריק אם לא השתנה.",
        "address" to "איך פונים אליו בעברית: זכר, נקבה. ריק אם לא השתנה.",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val asked = args["name"]?.toString()?.trim().orEmpty()
        val player = context.memory.player(asked)
            ?: return "לא עודכן — אין שחקן בשם '$asked'. הרשומים: ${context.memory.players.keys.joinToString()}. מישהו חדש — add_player."
        val background = args["background"]?.toString()?.trim().orEmpty()
        val character = args["character"]?.toString()?.trim().orEmpty()
        val address = Address.parse(args["address"]?.toString().orEmpty())
        if (background.isEmpty() && character.isEmpty() && address == Address.UNKNOWN) return "לא עודכן — לא נאמר מה חדש על ${player.name}."

        context.updateCard(player.name, background, character, address)
        return "הפרטים של ${player.name} עודכנו." +
            if (player.present) "" else " הוא מסומן שהוא לא פה — אם הגיע, סמן עם set_present."
    }
}

class WaitForAnswerAction(private val awaitAnswer: () -> Unit) : Action {

    override val name = "wait_for_answer"

    override val description =
        "אחרי שתסיים לדבר תקשיב כמה שניות, בלי שילחצו על הכפתור. השתמש כשאתה שואל שאלה שאתה צריך את התשובה " +
            "עליה: מי זה, הגעת או שאתה מישהו אחר. לא לשאלה רטורית, לא לעקיצה, ולא כשנתת משימה. " +
            "אחרי add_player זה קורה לבד."

    override val parameters = emptyMap<String, String>()

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        awaitAnswer()
        return "אחרי שתסיים לדבר תקשיב לתשובה. שאל עכשיו — שאלה אחת."
    }
}

/** אחרי שאלה שלו המיקרופון פתוח בלי כפתור, ובמסיבה נשמע שם גם מי שלא דיבר אליו. [allowed] — רק בתור כזה. */
class StaySilentAction(private val allowed: Boolean, private val staySilent: () -> Unit) : Action {

    override val name = "stay_silent"

    override val description =
        "לא לומר כלום בתור הזה. רק אחרי ששאלת שאלה והקשבת, ומה ששמעת הוא סתם דיבור בחדר: לא תשובה, ולא נאמר אליך."

    override val parameters = emptyMap<String, String>()

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        if (!allowed) return "לא עכשיו — מחכים שתגיד משהו."
        staySilent()
        return "לא תגיד כלום. סיים את התור."
    }
}

class SetPresentAction(private val context: HostOrchestratorContext) : Action {

    override val name = "set_present"

    override val description =
        "מסמן ששחקנים רשומים הגיעו לערב או הלכו ממנו. השתמש כשמישהו אומר שהגיע או שהוא הולך, " +
            "או כשמספרים לך את זה על מישהו אחר. מי שיצא לרגע — לשירותים, לסיגריה — לא הלך."

    override val parameters = mapOf(
        "players" to "מי: שמות של שחקנים רשומים, מופרדים בפסיק.",
        "status" to "אחד מ: $ARRIVED | $LEFT",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val status = args["status"]?.toString()?.trim().orEmpty()
        if (status != ARRIVED && status != LEFT) return "לא סומן — אין מצב כזה: '$status'. האפשרויות: $ARRIVED | $LEFT"

        val asked = args["players"]?.toString().orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (asked.isEmpty()) return "לא סומן — לא נאמר מי."

        val memory = context.memory
        val unknown = asked.filter { memory.player(it) == null }
        if (unknown.isNotEmpty()) {
            return "לא סומן — אין שחקנים בשם: ${unknown.joinToString()}. הרשומים: ${memory.players.keys.joinToString()}. " +
                "מישהו חדש — רשום אותו עם add_player."
        }
        // השמות כמו שהם רשומים בזיכרון.
        val names = asked.mapNotNull { memory.player(it)?.name }.distinct()
        names.forEach { context.setPresent(it, present = status == ARRIVED) }
        if (status == LEFT) return "מסומנים שהלכו: ${names.joinToString()}."
        // ההנחיות לא נבנות מחדש באמצע תור — הכרטיס כאן, כדי לקבל את מי שהגיע עם משהו עליו.
        return "מסומנים שהם פה:" + names.mapNotNull { context.memory.player(it) }
            .joinToString("") { p -> "\n- ${nameAndAddress(p)}" + card(p).joinToString("") { "\n  $it" } }
    }

    private companion object {
        const val ARRIVED = "הגיע"
        const val LEFT = "הלך"
    }
}

class CreateTaskAction(private val context: HostOrchestratorContext) : Action {

    override val name = "create_task"

    override val description =
        "רושם משימה שנתת לשחקנים — גם קנס. השתמש בכל פעם שאתה מטיל משימה על מישהו. " +
            "מרגע שנרשמה היא נחשבת בוצעה: זה זיכרון של מה שעשו הערב, לא רשימת חובות."

    override val parameters = mapOf(
        "players" to "למי: שמות של שחקנים רשומים, מופרדים בפסיק.",
        // הסיבה לא נרשמת: המשימה נשמרת לכל הערב, והלשנה אמורה להיעלם אחרי רבע שעה.
        "task" to "מה לעשות, במשפט אחד — בלי למה. קנס על מי שהתחמק: רק הקנס עצמו, בלי מילה על ההתחמקות.",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val text = args["task"]?.toString()?.trim().orEmpty()
        if (text.isBlank()) return "לא נרשמה — המשימה ריקה."

        val asked = args["players"]?.toString().orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (asked.isEmpty()) return "לא נרשמה — לא נאמר למי."

        // השמות כמו שהם רשומים בזיכרון, כדי שהמשימה תגיע לשחקן הנכון.
        val memory = context.memory
        val found = asked.mapNotNull { memory.player(it) }
        if (found.size < asked.size) {
            val unknown = asked.filter { memory.player(it) == null }
            return "לא נרשמה — אין שחקנים בשם: ${unknown.joinToString()}. הרשומים: ${memory.players.keys.joinToString()}"
        }
        val away = found.filterNot { it.present }
        if (away.isNotEmpty()) return "לא נרשמה — לא נמצאים פה עכשיו: ${away.joinToString { it.name }}. מי שבעצם פה — סמן קודם עם set_present."
        val names = found.map { it.name }.distinct()

        context.addTask(Task(names, text))
        return "המשימה נרשמה ל${names.joinToString(" ול")}. מעכשיו היא נחשבת בוצעה."
    }
}

class GrantAbilityAction(private val context: HostOrchestratorContext) : Action {

    override val name = "grant_ability"

    // כל היכולות, עם מה שכל אחת עושה — כדי שהסוכן ידע מה לתת.
    override val description =
        "פרס: נותן לשחקן יכולת מיוחדת, שהוא ישתמש בה מתי שבא לו — פעם אחת. היכולות: " +
            Ability.entries.joinToString("; ") { "${it.hebrew} — ${it.description}" } + "."

    override val parameters = mapOf(
        "player" to "מי זוכה — שחקן רשום.",
        "ability" to "אחת מ: ${Ability.entries.joinToString { it.hebrew }}",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val player = context.memory.player(args["player"]?.toString().orEmpty())
            ?: return "אין שחקן כזה. הרשומים: ${context.memory.players.keys.joinToString()}"
        val ability = Ability.parse(args["ability"]?.toString().orEmpty())
            ?: return "אין יכולת כזו. היכולות: ${Ability.entries.joinToString { it.hebrew }}"
        if (!player.present) return "${player.name} לא נמצא פה עכשיו — פרס רק למי שכאן. אם הוא בעצם פה — סמן קודם עם set_present."

        context.grantAbility(player.name, ability)
        return "${player.name} קיבל ${ability.hebrew}."
    }
}

class UseAbilityAction(private val context: HostOrchestratorContext) : Action {

    override val name = "use_ability"

    override val description =
        "שחקן משתמש ביכולת מיוחדת שיש לו — והיא נמחקת ממנו. אם אין לו אותה, זה ייכשל. " +
            "דאבל ומעביר: את מה שעובר למישהו אחר רשום גם עם create_task."

    override val parameters = mapOf(
        "player" to "מי משתמש — שחקן רשום.",
        "ability" to "אחת מ: ${Ability.entries.joinToString { it.hebrew }}",
    )

    override suspend fun perform(agentId: String, args: Map<String, Any>): String {
        val player = context.memory.player(args["player"]?.toString().orEmpty())
            ?: return "אין שחקן כזה. הרשומים: ${context.memory.players.keys.joinToString()}"
        val ability = Ability.parse(args["ability"]?.toString().orEmpty())
            ?: return "אין יכולת כזו. היכולות: ${Ability.entries.joinToString { it.hebrew }}"

        if (!context.useAbility(player.name, ability)) {
            val has = player.abilities.ifEmpty { listOf("כלום") }.joinToString()
            return "ל-${player.name} אין ${ability.hebrew}. יש לו: $has."
        }
        return "${player.name} השתמש ב${ability.hebrew}, והיא נמחקה ממנו."
    }
}

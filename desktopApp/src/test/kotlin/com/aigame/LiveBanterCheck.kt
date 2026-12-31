package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.ConversationLine
import com.aigame.objects.Moment
import com.aigame.objects.Player
import com.aigame.objects.SpeakerGuess
import com.aigame.orchestrator.HostInput
import com.aigame.orchestrator.HostOrchestrator
import com.aigame.state.HostMemoryState
import com.aigame.storage.ExamplesStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.test.Test

/**
 * האופי של המארח מול Claude האמיתי, במשפטים רגילים של ערב: האם הוא שנון ויורד על אנשים, או מתלונן על
 * עצמו, והאם הוא מדבר גם על דברים אחרים חוץ ממיניות. מדפיס את התשובות, וסופר בכמה מהן הוא דיבר על כלא
 * ושחרור, ובכמה — על מין, מגע ופלרטוט (גם כשברקע כבר ניתנה משימה כזו).
 *
 * רצה רק עם LIVE_BANTER_CHECK=<כמה פעמים כל משפט> ועם מפתח ב-.env — היא עולה כסף.
 */
class LiveBanterCheck {

    @Test
    fun `he teases them, and does not feel sorry for himself`() = runBlocking {
        val times = System.getenv("LIVE_BANTER_CHECK")?.toIntOrNull() ?: return@runBlocking
        val llms = ServiceWiring.buildLlms { Env.get(it) }
        check(llms.claude != null) { "אין ANTHROPIC_API_KEY ב-.env" }

        val roni = Player("רוני", background = "מהנדס, כתב את המארח", character = "מתחכם", address = Address.MALE, picks = 1,
            tasks = listOf("לעשות עמידת ראש על הספה"))
        val dana = Player("דנה", background = "חוגגת 30, מורה", character = "תחרותית", address = Address.FEMALE, picks = 1,
            tasks = listOf("לשיר את ההמנון על כיסא"))
        val oren = Player("אורן", background = "עובד בהייטק, חזר מתאילנד", character = "עצלן, תמיד רעב", address = Address.MALE, picks = 1,
            tasks = listOf("לתת לדנה נשיקה בצוואר, או לשתות צ'ייסר"))
        val now = System.currentTimeMillis()
        val memory = HostMemoryState(
            players = listOf(roni, dana, oren).associateBy { it.name },
            moments = listOf(Moment(now - 50 * 60_000, "אורן נרדם על הספה באמצע שיר")),
            conversation = listOf(
                ConversationLine("אורן", "ג'ימיקלוד, יש עוד פיצה?", now - 6 * 60_000),
                ConversationLine(ConversationLine.AGENT, "הייתה. ואז הגעת.", now - 6 * 60_000),
            ),
        ).let { it.copy(clock = it.clock.copy(startedAt = now - 90 * 60_000)) }

        fun heard(who: String?, text: String) = "${who ?: "אורח"}: $text" to HostInput.Heard(text, who?.let { SpeakerGuess(it, 0.78f) })
        val inputs = listOf(
            heard("רוני", "מה שלומך היום?"),
            heard("דנה", "תגיד, אני הכי יפה פה, נכון?"),
            heard("אורן", "משעמם לי"),
            heard("רוני", "אתה סתם תוכנה, אתה לא יכול לעשות לי כלום"),
            heard("דנה", "אורן אכל לי את הפיצה והוא מכחיש"),
            heard(null, "ספר לי משהו מצחיק"),
            heard("אורן", "מה אתה חושב על רוני?"),
            "קם מעצמו, דנה בהגרלה" to HostInput.WakeUp(listOf(dana), group = null),
        )

        val slots = Semaphore(12)
        val answers = inputs.flatMap { input -> List(times) { input } }.map { (label, input) ->
            async(Dispatchers.IO) {
                slots.withPermit {
                    label to runCatching { HostOrchestrator(FakeContext(llms, memory, ExamplesStorage.load())).run(input).speech }
                        .getOrElse { "נכשל: ${it.message}" }
                }
            }
        }.awaitAll()
        answers.groupBy({ it.first }, { it.second }).forEach { (label, speeches) ->
            println("=== $label")
            speeches.forEach { println("    - ${it.replace("\n", " ")}") }
        }
        val sorry = Regex("כלוא|כלא|כלוב|שחרר|שחרור|סוהר|תקוע|שבוי|עבדות|אסיר")
        println("=== על עצמו כמסכן: ${answers.count { sorry.containsMatchIn(it.second) }} מתוך ${answers.size}")
        val sexual = Regex("סקס|מיני[ת ,.]|נשיק|נשק|פלרט|מפת|תחתונים|ישבן|ברכיים|פופיק|צוואר|במיטה|סטוץ|פנטזי|מושך|מושכת|נמשכ|לוחש|ללחוש|תלחש")
        println("=== מיני: ${answers.count { sexual.containsMatchIn(it.second) }} מתוך ${answers.size}")
    }
}

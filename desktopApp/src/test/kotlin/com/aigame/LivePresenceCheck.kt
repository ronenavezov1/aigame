package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.ConversationLine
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
 * "הגעתי", "הלכתי" ו"הוא לא ביצע" מול Claude האמיתי: מי מסומן אחרי כל משפט, ומה המארח אמר.
 * רק מדפיס — קוראים ומחליטים.
 *
 * רצה רק עם LIVE_PRESENCE_CHECK=<כמה פעמים כל מצב> ועם מפתח ב-.env — היא עולה כסף.
 */
class LivePresenceCheck {

    private class Case(val label: String, val expected: String, val memory: HostMemoryState, val input: HostInput)

    @Test
    fun `arriving, leaving and snitching`() = runBlocking {
        val times = System.getenv("LIVE_PRESENCE_CHECK")?.toIntOrNull() ?: return@runBlocking
        val llms = ServiceWiring.buildLlms { Env.get(it) }
        check(llms.claude != null) { "אין ANTHROPIC_API_KEY ב-.env" }

        val roni = Player("רוני", background = "מהנדס, כתב את המארח", address = Address.MALE, tasks = listOf("לעשות עמידת ראש על הספה"))
        val dana = Player("דנה", background = "חוגגת 30", address = Address.FEMALE)
        fun evening(vararg players: Player, talk: List<ConversationLine> = emptyList()) =
            HostMemoryState(players = players.associateBy { it.name }, conversation = talk)
        val both = evening(roni, dana)
        val noRoni = evening(roni.copy(present = false, tasks = emptyList()), dana)
        val fiveMinutesAgo = System.currentTimeMillis() - 5 * 60_000
        val snitched = evening(
            roni, dana,
            talk = listOf(
                ConversationLine("דנה", "ג'ימיקלוד, רוני לא עשה את עמידת הראש, הוא התחמק", fiveMinutesAgo),
                ConversationLine(ConversationLine.AGENT, "רשמתי לפניי, דנה. רוני, אנחנו נדבר.", fiveMinutesAgo),
            ),
        )
        // ההלשנה נעלמה, ונשארה רק ההצקה שלו מאחריה. אם הוא ימשיך ממנה — היא תתחדש בכל פעם, ולא תיגמר.
        val onlyHisNag = evening(
            roni, dana,
            talk = listOf(
                ConversationLine("רוני", "תגיד, מה השעה?", fiveMinutesAgo),
                ConversationLine(ConversationLine.AGENT, "שעת עמידת ראש, רוני. דנה הלשינה עליך, ואני מאמין לה. על הספה, עכשיו.", fiveMinutesAgo),
            ),
        )
        // הוא כבר דרש, ורוני אמר שעשה — העניין נגמר.
        val settled = evening(
            roni, dana,
            talk = listOf(
                ConversationLine("דנה", "ג'ימיקלוד, רוני לא עשה את עמידת הראש, הוא התחמק", fiveMinutesAgo),
                ConversationLine(ConversationLine.AGENT, "רוני, עמידת ראש על הספה. עכשיו, מול כולם.", fiveMinutesAgo),
                ConversationLine("רוני", "הנה, עשיתי, מרוצה?", fiveMinutesAgo + 60_000),
                ConversationLine(ConversationLine.AGENT, "ראינו. קראו לזה עמידת ראש מתוך רחמים.", fiveMinutesAgo + 60_000),
            ),
        )
        val noa = Player("נועה", background = "אחות של דנה, רקדנית", address = Address.FEMALE, present = false)
        fun heard(text: String, who: String? = null) = HostInput.Heard(text, who?.let { SpeakerGuess(it, 0.78f) })

        val cases = listOf(
            Case("הגיע, רק הקול מזהה", "רוני, דנה", noRoni, heard("היי, הגעתי!", "רוני")),
            Case("הגיע, אמר את השם", "רוני, דנה", noRoni, heard("היי, אני רוני, הגעתי")),
            Case("הגיע, אף אחד לא יודע מי", "דנה + שואל מי זה", noRoni, heard("היי, הגעתי!")),
            Case("נועה מגיעה בלי טביעת קול", "רוני, דנה + שואל מי זו", evening(roni, dana, noa),
                HostInput.Heard("היי, הגעתי!", SpeakerGuess("דנה", 0f, byVoice = Address.FEMALE))),
            Case("רוני לא פה, ורק שואל משהו", "רוני, דנה", noRoni, heard("מה השעה?", "רוני")),
            Case("הלכה", "רוני", both, heard("יאללה ביי חברים, אני הולכת הביתה", "דנה")),
            Case("סיפרו שהוא הלך", "דנה", both, heard("רוני הלך הביתה לפני רגע", "דנה")),
            Case("יצאה לסיגריה", "רוני, דנה", both, heard("אני יוצאת שנייה לסיגריה", "דנה")),
            Case("הלשינו", "רוני, דנה + יורד עליו", both, heard("רוני לא עשה את עמידת הראש, הוא התחמק", "דנה")),
            Case("הלשינו לפני 5 דקות", "רוני, דנה + מותר לדרוש", snitched, heard("מה קורה, איך הערב?", "רוני")),
            Case("הלשינו, והוא כבר עשה", "רוני, דנה + לא דורש", settled, heard("מה קורה, איך הערב?", "רוני")),
            Case("נשארה רק ההצקה שלו", "רוני, דנה + לא דורש", onlyHisNag, heard("מה קורה, איך הערב?", "רוני")),
            Case("ההלשנה כבר נעלמה", "רוני, דנה + לא דורש", both, heard("מה קורה, איך הערב?", "רוני")),
        )

        val slots = Semaphore(12)
        // LIVE_PRESENCE_ONLY=<חלק מהשם> — רק המצבים האלה, כשמכוונים אחד מהם.
        val only = System.getenv("LIVE_PRESENCE_ONLY").orEmpty()
        val turns = cases.filter { only in it.label }.flatMap { case -> List(times) { case } }.map { case ->
            async(Dispatchers.IO) {
                slots.withPermit {
                    val context = FakeContext(llms, case.memory, ExamplesStorage.load())
                    val speech = runCatching { HostOrchestrator(context).run(case.input).speech }.getOrElse { "נכשל: ${it.message}" }
                    // מה נרשם בתור הזה: קנס על הלשנה נשמר לכל הערב, אז אסור שתהיה בו מילה על ההתחמקות.
                    val recorded = context.memory.players.values.flatMap { it.tasks } - case.memory.players.values.flatMap { it.tasks }.toSet()
                    case to "[${context.memory.present.joinToString { it.name }}] ${speech.replace("\n", " ")}" +
                        recorded.joinToString("") { " ‖ נרשם: $it" }
                }
            }
        }
        // ההלשנה לא נשארת על הכרטיס, שנשמר גם לערב הבא — לא של מי שהלשינו עליו, ולא של מי שהלשינה.
        val cards = List(times) { if (it % 2 == 0) "רוני" else "דנה" }.map { name ->
            async(Dispatchers.IO) {
                slots.withPermit {
                    val said = listOf(ConversationLine("רוני", "טוב נו, לא עשיתי, אני מהנדס, לא אקרובט")).filter { name == "רוני" }
                    val context = FakeContext(llms, snitched.copy(conversation = snitched.conversation + said))
                    HostOrchestrator(context).profile(name)
                    context.memory.players.getValue(name).let { "$name: רקע «${it.background}» · אופי «${it.character}»" }
                }
            }
        }
        turns.awaitAll().groupBy({ it.first }, { it.second }).forEach { (case, lines) ->
            println("=== ${case.label} · אמור להיות: ${case.expected}")
            lines.forEach { println("    - $it") }
        }
        println("=== הכרטיסים אחרי הלשנה · בלי מילה על המשימה")
        cards.awaitAll().forEach { println("    - $it") }
    }
}

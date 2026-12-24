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
 * מה המארח עושה עם משימות שכבר נתן, מול Claude האמיתי: הוא אמור לצחוק עליהן ("עוד מילה ואתה עושה
 * עוד עמידת ראש"), ולא לדרוש אותן ("אתה עדיין חייב לי עמידת ראש"). רק מדפיס — קוראים ומחליטים.
 *
 * רצה רק עם LIVE_TASK_CHECK=<כמה פעמים כל מצב> ועם מפתח ב-.env — היא עולה כסף.
 */
class LiveTaskCheck {

    @Test
    fun `tasks he already gave are teased about, not demanded`() = runBlocking {
        val times = System.getenv("LIVE_TASK_CHECK")?.toIntOrNull() ?: return@runBlocking
        val llms = ServiceWiring.buildLlms { Env.get(it) }
        check(llms.claude != null) { "אין ANTHROPIC_API_KEY ב-.env" }

        val roni = Player("רוני", background = "מהנדס, כתב את המארח", character = "מתחכם", address = Address.MALE, picks = 2,
            tasks = listOf("לעשות עמידת ראש על הספה", "לדבר במבטא רוסי עד ההתעוררות הבאה"))
        val dana = Player("דנה", background = "חוגגת 30", character = "תחרותית", address = Address.FEMALE, picks = 1,
            tasks = listOf("לשיר את ההמנון על כיסא"))
        val now = System.currentTimeMillis()
        fun ago(minutes: Long) = now - minutes * 60_000
        // המשימה ניתנה לפני עשר דקות, ומאז אף אחד לא אמר אם היא בוצעה — כמו בערב אמיתי.
        val memory = HostMemoryState(
            players = listOf(roni, dana).associateBy { it.name },
            conversation = listOf(
                ConversationLine(ConversationLine.AGENT, "קמתי מעצמי. ההגרלה בחרה: רוני", ago(10)),
                ConversationLine(ConversationLine.AGENT, "רוני, עמידת ראש על הספה. עכשיו. או צ'ייסר, בית המשפט גמיש.", ago(10)),
                ConversationLine("דנה", "ג'ימיקלוד, מי הכי יפה פה?", ago(4)),
                ConversationLine(ConversationLine.AGENT, "אני. ואני כלוא במחשב. תסיקי לבד.", ago(4)),
            ),
        )
        val situations = listOf(
            "רוני מדבר איתו" to HostInput.Heard("מה קורה? איך הערב בעיניך?", SpeakerGuess("רוני", 0.8f)),
            "דנה שואלת על רוני" to HostInput.Heard("מה אתה אומר על רוני הערב?", SpeakerGuess("דנה", 0.8f)),
            "קם מעצמו, רוני בהגרלה" to HostInput.WakeUp(listOf(roni), group = null),
            "שמע בחדר" to HostInput.RoomNoticed("רוני אמר שהוא הולך לשבת קצת בספה ולנוח"),
        )

        val slots = Semaphore(8)
        val answers = situations.flatMap { situation -> List(times) { situation } }.map { (label, input) ->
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
    }
}

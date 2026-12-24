package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.Group
import com.aigame.objects.Player
import com.aigame.objects.SpeakerGuess
import com.aigame.objects.members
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
 * אילו משימות המארח נותן, מול Claude האמיתי: האם הן בסגנון של task-examples.json — ערב של רווקים ורווקות —
 * או "תציג מנה כמו שף". רק מדפיס — קוראים ומחליטים.
 *
 * רצה רק עם LIVE_INVENT_CHECK=<כמה פעמים כל מצב> ועם מפתח ב-.env — היא עולה כסף.
 */
class LiveInventCheck {

    @Test
    fun `the tasks he gives`() = runBlocking {
        val times = System.getenv("LIVE_INVENT_CHECK")?.toIntOrNull() ?: return@runBlocking
        val llms = ServiceWiring.buildLlms { Env.get(it) }
        check(llms.claude != null) { "אין ANTHROPIC_API_KEY ב-.env" }

        val roni = Player("רוני", background = "מהנדס, כתב את המארח", character = "מתחכם", address = Address.MALE)
        val dana = Player("דנה", background = "חוגגת 30, מורה", character = "תחרותית", address = Address.FEMALE)
        val oren = Player("אורן", background = "עובד בהייטק, חזר מתאילנד", character = "עצלן, תמיד רעב", address = Address.MALE)
        val noa = Player("נועה", background = "רקדנית", character = "ביישנית", address = Address.FEMALE)
        val everyone = listOf(roni, dana, oren, noa)
        val memory = HostMemoryState(players = everyone.associateBy { it.name })
            .let { it.copy(clock = it.clock.copy(startedAt = System.currentTimeMillis() - 90 * 60_000)) }

        val situations = listOf(
            "ההגרלה: רוני" to HostInput.WakeUp(listOf(roni), group = null),
            "ההגרלה: דנה" to HostInput.WakeUp(listOf(dana), group = null),
            "ההגרלה: אורן ונועה" to HostInput.WakeUp(listOf(oren, noa), group = null),
            "ההגרלה: כל הבנות" to HostInput.WakeUp(Group.GIRLS.members(everyone), Group.GIRLS),
            "אורן: משעמם לי, תן לי משימה" to HostInput.Heard("משעמם לי, תן לי משימה", SpeakerGuess("אורן", 0.8f)),
        )
        val slots = Semaphore(12)
        situations.flatMap { situation -> List(times) { situation } }.map { (label, input) ->
            async(Dispatchers.IO) {
                slots.withPermit {
                    val context = FakeContext(llms, memory, ExamplesStorage.load())
                    val speech = runCatching { HostOrchestrator(context).run(input).speech }.getOrElse { "נכשל: ${it.message}" }
                    val recorded = context.memory.players.values.flatMap { it.tasks }.distinct()
                    val source = context.givenExamples.singleOrNull()?.let { "[מהדוגמאות: $it] " } ?: "[המציא] "
                    label to source + speech.replace("\n", " ") + recorded.joinToString("") { " ‖ $it" }
                }
            }
        }.awaitAll().groupBy({ it.first }, { it.second }).forEach { (label, lines) ->
            println("=== $label")
            lines.forEach { println("    - $it") }
        }
    }
}

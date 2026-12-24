package com.aigame

import com.aiagent.lib.agent.AgentHistory
import com.aiagent.lib.llm.FunctionCall
import com.aiagent.lib.llm.LlmResponse
import com.aigame.objects.Address
import com.aigame.objects.HeardLine
import com.aigame.objects.Moment
import com.aigame.objects.PartyClock
import com.aigame.objects.Player
import com.aigame.orchestrator.Llms
import com.aigame.orchestrator.MissedWake
import com.aigame.orchestrator.RoomOrchestrator
import com.aigame.orchestrator.RoomOrchestratorContext
import com.aigame.state.HostMemoryState
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** הסוכן המאזין: מה הוא רואה, ומה הכלים שלו מרשים לו לעשות. */
class RoomOrchestratorTest {

    /** context בלי קבצים ובלי state: מה שהסוכן עושה נשאר כאן, כדי לבדוק אותו. */
    private class FakeRoomContext(
        override val llms: Llms,
        override val memory: HostMemoryState = HostMemoryState(),
        private val minutesSinceWake: Long? = null,
        private val hostFree: Boolean = true,
        minutesSinceMoment: Long? = null,
        override val missedWake: MissedWake? = null,
        // אחרי שהעיר אותו — כבר לא פנוי (המארח התעורר באמצע הסבב).
        private val busyOnceWoken: Boolean = false,
    ) : RoomOrchestratorContext {
        private var momentAgo = minutesSinceMoment
        override val hostName = "ג'ימיקלוד"
        val moments = mutableListOf<String>()
        val players = mutableListOf<Player>()
        val woke = mutableListOf<String>()
        val kept = mutableListOf<Pair<String, String>>()

        override fun addMoment(what: String) {
            moments += what
            momentAgo = 0
        }

        override fun minutesSinceLastMoment() = momentAgo

        override fun updateCard(name: String, background: String, character: String) {
            players += Player(name, background = background, character = character)
        }

        override fun minutesSinceHostWoke() = minutesSinceWake

        override fun hostIsFree() = hostFree && !(busyOnceWoken && woke.isNotEmpty())

        override fun keepMissedWake(what: String, why: String) {
            kept += what to why
        }

        override fun wakeHost(what: String) {
            woke += what
        }
    }

    private fun at(hour: Int, minute: Int) =
        LocalDate.now().atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val dana = Player("דנה", address = Address.FEMALE, tasks = listOf("לשיר"))
    private val oren = Player("אורן", present = false)
    private val evening = HostMemoryState(
        players = listOf(dana, oren).associateBy { it.name },
        moments = listOf(Moment(0, "רוני הרים כוסית")),
    )
    private val heard = listOf(HeardLine(at(21, 40), "אני לא שותה יותר"))

    /** בתור הראשון הסוכן קורא לכלים [calls], ואחר כך מסיים. */
    private fun calling(vararg calls: FunctionCall) = ScriptedLlm { history ->
        if (history.last() is AgentHistory.UserInput) LlmResponse(functionCalls = calls.toList()) else LlmResponse(textReply = "סיימתי")
    }

    /** מה הכלים ענו לסוכן, לפי הסדר. */
    private fun ScriptedLlm.results() = seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().map { it.resultData }

    @Test
    fun `it sees what was heard with the time, tonight's moments and the players' tasks`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }

        RoomOrchestrator(FakeRoomContext(Llms(claude = llm), evening)).run(heard)

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        assertTrue("[21:40] אני לא שותה יותר" in input, input)
        assertTrue("רוני הרים כוסית" in input, input)
        assertTrue("משימות שכבר ביצע הערב: לשיר" in input, input)
    }

    /** משימה שניתנה כבר בוצעה — אין סיבה להעיר את המארח כדי לדרוש אותה. */
    @Test
    fun `it does not wake the host over a task someone was given`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }

        RoomOrchestrator(FakeRoomContext(Llms(claude = llm), evening)).run(heard)

        val system = llm.systemPrompts.single()
        assertFalse("משתמט ממשימה" in system, system)
        assertTrue("אל תעיר אותו כדי לדרוש משימה" in system, system)
        // מה שנשמר נשאר כל הערב — והלשנה אמורה להיעלם אחרי רבע שעה.
        assertTrue("שמישהו לא ביצע משימה" in system.substringAfter("save_moment").substringBefore("- update_player"), system)
    }

    /** בלי השם הוא לא יכול לדעת שפנו אל המארח. */
    @Test
    fun `it knows the host's name`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }

        RoomOrchestrator(FakeRoomContext(Llms(claude = llm), evening)).run(heard)

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        assertTrue("ג'ימיקלוד" in input, input)
    }

    @Test
    fun `save_moment goes to the moments`() = runTest {
        val llm = calling(FunctionCall("save_moment", mapOf("what" to "דנה נשבעה שהיא לא שותה יותר")))
        val context = FakeRoomContext(Llms(claude = llm), evening)

        RoomOrchestrator(context).run(heard)

        assertEquals(listOf("דנה נשבעה שהיא לא שותה יותר"), context.moments)
    }

    /** ההגבלה — מההגדרות של הערב ("רגע לזכור כל ... דקות"), כדי שהרגעים לא יתפוצצו. */
    @Test
    fun `the moments limit comes from the evening settings`() = runTest {
        val call = FunctionCall("save_moment", mapOf("what" to "רוני הרים כוסית"))
        val settings = evening.copy(clock = PartyClock(roomMomentMinutes = 5))
        val llm = calling(call)
        val soon = FakeRoomContext(Llms(claude = llm), settings, minutesSinceMoment = 2)
        val later = FakeRoomContext(Llms(claude = calling(call)), settings, minutesSinceMoment = 6)

        RoomOrchestrator(soon).run(heard)
        RoomOrchestrator(later).run(heard)

        assertTrue(soon.moments.isEmpty())
        assertTrue("5" in llm.results().single(), llm.results().single())
        assertEquals(listOf("רוני הרים כוסית"), later.moments)
    }

    @Test
    fun `two moments in one pass - only the first is saved`() = runTest {
        val llm = calling(
            FunctionCall("save_moment", mapOf("what" to "רוני הרים כוסית")),
            FunctionCall("save_moment", mapOf("what" to "דנה צחקה")),
        )
        val context = FakeRoomContext(Llms(claude = llm), evening)

        RoomOrchestrator(context).run(heard)

        assertEquals(listOf("רוני הרים כוסית"), context.moments)
        assertTrue("לא נשמר" in llm.results()[1], llm.results()[1])
    }

    @Test
    fun `update_player - only a registered player who is here`() = runTest {
        val llm = calling(
            FunctionCall("update_player", mapOf("name" to "יוסי", "background" to "מורה", "character" to "")),
            FunctionCall("update_player", mapOf("name" to "אורן", "background" to "נהג", "character" to "")),
            FunctionCall("update_player", mapOf("name" to "דנה", "background" to "מורה", "character" to "נחושה")),
        )
        val context = FakeRoomContext(Llms(claude = llm), evening)

        RoomOrchestrator(context).run(heard)

        assertEquals(listOf(Player("דנה", background = "מורה", character = "נחושה")), context.players)
        val (stranger, away, _) = llm.results()
        assertTrue("אין שחקן" in stranger, stranger)
        assertTrue("אין שחקן" in away, away) // רשום, אבל לא הגיע הערב
    }

    @Test
    fun `wake_host wakes the host once a pass`() = runTest {
        val llm = calling(
            FunctionCall("wake_host", mapOf("what" to "דנה נשבעה שהיא לא שותה יותר", "why" to "קרה משהו")),
            FunctionCall("wake_host", mapOf("what" to "ועוד משהו", "why" to "קרה משהו")),
        )
        val context = FakeRoomContext(Llms(claude = llm), evening)

        RoomOrchestrator(context).run(heard)

        assertEquals(listOf("דנה נשבעה שהיא לא שותה יותר"), context.woke)
        assertTrue("כבר" in llm.results()[1], llm.results()[1])
    }

    @Test
    fun `wake_host too soon after the last time is refused`() = runTest {
        val llm = calling(FunctionCall("wake_host", mapOf("what" to "דנה נשבעה שהיא לא שותה יותר", "why" to "קרה משהו")))
        val context = FakeRoomContext(Llms(claude = llm), evening, minutesSinceWake = 5)

        RoomOrchestrator(context).run(heard)

        assertTrue(context.woke.isEmpty())
        assertTrue("5" in llm.results().single(), llm.results().single())
    }

    /** ההגבלה — מההגדרות של הערב ("השכמה מהחדר כל ... דקות"), לא קבועה בקוד. */
    @Test
    fun `the wake limit comes from the evening settings`() = runTest {
        val call = FunctionCall("wake_host", mapOf("what" to "כוסית", "why" to "קרה משהו"))
        val relaxed = FakeRoomContext(Llms(claude = calling(call)), evening.copy(clock = PartyClock(roomWakeMinutes = 3)), minutesSinceWake = 5)
        val llm = calling(call)
        val strict = FakeRoomContext(Llms(claude = llm), evening.copy(clock = PartyClock(roomWakeMinutes = 20)), minutesSinceWake = 15)

        RoomOrchestrator(relaxed).run(heard)
        RoomOrchestrator(strict).run(heard)

        assertEquals(listOf("כוסית"), relaxed.woke)
        assertTrue(strict.woke.isEmpty())
        assertTrue("20" in llm.results().single(), llm.results().single())
    }

    /** מי שפונה אליו מצפה לתשובה — גם אם הוא הוער לפני רגע. */
    @Test
    fun `someone talking to the host wakes him even soon after the last time`() = runTest {
        val llm = calling(FunctionCall("wake_host", mapOf("what" to "דנה שאלה אותו מה השעה", "why" to "פנו אליו")))
        val context = FakeRoomContext(Llms(claude = llm), evening, minutesSinceWake = 2)

        RoomOrchestrator(context).run(heard)

        assertEquals(listOf("דנה שאלה אותו מה השעה"), context.woke)
    }

    /** דיבור עליו יכול לחזור הרבה — הוא נשאר תחת ההגבלה. */
    @Test
    fun `talk about the host soon after the last time is refused`() = runTest {
        val llm = calling(FunctionCall("wake_host", mapOf("what" to "דנה אמרה שהוא מצחיק", "why" to "דיברו עליו")))
        val context = FakeRoomContext(Llms(claude = llm), evening, minutesSinceWake = 2)

        RoomOrchestrator(context).run(heard)

        assertTrue(context.woke.isEmpty())
        assertTrue("2" in llm.results().single(), llm.results().single())
    }

    @Test
    fun `a reason it does not know is refused, and it is told the reasons`() = runTest {
        val llm = calling(FunctionCall("wake_host", mapOf("what" to "דנה שאלה אותו מה השעה", "why" to "סתם")))
        val context = FakeRoomContext(Llms(claude = llm), evening)

        RoomOrchestrator(context).run(heard)

        assertTrue(context.woke.isEmpty())
        assertTrue("פנו אליו" in llm.results().single(), llm.results().single())
    }

    /** לא מחכים שהוא יתפנה: עסוק — לא מעירים, והסוכן יודע, ויכול לנסות בסבב הבא. */
    @Test
    fun `wake_host while the host is not free is refused`() = runTest {
        val llm = calling(FunctionCall("wake_host", mapOf("what" to "דנה נשבעה שהיא לא שותה יותר", "why" to "קרה משהו")))
        val context = FakeRoomContext(Llms(claude = llm), evening, hostFree = false)

        RoomOrchestrator(context).run(heard)

        assertTrue(context.woke.isEmpty())
        assertTrue("לא פנוי" in llm.results().single(), llm.results().single())
    }

    /** עסוק — לא מעירים, אבל זוכרים: הסבב הבא יראה את זה, ויוכל לנסות שוב. */
    @Test
    fun `wake_host while the host is not free is kept for the next pass`() = runTest {
        val llm = calling(FunctionCall("wake_host", mapOf("what" to "דנה שאלה אותו מה השעה", "why" to "פנו אליו")))
        val context = FakeRoomContext(Llms(claude = llm), evening, hostFree = false)

        RoomOrchestrator(context).run(heard)

        assertEquals(listOf("דנה שאלה אותו מה השעה" to "פנו אליו"), context.kept)
    }

    /** רק "לא פנוי" נשמר. ריק, סיבה לא מוכרת, מוקדם מדי — נדחים ונשכחים, גם כשהוא עסוק. */
    @Test
    fun `a wake refused for another reason is not kept`() = runTest {
        val llm = calling(
            FunctionCall("wake_host", mapOf("what" to "", "why" to "פנו אליו")),
            FunctionCall("wake_host", mapOf("what" to "דנה שאלה אותו מה השעה", "why" to "סתם")),
            FunctionCall("wake_host", mapOf("what" to "דנה אמרה שהוא מצחיק", "why" to "דיברו עליו")),
        )
        val context = FakeRoomContext(Llms(claude = llm), evening, minutesSinceWake = 2, hostFree = false)

        RoomOrchestrator(context).run(heard)

        assertTrue(context.kept.isEmpty(), context.kept.toString())
    }

    /** הוער בסבב הזה, ומיד התעורר: קריאה שנייה נדחית כי כבר הוער — ולא נשמרת לסבב הבא. */
    @Test
    fun `a second wake in a pass is not kept`() = runTest {
        val llm = calling(
            FunctionCall("wake_host", mapOf("what" to "דנה שאלה אותו מה השעה", "why" to "פנו אליו")),
            FunctionCall("wake_host", mapOf("what" to "ועוד משהו", "why" to "פנו אליו")),
        )
        val context = FakeRoomContext(Llms(claude = llm), evening, busyOnceWoken = true)

        RoomOrchestrator(context).run(heard)

        assertEquals(listOf("דנה שאלה אותו מה השעה"), context.woke)
        assertTrue(context.kept.isEmpty(), context.kept.toString())
        assertTrue("כבר" in llm.results()[1], llm.results()[1])
    }

    /** הסבב הקודם לא הצליח להעיר אותו כי הוא היה עסוק — הסוכן שומע על זה, גם כשלא נשמע כלום חדש. */
    @Test
    fun `it sees the wake it missed because the host was busy`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }
        val missed = MissedWake("דנה שאלה אותו מה השעה", "פנו אליו", minutesAgo = 5)

        RoomOrchestrator(FakeRoomContext(Llms(claude = llm), evening, missedWake = missed)).run(emptyList())

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        val line = input.lines().singleOrNull { "דנה שאלה אותו מה השעה" in it }
        assertTrue(line != null && "פנו אליו" in line && "לפני 5 דקות" in line && "עסוק" in line, input)
    }

    @Test
    fun `without a missed wake it does not mention one`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אין חדש") }

        RoomOrchestrator(FakeRoomContext(Llms(claude = llm), evening)).run(heard)

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        assertTrue("עסוק" !in input && "רצית להעיר" !in input, input)
    }

    @Test
    fun `no Claude - nothing happens`() = runTest {
        val context = FakeRoomContext(Llms(), evening)

        RoomOrchestrator(context).run(heard)

        assertTrue(context.moments.isEmpty() && context.players.isEmpty() && context.woke.isEmpty())
    }
}

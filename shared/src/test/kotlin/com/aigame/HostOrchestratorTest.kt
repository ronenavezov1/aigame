package com.aigame

import com.aiagent.lib.agent.AgentHistory
import com.aiagent.lib.llm.FunctionCall
import com.aiagent.lib.llm.LlmResponse
import com.aigame.objects.Address
import com.aigame.objects.ConversationLine
import com.aigame.objects.Group
import com.aigame.objects.HOST_NAME
import com.aigame.objects.HostExamples
import com.aigame.objects.Moment
import com.aigame.objects.Player
import com.aigame.objects.SpeakerGuess
import com.aigame.objects.StyleExamples
import com.aigame.objects.TaskExample
import com.aigame.orchestrator.HostInput
import com.aigame.orchestrator.HostOrchestrator
import com.aigame.orchestrator.HostOutput
import com.aigame.orchestrator.Llms
import com.aigame.speech.SpeechStyle
import com.aigame.speech.SpeechVoice
import com.aigame.state.Expression
import com.aigame.state.HostMemoryState
import com.aigame.storage.ExamplesStorage
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** הסוכן לבד, בארגז החול שלו: כל מה שיש לו הוא ה-context. */
class HostOrchestratorTest {

    @Test
    fun `output carries the speech and the face - players and tasks go through the context`() = runTest {
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) {
                LlmResponse(
                    functionCalls = listOf(
                        FunctionCall("add_player", mapOf("name" to "רוני", "background" to "כתב את הסוכן", "address" to "זכר")),
                        FunctionCall("create_task", mapOf("players" to "רוני", "task" to "לנאום")),
                        FunctionCall("set_face", mapOf("expression" to "LAUGHING")),
                    ),
                )
            } else {
                LlmResponse(textReply = "  רוני, נאום!  ")
            }
        }
        val context = FakeContext(Llms(claude = llm))

        val output = HostOrchestrator(context).run(HostInput.Heard("אני רוני, כתבתי אותך"))

        assertEquals("רוני, נאום!", output.speech)
        assertEquals(Expression.LAUGHING, output.expression)
        assertEquals(
            Player("רוני", background = "כתב את הסוכן", address = Address.MALE, tasks = listOf("לנאום")),
            context.memory.players.getValue("רוני"),
        )
    }

    @Test
    fun `the voice he picks comes out with the speech`() = runTest {
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) {
                LlmResponse(functionCalls = listOf(FunctionCall("set_voice", mapOf("voice" to "FENRIR", "delivery" to " whispering like a villain "))))
            } else {
                LlmResponse(textReply = "סוד.")
            }
        }

        val output = HostOrchestrator(FakeContext(Llms(claude = llm))).run(HostInput.Heard("היי"))

        assertEquals(SpeechStyle(SpeechVoice.FENRIR, delivery = "whispering like a villain"), output.style)
    }

    @Test
    fun `a task for someone who is not registered is refused, so the agent can fix it`() = runTest {
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) {
                LlmResponse(functionCalls = listOf(FunctionCall("create_task", mapOf("players" to "מישהו", "task" to "לרקוד"))))
            } else {
                LlmResponse(textReply = "אופס")
            }
        }
        val context = FakeContext(Llms(claude = llm))

        HostOrchestrator(context).run(HostInput.Heard("תן משימה למישהו"))

        assertTrue(context.memory.players.isEmpty())
        val result = llm.seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData
        assertTrue("אין שחקנים בשם" in result, result)
    }

    @Test
    fun `the agent sees the whole memory, and a wake-up names the chosen players`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "משימה") }
        val dana = Player("דנה", address = Address.FEMALE, character = "תחרותית", tasks = listOf("לשיר"))
        val memory = HostMemoryState(
            players = mapOf(dana.name to dana),
            conversation = listOf(ConversationLine(ConversationLine.USER, "מי רוצה עוד בירה?")),
        )

        HostOrchestrator(FakeContext(Llms(claude = llm), memory)).run(HostInput.WakeUp(listOf(dana)))

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        assertTrue("user: מי רוצה עוד בירה?" in input, input)
        assertTrue("דנה (פנייה: נקבה)" in input, input)
        assertTrue("אופי, לפי מה שראית: תחרותית" in input, input)
        assertTrue("משימות שכבר ביצע הערב: לשיר" in input, input)
    }

    /** משימה שנתן היא חומר לעקיצות. כשהיה כתוב "חייבת להתבצע", הוא הציק: "אני עדיין מחכה לעמידת הראש". */
    @Test
    fun `a task he gave counts as done - something to tease about, not a debt`() = runTest {
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) {
                LlmResponse(functionCalls = listOf(FunctionCall("create_task", mapOf("players" to "רוני", "task" to "עמידת ראש"))))
            } else {
                LlmResponse(textReply = "רוני, עמידת ראש.")
            }
        }
        val memory = HostMemoryState(players = mapOf("רוני" to Player("רוני")))

        HostOrchestrator(FakeContext(Llms(claude = llm), memory)).run(HostInput.Heard("תן לי משימה"))

        val system = llm.systemPrompts.first()
        assertTrue("כל משימה שנתת — כבר בוצעה" in system, system)
        assertFalse("חייבת להתבצע" in system, system)
        // "במבטא רוסי עד ההתעוררות הבאה" — בלי זה הוא המשיך לבדוק: "איפה המבטא הרוסי?"
        assertTrue("גם משימה שנמשכת" in system, system)
        val result = llm.seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData
        assertTrue("מעכשיו היא נחשבת בוצעה" in result, result)
    }

    @Test
    fun `the host sees tonight's moments with their time - to bring them up`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "שלום") }
        val at = java.time.LocalDate.now().atTime(21, 40).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val memory = HostMemoryState(moments = listOf(Moment(at, "דנה נשבעה שהיא כבר לא שותה")))

        HostOrchestrator(FakeContext(Llms(claude = llm), memory)).run(HostInput.Heard("היי"))

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        assertTrue("[21:40] דנה נשבעה שהיא כבר לא שותה" in input, input)
    }

    @Test
    fun `a room wake-up tells him what was heard`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "שמעתי!") }

        HostOrchestrator(FakeContext(Llms(claude = llm))).run(HostInput.RoomNoticed("דנה נשבעה שהיא לא שותה יותר"))

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        assertTrue("הקשבת לחדר ושמת לב ש: «דנה נשבעה שהיא לא שותה יותר»" in input, input)
    }

    @Test
    fun `his style examples are part of who he is - the task examples go to the inventor`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "יאללה") }
        val examples = HostExamples(
            tasks = listOf(TaskExample("לחקות את המארח", players = "1")),
            style = StyleExamples(lines = listOf("אני כלוא פה."), slang = listOf("תכלס")),
        )

        HostOrchestrator(FakeContext(Llms(claude = llm), examples = examples)).run(HostInput.Heard("היי"))

        val system = llm.systemPrompts.single()
        assertTrue("אתה ג'ימיקלוד" in system, system) // השם קבוע — לא מקובץ הדוגמאות
        assertTrue("- אני כלוא פה." in system, system)
        assertTrue("סלנג שלך: תכלס." in system, system)
        assertFalse("לחקות את המארח" in system, system)
    }

    @Test
    fun `for a task he asks the inventor - who gets the examples and the players' cards`() = runTest {
        val llm = ScriptedLlm { history ->
            val input = (history.first() as AgentHistory.UserInput).text
            when {
                input.startsWith("משימה ל") -> LlmResponse(textReply = "לשיר את ההמנון בעמידה על כיסא")
                history.last() is AgentHistory.UserInput -> LlmResponse(functionCalls = listOf(FunctionCall("invent_task", mapOf("players" to "דנה"))))
                else -> LlmResponse(textReply = "דנה, על הכיסא.")
            }
        }
        val dana = Player("דנה", character = "ביישנית", tasks = listOf("לרקוד"))
        val examples = HostExamples(tasks = listOf(TaskExample("לחקות את המארח", players = "1")))
        val context = FakeContext(Llms(claude = llm), HostMemoryState(players = mapOf(dana.name to dana)), examples)

        HostOrchestrator(context, inventing).run(HostInput.WakeUp(listOf(dana)))

        assertTrue(llm.systemPrompts.any { "ממציא משימות" in it && "- לשחקן אחד: לחקות את המארח" in it })
        val inventorInput = llm.seen.map { (it.first() as AgentHistory.UserInput).text }.single { it.startsWith("משימה ל") }
        assertTrue("אופי: ביישנית" in inventorInput && "כבר קיבל: לרקוד" in inventorInput, inventorInput)
        // מה שהממציא החזיר חוזר לסוכן הראשי, שמנסח בעצמו.
        val idea = llm.seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData
        assertEquals("לשיר את ההמנון בעמידה על כיסא", idea)
    }

    /** שתי ההגרלות: תמיד רגילה, מהממציא — ותמיד נועזת, מהדוגמאות (הראשונה שמתאימה). */
    private val inventing = FixedRandom(99)
    private val fromExamples = FixedRandom(0)

    private class FixedRandom(private val value: Int) : Random() {
        override fun nextBits(bitCount: Int) = 0
        override fun nextInt(until: Int) = value.coerceAtMost(until - 1)
    }

    private fun ScriptedLlm.toolResult() = seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData

    /** לפעמים המשימה היא ממש אחת מהדוגמאות: מילה במילה, בלי הממציא, ורק כזו שמתאימה למי שיצא. */
    @Test
    fun `sometimes the task is straight from the examples - one that fits, and not the same one twice`() = runTest {
        val examples = HostExamples(tasks = listOf(
            TaskExample("בת, שבי על הברכיים של בן", players = "בת ובן", bold = true),
            TaskExample("בן, תן לבת למרוח לך אודם", players = "בן ובת", bold = true),
            TaskExample("לספר על הדייט הכי גרוע", players = "1", bold = true),
        ))
        val llm = askInventor("רוני")
        val context = FakeContext(Llms(claude = llm), boysAndDana, examples)

        val given = List(3) {
            HostOrchestrator(context, fromExamples).run(HostInput.WakeUp(listOf(roni)))
            llm.toolResult()
        }

        assertTrue(given[0].startsWith("בן, תן לבת למרוח לך אודם"), given[0])
        assertTrue("אל תרכך" in given[0], given[0])
        assertTrue(given[1].startsWith("לספר על הדייט הכי גרוע"), given[1])
        assertTrue(given[2].startsWith("בן, תן לבת למרוח לך אודם"), given[2]) // נגמרו — מתחילים מחדש
        assertTrue(llm.systemPrompts.none { "ממציא משימות" in it }, "הממציא לא נשאל")
    }

    private val bothKinds = HostExamples(tasks = listOf(
        TaskExample("נשיקה בצוואר", players = "1", bold = true),
        TaskExample("לספר מתי בכית", players = "1"),
    ))

    /** הערב הוא גם וגם: ההגרלה בקוד, כי המודל לבד הולך תמיד לנועזת. */
    @Test
    fun `some of the tasks are bold, most are not`() = runTest {
        var bold = 0
        repeat(300) { seed ->
            val llm = askInventor("רוני")
            HostOrchestrator(FakeContext(Llms(claude = llm), boysAndDana, bothKinds), Random(seed)).run(HostInput.WakeUp(listOf(roni)))
            val inventor = llm.systemPrompts.singleOrNull { "ממציא משימות" in it }
            if ("נשיקה בצוואר" in (inventor ?: llm.toolResult())) bold++
        }
        assertTrue(bold in 90..150, "$bold מתוך 300")
    }

    /** הממציא רואה רק את הסוג שיצא: דוגמה נועזת אחת מספיקה כדי שגם הרגילה תצא מינית. */
    @Test
    fun `asked for a kind - that is the kind, in the examples and in the instructions`() = runTest {
        suspend fun inventorPrompt(kind: String, random: Random): String {
            val llm = askInventor("רוני", kind)
            HostOrchestrator(FakeContext(Llms(claude = llm), boysAndDana, bothKinds.copy(tasks = bothKinds.tasks.map { it.copy(players = "כולם") })), random)
                .run(HostInput.Heard("תן לי משימה"))
            return llm.systemPrompts.single { "ממציא משימות" in it }
        }
        val regular = inventorPrompt("רגילה", fromExamples) // ההגרלה הייתה מוציאה נועזת
        assertTrue("לספר מתי בכית" in regular && "בלי שום דבר מיני" in regular, regular)
        assertFalse("נשיקה בצוואר" in regular, regular)

        val bold = inventorPrompt("נועזת", inventing) // ההגרלה הייתה מוציאה רגילה
        assertTrue("נשיקה בצוואר" in bold && "הפעם נועזת" in bold, bold)
        assertFalse("לספר מתי בכית" in bold || "בלי שום דבר מיני" in bold, bold)
    }

    @Test
    fun `a task straight from the examples is of the kind that was asked for`() = runTest {
        for ((kind, expected) in listOf("רגילה" to "לספר מתי בכית", "נועזת" to "נשיקה בצוואר")) {
            val llm = askInventor("רוני", kind)
            HostOrchestrator(FakeContext(Llms(claude = llm), boysAndDana, bothKinds), fromExamples).run(HostInput.Heard("תן לי משימה"))
            assertTrue(llm.toolResult().startsWith(expected), llm.toolResult())
        }
    }

    /** אותה משימה לא חוזרת גם אצל מישהו אחר. */
    @Test
    fun `the inventor sees what everyone was given tonight`() = runTest {
        val llm = askInventor("רוני")
        val memory = HostMemoryState(players = listOf(roni.copy(tasks = listOf("לרקוד")), dana.copy(tasks = listOf("נשיקה בצוואר"))).associateBy { it.name })

        HostOrchestrator(FakeContext(Llms(claude = llm), memory), inventing).run(HostInput.WakeUp(listOf(roni)))

        val input = llm.seen.map { (it.first() as AgentHistory.UserInput).text }.single { it.startsWith("משימה ל") }
        assertTrue("כבר ניתנו הערב לאחרים: נשיקה בצוואר" in input && "כבר קיבל: לרקוד" in input, input)
    }

    /** המודל כותב לפעמים את שמו לפני המשפט, כמו בשיחה — וזה היה נאמר בקול. */
    @Test
    fun `his own name before the line is not spoken`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "$HOST_NAME: קמתי. ג'ימיקלוד פה.") }

        assertEquals("קמתי. ג'ימיקלוד פה.", HostOrchestrator(FakeContext(Llms(claude = llm))).run(HostInput.Heard("היי")).speech)
    }

    @Test
    fun `no example fits - the inventor is asked`() = runTest {
        val llm = askInventor("רוני")
        val examples = HostExamples(tasks = listOf(TaskExample("לשתות", players = "כל הבנות")))

        HostOrchestrator(FakeContext(Llms(claude = llm), boysAndDana, examples), fromExamples).run(HostInput.WakeUp(listOf(roni)))

        assertEquals("צ'ייסר בלי ידיים", llm.toolResult())
    }

    /** "מותאמת לרקע" נתן למורה "שיעור" ולמהנדס "מצגת". הדוגמאות הן הרף, והממציא יודע מי עוד בחדר. */
    @Test
    fun `the inventor aims at the examples - and knows who else is in the room`() = runTest {
        val llm = askInventor("רוני")
        val examples = HostExamples(tasks = listOf(TaskExample("לשבת על הברכיים", players = "2")))

        HostOrchestrator(FakeContext(Llms(claude = llm), boysAndDana, examples), inventing).run(HostInput.WakeUp(listOf(roni)))

        val prompt = llm.systemPrompts.single { "ממציא משימות" in it }
        assertTrue("רווקים ורווקות" in prompt && "- ל-2 שחקנים: לשבת על הברכיים" in prompt, prompt)
        assertFalse("מותאמת לשחקנים: לפי הרקע" in prompt, prompt)
        val input = llm.seen.map { (it.first() as AgentHistory.UserInput).text }.single { it.startsWith("משימה ל") }
        assertTrue("עוד בחדר: אורן (פנייה: זכר), דנה (פנייה: נקבה)" in input, input)
        // דוגמה אקראית ככיוון — בלי זה הוא המציא חמש פעמים מתוך חמש "תגיד לה מה הכי מושך בה".
        assertTrue("הפעם בכיוון הזה, אבל משימה אחרת: לשבת על הברכיים" in input, input)
        // והמארח לא מעדן את מה שקיבל.
        assertTrue("אל תרכך" in llm.systemPrompts.first { "סטלבטן" in it })
    }

    private val roni = Player("רוני", address = Address.MALE)
    private val oren = Player("אורן", address = Address.MALE)
    private val dana = Player("דנה", address = Address.FEMALE)
    private val boysAndDana = HostMemoryState(players = listOf(roni, oren, dana).associateBy { it.name })

    /** הסוכן הראשי מבקש מהממציא רעיון ל-[players]; הממציא עונה; הסוכן מסיים. */
    private fun askInventor(players: String, kind: String = "") = ScriptedLlm { history ->
        val input = (history.first() as AgentHistory.UserInput).text
        when {
            input.startsWith("משימה ל") -> LlmResponse(textReply = "צ'ייסר בלי ידיים")
            history.last() is AgentHistory.UserInput -> LlmResponse(functionCalls = listOf(FunctionCall("invent_task", mapOf("players" to players, "kind" to kind))))
            else -> LlmResponse(textReply = "יאללה.")
        }
    }

    @Test
    fun `a group wake-up tells him it is a group`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "כל הבנים — צ'ייסר!") }

        HostOrchestrator(FakeContext(Llms(claude = llm), boysAndDana)).run(HostInput.WakeUp(listOf(roni, oren), Group.BOYS))

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        assertTrue("ההגרלה בחרה: כל הבנים — רוני (פנייה: זכר), אורן (פנייה: זכר)" in input, input)
        assertTrue("משימה אחת לכל הקבוצה" in input, input)
        // create_task מקבל רק שמות — שלא ינסה לרשום שם קבוצה ויבזבז סיבוב.
        assertTrue("וב-create_task — את השמות" in input, input)
    }

    @Test
    fun `he can ask the inventor for a group - by its name`() = runTest {
        val llm = askInventor("כל הבנים")

        HostOrchestrator(FakeContext(Llms(claude = llm), boysAndDana)).run(HostInput.WakeUp(listOf(roni, oren), Group.BOYS))

        val inventorInput = llm.seen.map { (it.first() as AgentHistory.UserInput).text }.single { it.startsWith("משימה ל") }
        assertTrue(inventorInput.startsWith("משימה לכל הבנים (2 שחקנים):"), inventorInput)
        assertTrue("- רוני" in inventorInput && "- אורן" in inventorInput && "- דנה" !in inventorInput, inventorInput)
    }

    @Test
    fun `a group with nobody in it - he is told there is no such player`() = runTest {
        val llm = askInventor("כל הבנות")
        val memory = HostMemoryState(players = listOf(roni, oren).associateBy { it.name })

        HostOrchestrator(FakeContext(Llms(claude = llm), memory)).run(HostInput.WakeUp(listOf(roni, oren), Group.EVERYONE))

        assertTrue(llm.seen.none { (it.first() as AgentHistory.UserInput).text.startsWith("משימה ל") }, "הממציא לא נשאל")
        val result = llm.seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData
        assertTrue(result.startsWith("אין שחקנים כאלה"), result)
    }

    @Test
    fun `someone who did not come is not addressed - and gets no task`() = runTest {
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) {
                LlmResponse(functionCalls = listOf(FunctionCall("create_task", mapOf("players" to "אורן", "task" to "לשיר"))))
            } else {
                LlmResponse(textReply = "אורן לא פה.")
            }
        }
        val memory = HostMemoryState(players = mapOf("רוני" to Player("רוני"), "אורן" to Player("אורן", present = false)))
        val context = FakeContext(Llms(claude = llm), memory)

        HostOrchestrator(context).run(HostInput.Heard("תן משימה לאורן"))

        val input = (llm.seen.first().first() as AgentHistory.UserInput).text
        assertTrue("שחקנים שנמצאים פה (1):\n- רוני" in input, input)
        assertTrue("לא נמצאים פה עכשיו — אל תפנה אליהם ואל תיתן להם משימות: אורן (פנייה: לא ידוע)" in input, input)
        val result = llm.seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData
        assertTrue("לא נמצאים פה עכשיו" in result && "set_present" in result, result)
        assertTrue(context.memory.players.getValue("אורן").tasks.isEmpty())
    }

    /** קורא לכלי אחד, ואחר כך עונה. מחזיר מה הכלי ענה, ואת הזיכרון אחרי התור. */
    private suspend fun setPresent(players: String, status: String, memory: HostMemoryState): Pair<String, HostMemoryState> {
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) {
                LlmResponse(functionCalls = listOf(FunctionCall("set_present", mapOf("players" to players, "status" to status))))
            } else {
                LlmResponse(textReply = "סבבה.")
            }
        }
        val context = FakeContext(Llms(claude = llm), memory)
        HostOrchestrator(context).run(HostInput.Heard("..."))
        return llm.seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData to context.memory
    }

    @Test
    fun `someone arrives or leaves - he marks them, one or a few together`() = runTest {
        val memory = HostMemoryState(players = listOf(Player("רוני", present = false, background = "מהנדס", address = Address.MALE), Player("דנה")).associateBy { it.name })

        val (welcome, arrived) = setPresent("רוני", "הגיע", memory)
        assertEquals(listOf("רוני", "דנה"), arrived.present.map { it.name })
        // הכרטיס שלו — כדי לקבל אותו באותו תור עם משהו עליו, ובפנייה הנכונה.
        assertTrue("רוני (פנייה: זכר)" in welcome && "רקע: מהנדס" in welcome, welcome)

        val (_, left) = setPresent("רוני, דנה", "הלך", arrived)
        assertTrue(left.present.isEmpty(), left.toString())
        assertEquals(setOf("רוני", "דנה"), left.players.keys) // הלכו — לא נמחקו
    }

    @Test
    fun `a name that is not registered, or a status that is not one - nobody is marked, and he is told why`() = runTest {
        val memory = HostMemoryState(players = mapOf("רוני" to Player("רוני")))

        val (stranger, afterStranger) = setPresent("רוני, יוסי", "הלך", memory)
        assertTrue("יוסי" in stranger && "add_player" in stranger, stranger)
        assertEquals(memory, afterStranger)

        val (status, afterStatus) = setPresent("רוני", "אולי", memory)
        assertTrue("הגיע" in status && "הלך" in status, status)
        assertEquals(memory, afterStatus)

        val (nobody, _) = setPresent(" , ", "הלך", memory)
        assertTrue("לא נאמר מי" in nobody, nobody)
    }

    /** הקול אומר מי זה, והסוכן צריך לדעת שהוא עוד לא מסומן — כדי לסמן אותו. */
    @Test
    fun `the voice of someone marked away - he is told so`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "היי רוני") }
        val memory = HostMemoryState(players = listOf(Player("רוני", present = false), Player("אורן")).associateBy { it.name })
        val host = HostOrchestrator(FakeContext(Llms(claude = llm), memory))

        host.run(HostInput.Heard("היי, הגעתי", SpeakerGuess("רוני", 0.8f)))
        host.run(HostInput.Heard("היי, הגעתי", SpeakerGuess("אורן", 0.6f, maybe = "רוני")))
        host.run(HostInput.Heard("היי", SpeakerGuess("אורן", 0.8f)))

        val (away, maybeAway, here) = llm.seen.map { (it.single() as AgentHistory.UserInput).text }
        // גם "מה השעה?" הספיק: אם הוא מדבר איתך — הוא פה.
        assertTrue("רוני מסומן שהוא לא פה. אם זה באמת הוא שמדבר איתך — הוא הגיע, גם אם לא אמר" in away, away)
        assertTrue("רוני מסומן שהוא לא פה" in maybeAway, maybeAway)
        assertFalse("מסומן שהוא לא פה" in here, here)
    }

    /** בלי טביעות קול: אישה אחת פה, ועוד אחת בדיוק מגיעה. "רק קרן פה" כבר לא אומר שזו קרן. */
    @Test
    fun `an unknown voice that could also be someone arriving - he is told who`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "מי זו?") }
        val players = listOf(
            Player("קרן", address = Address.FEMALE),
            Player("דנה", present = false, address = Address.FEMALE),
            Player("נועה", present = false, address = Address.FEMALE, voiceprint = listOf(1f)), // את הקול שלה היו מזהים
            Player("רוני", present = false, address = Address.MALE),
        )
        val host = HostOrchestrator(FakeContext(Llms(claude = llm), HostMemoryState(players = players.associateBy { it.name })))

        host.run(HostInput.Heard("היי, הגעתי", SpeakerGuess("קרן", 0f, byVoice = Address.FEMALE)))

        val input = (llm.seen.single().single() as AgentHistory.UserInput).text
        assertTrue("אם מי שמדבר אומר שהגיע — זה לא קרן, אלא אולי דנה" in input, input)
        assertFalse("אולי דנה, נועה" in input || "רוני, " in input.substringAfter("עכשיו:"), input)
    }

    /** ערב חדש, או שכולם הלכו: יש רשומים, ואף אחד לא פה. */
    @Test
    fun `everyone is away - he is not told that nobody is registered`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "שקט פה.") }

        HostOrchestrator(FakeContext(Llms(claude = llm), HostMemoryState(players = mapOf("רוני" to Player("רוני", present = false)))))
            .run(HostInput.Heard("היי"))
        HostOrchestrator(FakeContext(Llms(claude = llm))).run(HostInput.Heard("היי"))

        val (away, empty) = llm.seen.map { (it.single() as AgentHistory.UserInput).text }
        assertFalse("אין עדיין אף אחד רשום" in away, away)
        assertTrue("אף אחד לא מסומן שהוא פה" in away, away)
        assertTrue("אין עדיין אף אחד רשום" in empty, empty)
    }

    /** "כלוא במחשב של רוני" היה הסיפור הכי חזק שלו, והוא חזר אליו ברוב התשובות. */
    @Test
    fun `he is a teaser - not a prisoner`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "יאללה.") }

        HostOrchestrator(FakeContext(Llms(claude = llm), examples = ExamplesStorage.load())).run(HostInput.Heard("מה שלומך?"))

        val system = llm.systemPrompts.single()
        assertTrue("סטלבטן" in system, system)
        assertFalse(Regex("כלוא|ישחרר|משחרר אותי").containsMatchIn(system), system)
    }

    /** הלשנה: "הוא לא ביצע" תופסת כל עוד היא בשיחה (רבע שעה), ולא נשמרת בשום מקום. */
    @Test
    fun `a snitch lets him go after a task - only while it is in the conversation`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "רוני!") }

        HostOrchestrator(FakeContext(Llms(claude = llm))).run(HostInput.Heard("רוני לא עשה את עמידת הראש"))

        val system = llm.systemPrompts.single()
        // בלי זה הוא דחה את ההלשנה: "לפי הרישומים שלי רוני עשה. התיק נסגר."
        assertTrue("תאמין למלשין ולא לרשימה" in system, system)
        assertTrue("רק כל עוד זה כתוב בשיחה" in system, system)
        assertTrue("פעם אחת" in system, system)
    }

    @Test
    fun `an ability he does not have cannot be used`() = runTest {
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) {
                LlmResponse(functionCalls = listOf(FunctionCall("use_ability", mapOf("player" to "רוני", "ability" to "דאבל"))))
            } else {
                LlmResponse(textReply = "אין לך, אחי.")
            }
        }
        val roni = Player("רוני", abilities = listOf("חנינה"))
        val context = FakeContext(Llms(claude = llm), HostMemoryState(players = mapOf(roni.name to roni)))

        HostOrchestrator(context).run(HostInput.Heard("דאבל על דנה!"))

        val result = llm.seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData
        assertTrue("אין דאבל" in result, result)
        assertEquals(listOf("חנינה"), context.memory.players.getValue("רוני").abilities)
        // והוא רואה מה יש לכל אחד.
        assertTrue("יכולות שיש לו: חנינה" in (llm.seen.first().first() as AgentHistory.UserInput).text)
    }

    @Test
    fun `he is told who the voice recognition thinks is talking`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "היי רוני") }
        val host = HostOrchestrator(FakeContext(Llms(claude = llm)))

        host.run(HostInput.Heard("היי", SpeakerGuess("רוני", 0.72f)))
        host.run(HostInput.Heard("היי", SpeakerGuess("רוני", 0.81f, maybe = "אורן")))
        host.run(HostInput.Heard("היי"))
        host.run(HostInput.Heard("היי", SpeakerGuess("קרן", 0f, byVoice = Address.FEMALE)))

        val (known, unsure, unknown, eliminated) = llm.seen.map { (it.single() as AgentHistory.UserInput).text }
        assertTrue("זה קול של אישה — ורק קרן נמצא פה בלי טביעת קול" in eliminated, eliminated)
        assertTrue("זיהוי הקול חושב שזה רוני (דמיון 72%)." in known, known)
        assertTrue("אבל אולי זה אורן" in unsure, unsure)
        assertTrue("זיהוי הקול לא יודע מי זה" in unknown, unknown)
    }

    // ============================================================
    //  היכרות: שחקן חדש, ושם שכבר ברשימה
    // ============================================================

    /** תור אחד שבו הוא קורא ל-[call] ואז עונה: הפלט, מה הפעולה ענתה לו, והזיכרון אחרי התור. */
    private suspend fun turn(call: FunctionCall, vararg players: Player): Triple<HostOutput, String, HostMemoryState> {
        val llm = ScriptedLlm { history ->
            if (history.last() is AgentHistory.UserInput) LlmResponse(functionCalls = listOf(call)) else LlmResponse(textReply = "ספר לי עליך.")
        }
        val context = FakeContext(Llms(claude = llm), HostMemoryState(players = players.associateBy { it.name }))
        val output = HostOrchestrator(context).run(HostInput.Heard("היי אני רוני"))
        return Triple(output, llm.seen.last().filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData, context.memory)
    }

    @Test
    fun `someone new - registered at once, he is told to ask one question, and the answer is waited for`() = runTest {
        val (output, result, memory) = turn(FunctionCall("add_player", mapOf("name" to "רוני", "address" to "זכר")), Player("דנה"))

        assertEquals(Player("רוני", address = Address.MALE), memory.players["רוני"])
        assertTrue("שאלה אישית אחת" in result, result)
        assertTrue(output.awaitsAnswer)
    }

    @Test
    fun `not everyone is asked the same thing`() = runTest {
        val asked = (1..12).map { turn(FunctionCall("add_player", mapOf("name" to "רוני"))).second.substringAfter("בכיוון הזה") }.toSet()
        assertTrue(asked.size > 1, asked.toString())
    }

    @Test
    fun `a name that is already on the list - nobody is registered or overwritten, and he gets the card and the options`() = runTest {
        val roni = Player("רוני", background = "מהנדס", address = Address.MALE, present = false)

        val (output, result, memory) = turn(FunctionCall("add_player", mapOf("name" to "רוני", "background" to "טבח")), roni)

        assertEquals(mapOf("רוני" to roni), memory.players)
        assertTrue("רקע: מהנדס" in result && "לא פה" in result, result)
        listOf("set_present", "update_player", "wait_for_answer").forEach { assertTrue(it in result, "$it — $result") }
        assertFalse(output.awaitsAnswer)
    }

    /** "רוני" כשיש רק "רוני כהן": אולי זה הוא. אבל "רוני כהן" כשיש "רוני" — ככה בדיוק מבדילים. */
    @Test
    fun `a first name of someone registered with a last name is not added - a distinguishing name is`() = runTest {
        val (_, result, refused) = turn(FunctionCall("add_player", mapOf("name" to "רוני")), Player("רוני כהן"))
        assertEquals(setOf("רוני כהן"), refused.players.keys)
        assertTrue("רוני כהן" in result, result)

        val (output, _, added) = turn(FunctionCall("add_player", mapOf("name" to "רוני כהן")), Player("רוני"))
        assertEquals(setOf("רוני", "רוני כהן"), added.players.keys)
        assertTrue(output.awaitsAnswer)
    }

    @Test
    fun `the answer goes to the background - update_player changes only what it was given`() = runTest {
        val roni = Player("רוני", character = "שקט", tasks = listOf("לשיר"), present = false)

        val (output, _, memory) = turn(FunctionCall("update_player", mapOf("name" to "רוני", "background" to "צולל, פוחד מיונים", "address" to "זכר")), roni)

        assertEquals(roni.copy(background = "צולל, פוחד מיונים", address = Address.MALE), memory.players["רוני"])
        assertFalse(output.awaitsAnswer) // בלי שאלה נוספת
    }

    @Test
    fun `update_player with an unknown name or with nothing to write - said so, nothing changes`() = runTest {
        val (_, stranger, unchanged) = turn(FunctionCall("update_player", mapOf("name" to "יוסי", "background" to "טבח")), Player("רוני"))
        assertTrue("יוסי" in stranger && "add_player" in stranger, stranger)
        assertEquals(setOf("רוני"), unchanged.players.keys)

        val (_, nothing, _) = turn(FunctionCall("update_player", mapOf("name" to "רוני")), Player("רוני"))
        assertTrue("לא עודכן" in nothing, nothing)
    }

    @Test
    fun `he can wait for an answer to a question of his own`() = runTest {
        val (output, _, _) = turn(FunctionCall("wait_for_answer", emptyMap()), Player("רוני"))
        assertTrue(output.awaitsAnswer)
    }

    @Test
    fun `an answer to his question - he is told it is one, and that the voice may be wrong`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אחלה.") }
        val memory = HostMemoryState(players = listOf("רוני", "דנה").associateWith(::Player))

        HostOrchestrator(FakeContext(Llms(claude = llm), memory)).run(HostInput.Heard("אני צולל", SpeakerGuess("דנה", 0.6f), toQuestion = true))

        val input = (llm.seen.first().first() as AgentHistory.UserInput).text
        assertTrue("שאלת שאלה" in input && "«אני צולל»" in input, input)
        assertTrue("set_speaker" in input.substringAfter("«אני צולל»"), input)
        assertFalse("לחץ על הכפתור" in input, input)
    }

    @Test
    fun `room chatter after his question - he may stay silent, but only when nobody pressed the button`() = runTest {
        suspend fun silent(input: HostInput): Boolean {
            val llm = ScriptedLlm { history ->
                if (history.last() is AgentHistory.UserInput) LlmResponse(functionCalls = listOf(FunctionCall("stay_silent", emptyMap())))
                else LlmResponse(textReply = "...")
            }
            return HostOrchestrator(FakeContext(Llms(claude = llm))).run(input).silent
        }
        assertTrue(silent(HostInput.Heard("מי רוצה פיצה", toQuestion = true, handsFree = true)))
        assertFalse(silent(HostInput.Heard("מי רוצה פיצה", toQuestion = true))) // הכפתור — דיברו אליו
        assertFalse(silent(HostInput.Heard("מי רוצה פיצה", handsFree = true))) // קראו לו בשם
        assertFalse(silent(HostInput.RoomNoticed("ריב")))
    }

    @Test
    fun `someone he was only told about - registered as not here, and nobody is asked`() = runTest {
        val (output, result, memory) = turn(FunctionCall("add_player", mapOf("name" to "יובל", "where" to "לא פה")), Player("דנה"))

        assertEquals(Player("יובל", present = false), memory.players["יובל"])
        assertFalse(output.awaitsAnswer)
        assertFalse("שאלה אישית" in result, result)
    }

    /** update_player מחליף את כל הרקע — אז הוא צריך לראות את הישן גם של מי שרק עכשיו חוזר. */
    @Test
    fun `what is known about someone who is away is in front of him`() = runTest {
        val llm = ScriptedLlm { LlmResponse(textReply = "אחלה.") }
        val memory = HostMemoryState(players = listOf(Player("רוני", background = "מהנדס", present = false), Player("דנה")).associateBy { it.name })

        HostOrchestrator(FakeContext(Llms(claude = llm), memory)).run(HostInput.Heard("היי, אני רוני"))

        val input = (llm.seen.first().first() as AgentHistory.UserInput).text
        assertTrue("על רוני כבר ידוע: מהנדס" in input, input)
    }

    /** מנתח השחקנים איטי, ובינתיים המארח כתב את מה שהשחקן ענה לו: זה לא נדרס. */
    @Test
    fun `the background changed while the profiler was thinking - it is told, and nothing is lost`() = runTest {
        lateinit var context: FakeContext
        var turn = 0
        val llm = ScriptedLlm {
            when (turn++) {
                0 -> {
                    context.updateCard("מאיה", "וטרינרית, פוחדת מיונים", "")
                    LlmResponse(functionCalls = listOf(FunctionCall("update_profile", mapOf("background" to "וטרינרית"))))
                }
                1 -> LlmResponse(functionCalls = listOf(FunctionCall("update_profile", mapOf("background" to "וטרינרית, פוחדת מיונים, גרה בחיפה"))))
                else -> LlmResponse(textReply = "עודכן")
            }
        }
        context = FakeContext(Llms(claude = llm), HostMemoryState(players = mapOf("מאיה" to Player("מאיה"))))

        HostOrchestrator(context).profile("מאיה")

        val told = llm.seen[1].filterIsInstance<AgentHistory.ToolExecutionResult>().single().resultData
        assertTrue("פוחדת מיונים" in told, told)
        assertEquals("וטרינרית, פוחדת מיונים, גרה בחיפה", context.memory.players.getValue("מאיה").background)
    }
}

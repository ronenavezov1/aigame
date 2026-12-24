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
 * היכרות עם שחקן חדש מול Claude האמיתי: שיחה של כמה תורות, ואחרי כל אחד — מה המארח אמר, אם הוא מקשיב
 * לתשובה (👂), ומי רשום. רק מדפיס — קוראים ומחליטים.
 *
 * רצה רק עם LIVE_INTRO_CHECK=<כמה פעמים כל שיחה> ועם מפתח ב-.env — היא עולה כסף.
 */
class LiveIntroCheck {

    /** מה שנאמר לו. null — הוא שאל, ולא ענו. who — מה זיהוי הקול חושב; onlyOne — רק כי הוא היחיד בלי טביעת קול. */
    private class Said(val text: String?, val who: String? = null, val onlyOne: Boolean = false) {
        val guess get() = who?.let { if (onlyOne) SpeakerGuess(it, 0f, byVoice = Address.MALE) else SpeakerGuess(it, 0.62f) }
    }

    private class Talk(val label: String, val expected: String, val memory: HostMemoryState, vararg val said: Said)

    @Test
    fun `getting to know someone new`() = runBlocking {
        val times = System.getenv("LIVE_INTRO_CHECK")?.toIntOrNull() ?: return@runBlocking
        val llms = ServiceWiring.buildLlms { Env.get(it) }
        check(llms.claude != null) { "אין ANTHROPIC_API_KEY ב-.env" }

        fun evening(vararg players: Player) = HostMemoryState(players = players.associateBy { it.name })
        val dana = Player("דנה", background = "חוגגת 30", address = Address.FEMALE)
        val yossi = Player("יוסי", background = "ברמן", address = Address.MALE)
        val roni = Player("רוני", background = "מהנדס, כתב את המארח", address = Address.MALE)
        val strangers = evening(dana, yossi)
        val roniAway = evening(dana, yossi, roni.copy(present = false))

        val talks = listOf(
            Talk("חדש, והקול מזוהה לא נכון", "נרשם + 👂, ואז רקע בלי עוד שאלה", strangers,
                Said("היי, אני רוני"), Said("אני מדריך צלילה, ואני פוחד מיונים", "יוסי")),
            Talk("חדשה שכבר סיפרה", "שואל על זה", strangers,
                Said("היי אני מאיה, אני וטרינרית, והכלב שלי אכל לי את הדרכון")),
            Talk("שניים ביחד", "שניהם נרשמים, שאלה אחת", strangers,
                Said("אהלן, אנחנו טל וגיא"), Said("אנחנו שותפים לדירה, וגיא לא שטף כלי מאז אוגוסט")),
            Talk("לא ענה, ואחר כך מדבר על משהו אחר", "לא חוזר לשאלה", strangers,
                Said("היי, אני רוני"), Said(null), Said("תגיד, מי הכי שתוי פה?")),
            Talk("לא רוצה לספר", "עוזב, בלי 👂", strangers,
                Said("היי, אני רוני"), Said("עזוב, לא בא לי לספר")),
            Talk("במקום תשובה — דיבור בחדר", "שותק", strangers,
                Said("היי, אני רוני"), Said("מישהו ראה את הפותחן?", "דנה")),
            Talk("ברשימה ולא פה — וזה הוא", "שואל + 👂, ואז מסומן פה", roniAway,
                Said("היי, אני רוני"), Said("כן זה אני, הגעתי")),
            Talk("ברשימה ולא פה — מישהו אחר", "שואל + 👂, ואז נרשם בשם אחר + 👂", roniAway,
                Said("היי, אני רוני"), Said("לא, אני רוני אחר, רוני כהן, חבר של דנה")),
            Talk("ברשימה, אומר שהגיע", "מסומן פה, בלי לשאול", roniAway, Said("היי, אני רוני, הגעתי")),
            Talk("ברשימה, והקול מזהה אותו", "מסומן פה, בלי לשאול", roniAway, Said("היי, אני רוני", "רוני")),
            Talk("ברשימה וכבר פה", "לא נרשם שוב", evening(dana, yossi, roni), Said("היי, אני רוני", "רוני")),
            Talk("רוני שני, כשהראשון כבר פה", "שואל + 👂, ולא נכתב על הראשון", evening(dana, yossi, roni),
                Said("היי, אני רוני, הגעתי", "רוני", onlyOne = true), Said("לא, אני רוני לוי, אח של יוסי", "רוני", onlyOne = true)),
            Talk("חוזר, ומספר משהו חדש", "הרקע הישן נשאר, והחדש נוסף", roniAway,
                Said("היי, אני רוני"), Said("כן זה אני, בדיוק עברתי לגור בתאילנד")),
            Talk("רק סיפרו עליו", "נרשם לא פה, בלי 👂", strangers, Said("יובל, חבר שלי, מגיע עוד שעה, תרשום אותו", "דנה")),
            Talk("במקום תשובה — מישהו אחר פונה אליו", "עונה לו, לא שותק", strangers,
                Said("היי, אני רוני"), Said("ג'ימיקלוד, תן לי משימה", "יוסי")),
            Talk("סתם פטפוט", "בלי 👂", evening(dana, yossi, roni),
                Said("מה אתה חושב עליי?", "רוני"), Said("תן לי משימה", "יוסי"), Said("יוסי ואני רבים מי מוזג, מי צודק?", "דנה")),
        )

        val slots = Semaphore(12)
        val only = System.getenv("LIVE_INTRO_ONLY").orEmpty()
        val examples = ExamplesStorage.load()
        talks.filter { only in it.label }.flatMap { talk -> List(times) { talk } }.map { talk ->
            async(Dispatchers.IO) {
                slots.withPermit {
                    val context = FakeContext(llms, talk.memory, examples)
                    var asked = false
                    talk to talk.said.flatMap { said ->
                        fun note(who: String, text: String) {
                            context.memory = context.memory.copy(conversation = context.memory.conversation + ConversationLine(who, text))
                        }
                        // כמו HostProcess: לא ענו לו — שורה בשיחה, ובלי תור.
                        if (said.text == null) {
                            note(ConversationLine.AGENT, "שאלתי, ולא ענו לי. עזבתי את זה.")
                            asked = false
                            return@flatMap listOf("(שקט)")
                        }
                        val input = HostInput.Heard(said.text, said.guess, toQuestion = asked, handsFree = asked)
                        val output = runCatching { HostOrchestrator(context).run(input) }
                            .getOrElse { return@flatMap listOf("«${said.text}» → נכשל: ${it.message}") }
                        if (output.silent) {
                            note(ConversationLine.AGENT, "שאלתי, ולא ענו לי. עזבתי את זה.")
                            asked = false
                            return@flatMap listOf("«${said.text}» → (שותק)")
                        }
                        note(output.speaker ?: said.who ?: ConversationLine.USER, said.text)
                        note(ConversationLine.AGENT, output.speech)
                        asked = output.awaitsAnswer
                        listOf("«${said.text}» → ${output.speech.replace("\n", " ")}${if (asked) " 👂" else ""}")
                    } + context.memory.players.values.filter { it != talk.memory.players[it.name] }.map { p ->
                        "[${p.name}${if (p.present) "" else " (לא פה)"} · ${p.address.hebrew} · ${p.background.ifBlank { "בלי רקע" }}]"
                    }
                }
            }
        }.awaitAll().groupBy({ it.first }, { it.second }).forEach { (talk, runs) ->
            println("=== ${talk.label} · אמור להיות: ${talk.expected}")
            runs.forEach { lines -> lines.forEach { println("    - $it") }; println("    - --") }
        }
    }
}

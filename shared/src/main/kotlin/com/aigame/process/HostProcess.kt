package com.aigame.process

import com.aiagent.lib.llm.LlmNonFatalException
import com.aiagent.lib.llm.LlmSendException
import com.aigame.objects.Ability
import com.aigame.objects.Address
import com.aigame.objects.ConversationLine
import com.aigame.objects.Draw
import com.aigame.objects.drawPlayers
import com.aigame.objects.HOST_NAME
import com.aigame.objects.HostEvent
import com.aigame.objects.HostExamples
import com.aigame.objects.Player
import com.aigame.objects.Task
import com.aigame.orchestrator.HostInput
import com.aigame.orchestrator.HostOrchestrator
import com.aigame.orchestrator.HostOrchestratorContext
import com.aigame.orchestrator.HostOutput
import com.aigame.orchestrator.Llms
import com.aigame.repository.FillerRepository
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.VoiceRepository
import com.aigame.state.AppStates
import com.aigame.state.Call
import com.aigame.state.CallStage
import com.aigame.state.Expression
import com.aigame.state.Phase
import com.aigame.state.Utterance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import kotlin.random.Random

private val log = LoggerFactory.getLogger("HostProcess")

// כמה זמן המארח נשאר ער אחרי שסיים, לפני שהוא חוזר לישון.
private const val STAY_AWAKE_MS = 6_000L

private const val MISHEARD = "מה? לא הבנתי."

// מה המארח אומר כשהסוכן לא עונה. קבוע — אין מודל שיכתוב אותו.
private const val NO_BRAIN = "אין לי מוח עדיין. מישהו צריך לשים מפתח בקובץ .env."
private const val BROKEN_BRAIN = "רגע, המוח שלי נתקע. תנסו שוב עוד שנייה."
private const val SLOW_BRAIN = "חשבתי יותר מדי ושכחתי מה רציתי להגיד. עוד פעם?"
private const val REFUSED = "על זה אני מדלג. מישהו אחר?"
// מה שנרשם בשיחה כשלא ענו לו על שאלה — כדי שלא יחזור עליה. לא נאמר בקול.
private const val NOT_ANSWERED = "שאלתי, ולא ענו לי. עזבתי את זה."
private const val NO_EARS = "שמעתי משהו, אבל אין לי עדיין אוזניים לעברית. אפשר להקליד ב'ערב'."

// ============================================================
//  המארח: מאזין לאירועים (events.hostEvents), ובכל תור בונה HostOrchestrator
//  חדש ומריץ אותו — עם הזיכרון העדכני. את מה שחזר הוא מיישם על המצב.
//  על כל תור — שתי שורות בשיחה: הקלט, והתשובה. את הפקודות (hear, wakeNow,
//  speechFinished) מקבל HostRepository.
//
//  קראו לו בשם (HostState.call) — הוא ה"פה", ו-WakeWordProcess האוזניים: אומר
//  משפט מוכן, ורק אחרי שסיים — listenForAnswer. התשובה שהגיעה — בלי משפט המתנה;
//  "לא ענו" — "טוב, לא משנה.". את השלבים שלו (CALLED, ANSWERING) הוא תמיד סוגר
//  (callEnded). בזמן קריאה — התעוררות והשכמה מהחדר נזרקות.
//
//  הוא שאל שאלה שהוא צריך את התשובה עליה (awaitsAnswer — שחקן חדש, "מי זה?") —
//  אותה הקשבה, בלי שקראו לו (ask). לא ענו, או שנשמע רק דיבור בחדר — בשקט.
//
//  ברקע גם: ער / ישן לפי הכפתור, ומשפטי ההמתנה מוקלטים בהדלקה הראשונה.
//  את הקול, הכתובית והפרצוף מציג המסך, לפי HostState.
// ============================================================

class HostProcess(
    scope: CoroutineScope,
    private val states: AppStates,
    private val host: HostRepository,
    private val memory: MemoryRepository,
    private val voice: VoiceRepository,
    private val fillers: FillerRepository,
    private val llms: Llms,
    private val examples: HostExamples,
    private val random: Random = Random.Default,
) : AppProcess(scope) {

    // מה שהסוכן מקבל: הזיכרון לקריאה מה-state ולכתיבה דרך MemoryRepository, ה-LLM-ים והדוגמאות.
    private val context: HostOrchestratorContext = HostContext(states, memory, llms, examples)

    override fun CoroutineScope.onStart() {
        // UNDISPATCHED: נרשם ל-events.hostEvents כבר עכשיו, כדי שאירוע ראשון לא יפוספס.
        launch(start = CoroutineStart.UNDISPATCHED) { handleEvents(background = this@onStart) }
        launch { wakeAndSleep() }
        // משפטי ההמתנה מוקלטים ברקע בהדלקה הראשונה, ונשמרים ב-data/fillers.
        launch { fillers.prepare() }
    }

    // ============================================================
    //  אירועים — אחד אחרי השני. אירוע שנכשל לא עוצר את הבאים.
    // ============================================================

    /** @param background איפה רץ מה שלא צריך לעכב את התור — מנתח השחקנים. נעצר ב-stop(). */
    private suspend fun handleEvents(background: CoroutineScope) {
        states.events.hostEvents.collect { event ->
            try {
                handle(event, background)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.error("טיפול באירוע נכשל: {}", event, e)
                host.awake()
            }
        }
    }

    private suspend fun handle(event: HostEvent, background: CoroutineScope) {
        when (event) {
            is HostEvent.Heard -> {
                // מי דיבר: מה שזיהוי הקול חושב, ואם הוא לא יודע — user. הסוכן יכול לתקן.
                val who = event.speaker?.name ?: ConversationLine.USER
                asAnswer { call ->
                    // הוקלד עוד לפני ששאל, וחיכה בתור — לא תשובה לשאלה: עונה כרגיל, וההקשבה לשאלה נסגרת.
                    val toQuestion = call?.question == true && event.question == call.at
                    // תשובה לקריאה או לשאלה שלו — בלי משפט המתנה: הוא כבר דיבר, והפרצוף חושב עד התשובה.
                    val isAnswer = toQuestion || call?.question == false
                    val input = HostInput.Heard(event.text, event.speaker, toQuestion, event.handsFree)
                    respond(input, ConversationLine(who, event.text), background, filler = !isAnswer)
                }
            }

            HostEvent.WakeUp -> {
                // בזמן קריאה — נזרקת: לשעון כבר יש מועד חדש, ואת הכפתור בפאנל אפשר ללחוץ שוב.
                if (states.hostState.value.call != null) {
                    log.info("התעוררות בזמן קריאה — נזרקת")
                    return
                }
                // בלי שחקנים שהגיעו אין למי לתת משימה. ממשיכים לישון.
                if (states.hostMemoryState.value.present.isEmpty()) {
                    log.info("התעוררות דולגה — אין שחקנים נוכחים")
                    return
                }
                memory.countWakeUp()
                val draw = pickPlayers()
                val names = draw.players.joinToString { it.name }
                val chose = draw.group?.let { "${it.hebrew} ($names)" } ?: names
                val line = ConversationLine(ConversationLine.AGENT, "קמתי מעצמי. ההגרלה בחרה: $chose")
                respond(HostInput.WakeUp(draw.players, draw.group), line, background)
            }

            is HostEvent.RoomNoticed -> {
                if (states.hostState.value.call != null) {
                    log.info("השכמה מהחדר בזמן קריאה — נזרקת: {}", event.what)
                    return
                }
                // בלי הגרלה, ובלי לבדוק מי נוכח: יש אנשים בחדר, וזו לא משימה מהגרלה.
                val line = ConversationLine(ConversationLine.AGENT, "שמעתי בחדר: ${event.what}")
                respond(HostInput.RoomNoticed(event.what), line, background)
            }

            // מגיע רק מהכפתור: הוא לחץ בכוונה — "מה? לא הבנתי.", גם כתשובה לקריאה.
            HostEvent.Misheard -> asAnswer { misheard() }

            is HostEvent.Called -> answerCall(event.at)

            is HostEvent.NobodyAnswered -> nobodyAnswered(event.at)
        }
    }

    /** "מה? לא הבנתי." — ובלי זיהוי דיבור: שאין לו עדיין אוזניים. */
    private suspend fun misheard() {
        val hasEars = states.environmentState.value.isSpeechRecognitionConfigured
        if (!hasEars) return say(HostOutput(NO_EARS, Expression.SUSPICIOUS))
        // מוקלט מראש — יוצא מיד. עוד לא הוקלט: בהקראה רגילה.
        val line = fillers.misheard()
        if (line != null) say(HostOutput(line.text, Expression.SUSPICIOUS), recorded = line.audio)
        else say(HostOutput(MISHEARD, Expression.SUSPICIOUS))
    }

    /**
     * מפעיל את המוח, רושם בשיחה את הקלט ואת התשובה, ואומר אותה.
     * @param filler משפט המתנה בזמן שהמוח חושב — לאורח שדיבר, אבל לא כשזו תשובה לקריאה.
     */
    private suspend fun respond(input: HostInput, inputLine: ConversationLine, background: CoroutineScope, filler: Boolean = true) {
        // הודעה חדשה: הסוכן רואה רק את רבע השעה האחרונה של השיחה.
        memory.forgetOldConversation()
        val output = coroutineScope {
            host.thinking()
            val thinking = async { think(input) }
            // אורח מחכה: בזמן שהמוח חושב — משפט המתנה מוקלט מראש, במקום שקט.
            if (filler && input is HostInput.Heard) fillers.pick()?.let { line ->
                say(HostOutput(line.text), recorded = line.audio)
                host.thinking()
            }
            thinking.await()
        }

        // שאל, ומה ששמע היה סתם דיבור בחדר: כמו שלא ענו — בלי מילה, והדיבור לא נרשם.
        if (output.silent) {
            memory.addHostLine(ConversationLine(ConversationLine.AGENT, NOT_ANSWERED))
            host.awake()
            return
        }

        val line = output.speaker?.let { inputLine.copy(who = it) } ?: inputLine
        memory.addConversation(line, ConversationLine(ConversationLine.AGENT, output.speech))

        // דיבר שחקן מזוהה: מנתח השחקנים מעדכן את הכרטיס שלו — ברקע, בלי לעכב את התשובה.
        if (states.hostMemoryState.value.player(line.who) != null) background.launch { profile(line.who) }
        if (output.awaitsAnswer) ask(output) else say(output)
    }

    /**
     * שואל, ומקשיב לתשובה. הקריאה נפתחת לפני שהוא מדבר (asking), וההקשבה — רק אחרי שסיים, אם עוד יש מי שיקשיב.
     * ב-finally: לא הגיעה להקשבה — נסגרת, שלא תיתקע.
     */
    private suspend fun ask(output: HostOutput) {
        val at = (if (canHearAnswer()) host.asking() else null) ?: return say(output)
        try {
            say(output)
            if (canHearAnswer()) host.listenForAnswer(at)
        } finally {
            if (states.hostState.value.call?.isIn(at, CallStage.CALLED) == true) host.callEnded(at)
        }
    }

    /**
     * יש מי שיקשיב לתשובה: WakeWordProcess (רץ רק עם גלאי), זיהוי דיבור, והמתג של ההקשבה לחדר — כשהוא כבוי
     * המיקרופון לא נפתח מעצמו. אין — הוא רק שאל, ועונים לו עם הכפתור.
     */
    private fun canHearAnswer(): Boolean {
        val environment = states.environmentState.value
        return environment.isWakeWordConfigured && environment.isSpeechRecognitionConfigured &&
            states.hostMemoryState.value.clock.roomListening && states.voiceprintState.value.enrolling == null
    }

    /**
     * תור אחד של הסוכן: HostOrchestrator חדש, שרואה את הזיכרון העדכני. תמיד מחזיר משהו
     * להגיד — עדיף "המוח שלי נתקע" מאשר פרצוף קפוא. ביטול (stop) עובר הלאה כמו שהוא.
     */
    private suspend fun think(input: HostInput): HostOutput {
        if (llms.claude == null) return HostOutput(NO_BRAIN)
        return try {
            HostOrchestrator(context, random).run(input).also { host.brainAnswered() }
        } catch (e: TimeoutCancellationException) {
            // ה-timeout של הסוכן עצמו — לא ביטול של התהליך.
            log.warn("המארח לא סיים בזמן")
            HostOutput(SLOW_BRAIN)
        } catch (e: LlmNonFatalException) {
            log.warn("סירוב: {}", e.errorMessage)
            HostOutput(REFUSED)
        } catch (e: LlmSendException) {
            log.error("המארח נכשל: {}", e.errorMessage)
            host.brainFailed(e.errorMessage)
            HostOutput(BROKEN_BRAIN)
        }
    }

    /** מנתח השחקנים: מעדכן רקע ואופי של מי שדיבר. רץ ברקע — כישלון רק נרשם ביומן. */
    private suspend fun profile(name: String) {
        try {
            HostOrchestrator(context).profile(name)
        } catch (e: TimeoutCancellationException) {
            log.warn("מנתח השחקנים לא סיים בזמן ({})", name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("מנתח השחקנים נכשל ({}): {}", name, e.message)
        }
    }

    /**
     * ממיר את המשפט לאודיו, מעביר את המארח למצב "מדבר", ומחכה שהמסך יסיים
     * להקריא (speechFinished). בלי מסך — למשל בבדיקות — ממשיכים אחרי זמן סביר.
     */
    private suspend fun say(output: HostOutput, recorded: ByteArray? = null) {
        // ההקראה לוקחת כמה שניות — בינתיים הוא "חושב", לא נראה קפוא ולא נרדם.
        if (recorded == null) host.preparingToSpeak()
        val utterance = Utterance(output.speech, recorded ?: voice.synthesize(output.speech, output.style))
        host.speak(output.expression, utterance)
        withTimeoutOrNull(5_000L + output.speech.length * 150L) {
            states.hostState.first { it.phase != Phase.SPEAKING }
        }
        host.speechFinished()
    }

    // ============================================================
    //  קריאה בשם
    // ============================================================

    /**
     * קראו לו בשם ב-[at]: ישן — קם; משפט מוכן, ונרשם בשיחה; ורק אחרי שסיים להגיד אותו — מקשיב
     * (listenForAnswer). קריאה שאסור לענות עליה — נזרקת. ב-finally: הקריאה לא הגיעה להקשבה (נזרקה,
     * נכשלה, נעצר) — נסגרת, שלא תיתקע.
     */
    private suspend fun answerCall(at: Long) {
        try {
            val dropped = whyDrop(at)
            if (dropped != null) {
                log.info("קריאה ב-{} נזרקת: {}", at, dropped)
                return
            }
            memory.forgetOldConversation()
            val wasAsleep = states.hostState.value.phase == Phase.SLEEPING
            if (wasAsleep) host.awake()
            val line = fillers.whenCalled(awake = !wasAsleep)
            // נרשם בשיחה — כך הסוכן המאזין יודע שכבר ענו לקריאה, ולא מעיר אותו עליה שוב.
            memory.addConversation(
                ConversationLine(ConversationLine.USER, HOST_NAME),
                ConversationLine(ConversationLine.AGENT, line.text),
            )
            say(HostOutput(line.text), recorded = line.audio)
            host.listenForAnswer(at)
        } finally {
            if (states.hostState.value.call?.isIn(at, CallStage.CALLED) == true) host.callEnded(at)
        }
    }

    /**
     * למה לא עונים לקריאה ב-[at]. null — עונים.
     * השערים המשותפים עם WakeWordProcess — ב-whyNotFreeForName (NameGates). כאן רק מה ששייך לפה.
     */
    private fun whyDrop(at: Long): String? =
        if (states.hostState.value.call?.isIn(at, CallStage.CALLED) != true) "הקריאה כבר לא מחכה"
        else states.whyNotFreeForName(at)

    /**
     * קלט מהאורח. יש קריאה שמקשיבה — זו התשובה לה: ANSWERING, עונה, ובסוף הקריאה נסגרת. אין — כמו תמיד.
     * קריאה שכבר ב-ANSWERING — גם זו התשובה: את ה-ANSWERING שלו הוא תמיד סוגר לפני האירוע הבא, אז זה
     * "לא ענו" שניצח במרוץ, וה-NobodyAnswered שלו מחכה בתור מאחורי הקלט. הקריאה נסגרת כאן — והוא נזרק.
     * שאלה שלו (question) נסגרת כאן גם כשהקלט הוא לא התשובה לה — השיחה כבר המשיכה הלאה.
     * @param answer מקבל את הקריאה שהייתה פתוחה. null — אין.
     */
    private suspend fun asAnswer(answer: suspend (call: Call?) -> Unit) {
        val call = states.hostState.value.call
            ?.takeIf { it.stage == CallStage.LISTENING || it.stage == CallStage.ANSWERING }
            ?: return answer(null)
        host.answering(call.at)
        try {
            answer(call)
        } finally {
            host.callEnded(call.at)
        }
    }

    /**
     * הקשיב, ואף אחד לא ענה: "טוב, לא משנה.", נרשם בשיחה, והקריאה נסגרת. רק כשהקריאה [at] ב-ANSWERING.
     * הוא זה ששאל — בלי מילה, שלא להציק: רק נרשם בשיחה.
     */
    private suspend fun nobodyAnswered(at: Long) {
        val call = states.hostState.value.call?.takeIf { it.isIn(at, CallStage.ANSWERING) }
        if (call == null) {
            log.info("'לא ענו' לקריאה ב-{} שכבר לא מחכה לו — נזרק", at)
            return
        }
        try {
            if (call.question) {
                memory.addHostLine(ConversationLine(ConversationLine.AGENT, NOT_ANSWERED))
                return
            }
            val line = fillers.nobodyAnswered()
            memory.addHostLine(ConversationLine(ConversationLine.AGENT, line.text))
            say(HostOutput(line.text), recorded = line.audio)
        } finally {
            host.callEnded(at)
        }
    }

    // ============================================================
    //  שחקנים
    // ============================================================

    /** מגריל מבין מי שהגיע (ראו drawPlayers), וסופר את כל מי שיצא — גם כל הקבוצה. */
    private fun pickPlayers(): Draw {
        val draw = drawPlayers(states.hostMemoryState.value.present, random)
        memory.markPicked(draw.players.map { it.name })
        return draw
    }

    // ============================================================
    //  ער / ישן
    //
    //  לוחצים על הכפתור → מתעורר. ער ולא מקשיבים לו, ואין קריאה → אחרי כמה
    //  שניות חוזר לישון. collectLatest מבטל את ההמתנה ברגע שמשהו משתנה.
    // ============================================================

    /** מה שקובע אם הוא נשאר ער — המפתח של wakeAndSleep. */
    private data class Wakefulness(
        val phase: Phase,
        val isListening: Boolean,
        val isUnderstanding: Boolean,
        val isAnswering: Boolean,
        val call: Call?,
    )

    private suspend fun wakeAndSleep() {
        combine(states.hostState, states.microphoneState) { host, mic ->
            Wakefulness(host.phase, mic.isListening, mic.isUnderstanding, mic.isAnswering, host.call)
        }
            .distinctUntilChanged()
            .collectLatest { (phase, isListening, isUnderstanding, isAnswering, call) ->
                when {
                    isListening && phase == Phase.SLEEPING -> host.awake()

                    // הקלטה שעוד הופכת לטקסט, קריאה, או הקשבה לתשובה — עוד מדברים איתו, אז לא נרדמים.
                    !isListening && !isUnderstanding && !isAnswering && call == null && phase == Phase.AWAKE -> {
                        delay(STAY_AWAKE_MS)
                        host.fallAsleep()
                    }
                }
            }
    }
}

/**
 * מה שהסוכן מקבל מבחוץ: הזיכרון תמיד העדכני מה-state; כל מה שהוא רושם עובר
 * דרך MemoryRepository — ל-state ולקובץ. ה-LLM-ים והדוגמאות — מ-ServiceWiring.
 */
private class HostContext(
    private val states: AppStates,
    private val memoryRepository: MemoryRepository,
    override val llms: Llms,
    override val examples: HostExamples,
) : HostOrchestratorContext {
    override val memory get() = states.hostMemoryState.value

    // רק בזיכרון: אחרי הפעלה מחדש משימה יכולה לחזור, וזה בסדר.
    override val givenExamples = mutableSetOf<String>()

    override fun addPlayer(player: Player) = memoryRepository.addPlayer(player)

    override fun updateCard(name: String, background: String, character: String, address: Address) =
        memoryRepository.updateCard(name, background, character, address)

    override fun setPresent(player: String, present: Boolean) = memoryRepository.setPresent(player, present)

    override fun addTask(task: Task) = memoryRepository.addTask(task)

    override fun grantAbility(player: String, ability: Ability) = memoryRepository.grantAbility(player, ability)

    override fun useAbility(player: String, ability: Ability) = memoryRepository.useAbility(player, ability)
}

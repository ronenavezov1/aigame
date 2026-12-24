package com.aigame

import com.aigame.objects.HostEvent
import com.aigame.objects.SpeakerGuess
import com.aigame.repository.HostRepository
import com.aigame.state.AppStateManager
import com.aigame.state.Call
import com.aigame.state.CallStage
import com.aigame.state.Expression
import com.aigame.state.Phase
import com.aigame.state.Utterance
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * קריאה בשם, במצב של המארח: שלושה שלבים — נשמע (CALLED), מקשיב (LISTENING), עונה (ANSWERING). כל פונקציה
 * מקבלת את at של הקריאה ומשנה רק אותה, ורק מהשלב שלה. האירוע יוצא באותה פונקציה שמשנה את השלב.
 */
class HostRepositoryTest {

    private val appStateManager = AppStateManager()
    private var clock = 0L
    private val host = HostRepository(appStateManager, now = { clock })
    private val state get() = appStateManager.hostState.value

    private fun TestScope.collectedEvents(): List<HostEvent> {
        val got = mutableListOf<HostEvent>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { appStateManager.events.hostEvents.collect { got += it } }
        return got
    }

    @Test
    fun `a call starts and the event goes out`() = runTest {
        val events = collectedEvents()

        host.called(5)
        runCurrent()

        assertEquals(Call(5, CallStage.CALLED), state.call)
        assertEquals(listOf<HostEvent>(HostEvent.Called(5)), events)
    }

    @Test
    fun `a call while another is open - nothing`() = runTest {
        val events = collectedEvents()

        host.called(5)
        host.called(9) // השם שוב, בזמן הקריאה הראשונה
        runCurrent()

        assertEquals(5L, state.call?.at)
        assertEquals(listOf<HostEvent>(HostEvent.Called(5)), events)
    }

    @Test
    fun `listening starts only for this call, and only from CALLED`() {
        host.called(5)

        host.listenForAnswer(9) // קריאה אחרת
        assertEquals(Call(5, CallStage.CALLED), state.call)

        host.listenForAnswer(5)
        assertEquals(Call(5, CallStage.LISTENING), state.call)

        host.answering(5)
        host.listenForAnswer(5) // כבר עונה — לא חוזרים להקשיב
        assertEquals(Call(5, CallStage.ANSWERING), state.call)
    }

    @Test
    fun `nobody answered - listening becomes answering, and the event goes out`() = runTest {
        val events = collectedEvents()
        host.called(5)

        host.nobodyAnswered(5) // עוד ב-CALLED: הוא עוד לא סיים את המשפט, אף אחד לא הקשיב
        runCurrent()
        assertEquals(Call(5, CallStage.CALLED), state.call)
        assertEquals(listOf<HostEvent>(HostEvent.Called(5)), events)

        host.listenForAnswer(5)
        host.nobodyAnswered(9) // קריאה אחרת
        host.nobodyAnswered(5)
        host.nobodyAnswered(5) // כבר עונה — לא פעמיים
        runCurrent()
        assertEquals(Call(5, CallStage.ANSWERING), state.call)
        assertEquals(listOf(HostEvent.Called(5), HostEvent.NobodyAnswered(5)), events)
    }

    @Test
    fun `the answer heard hands-free - text is Heard, nothing is nobody answered`() = runTest {
        val events = collectedEvents()
        val dana = SpeakerGuess("דנה", 0.9f)
        host.called(5)
        host.listenForAnswer(5)

        host.heardAnswer(" משימה ", dana)
        runCurrent()
        assertEquals(HostEvent.Heard("משימה", dana, handsFree = true), events.last())
        // ל-ANSWERING מעביר HostProcess, כשהוא מגיע בתור ל-Heard
        assertEquals(Call(5, CallStage.LISTENING), state.call)

        host.heardAnswer("  ", null)
        runCurrent()
        assertEquals(Call(5, CallStage.ANSWERING), state.call)
        assertEquals(HostEvent.NobodyAnswered(5), events.last())

        host.callEnded(5)
        host.called(7)
        host.listenForAnswer(7)
        host.heardAnswer(null, null) // לא זוהה כלום
        runCurrent()
        assertEquals(Call(7, CallStage.ANSWERING), state.call)
        assertEquals(HostEvent.NobodyAnswered(7), events.last())
    }

    @Test
    fun `an answer with no listening call - dropped`() = runTest {
        val events = collectedEvents()

        host.heardAnswer("משימה", null) // אין קריאה — רשת הביטחון כבר סגרה
        host.called(5)
        host.heardAnswer("משימה", null) // עוד ב-CALLED
        host.heardAnswer(null, null)
        runCurrent()

        assertEquals(listOf<HostEvent>(HostEvent.Called(5)), events)
        assertEquals(Call(5, CallStage.CALLED), state.call)
    }

    @Test
    fun `answering moves only this call, and only from LISTENING`() {
        host.called(5)

        host.answering(5) // עוד ב-CALLED
        assertEquals(Call(5, CallStage.CALLED), state.call)

        host.listenForAnswer(5)
        host.answering(9) // קריאה אחרת
        assertEquals(Call(5, CallStage.LISTENING), state.call)

        host.answering(5)
        assertEquals(Call(5, CallStage.ANSWERING), state.call)
    }

    @Test
    fun `the call ends only by its own time`() {
        host.called(5)

        host.callEnded(9) // קריאה אחרת, שכבר נגמרה
        assertEquals(Call(5, CallStage.CALLED), state.call)

        host.callEnded(5)
        assertNull(state.call)

        host.called(7) // ואחריה — קריאה חדשה
        assertEquals(Call(7, CallStage.CALLED), state.call)
    }

    @Test
    fun `the end of listening ends only this call, and only from LISTENING`() {
        host.called(5)

        host.endListening(5) // עוד ב-CALLED — של HostProcess
        assertEquals(Call(5, CallStage.CALLED), state.call)

        host.listenForAnswer(5)
        host.endListening(9) // קריאה אחרת
        assertEquals(Call(5, CallStage.LISTENING), state.call)

        host.endListening(5)
        assertNull(state.call)

        // התשובה הגיעה, והוא עונה — סוף ההקשבה לא מוחק את הקריאה מתחת לרגליים שלו.
        host.called(7)
        host.listenForAnswer(7)
        host.answering(7)
        host.endListening(7)
        assertEquals(Call(7, CallStage.ANSWERING), state.call)
    }

    @Test
    fun `he remembers when he finished speaking`() {
        clock = 777
        host.speak(Expression.HAPPY, Utterance("שלום", null))
        assertNull(state.spokeUntil) // עוד מדבר

        host.speechFinished()
        assertEquals(777L, state.spokeUntil)

        clock = 900
        host.speechFinished() // כבר לא מדבר — לא משתנה
        assertEquals(777L, state.spokeUntil)
    }

    @Test
    fun `he does not fall asleep during a call`() {
        host.awake()
        host.called(5)

        host.fallAsleep()
        assertEquals(Phase.AWAKE, state.phase)

        host.callEnded(5)
        host.fallAsleep()
        assertEquals(Phase.SLEEPING, state.phase)
    }

    // ============================================================
    //  הוא שואל שאלה — אותם שלבים, בלי שקראו לו
    // ============================================================

    @Test
    fun `he asks - the call waits until he finishes, marked as his question, and no Called goes out`() = runTest {
        val events = collectedEvents()
        clock = 40

        assertEquals(40L, host.asking())
        assertEquals(Call(40, CallStage.CALLED, question = true), state.call)

        host.listenForAnswer(40)
        runCurrent()
        assertEquals(Call(40, CallStage.LISTENING, question = true), state.call)
        assertEquals(emptyList(), events)
    }

    /** הוא עונה לקריאה (או לתשובה), ותוך כדי שואל: השאלה מחליפה אותה, והסגירה של הישנה לא נוגעת בה. */
    @Test
    fun `a question while answering replaces the call - and the end of the old one does not end it`() {
        host.called(40)
        host.listenForAnswer(40)
        host.answering(40)
        clock = 40 // אותה מילישנייה — ועדיין קריאה אחרת

        assertEquals(41L, host.asking())
        host.callEnded(40)

        assertEquals(Call(41, CallStage.CALLED, question = true), state.call)
    }

    @Test
    fun `a question does not take over a call that still waits for him`() {
        host.called(5)
        assertNull(host.asking())
        assertEquals(Call(5, CallStage.CALLED), state.call)

        host.listenForAnswer(5)
        assertNull(host.asking())
        assertEquals(Call(5, CallStage.LISTENING), state.call)
    }

    /** מה שנאמר לפני שהוא פתח את הפה — לא תשובה לשאלה, גם אם יחכה בתור עד אחריה. */
    @Test
    fun `what is said knows whether his question was already asked`() = runTest {
        val events = collectedEvents()
        clock = 40
        host.hear("לפני")
        host.asking()
        host.preparingToSpeak()
        host.hear("הקול עוד בהכנה")
        host.speak(Expression.NEUTRAL, Utterance("ספר לי עליך", null))
        host.hear("בזמן שהוא שואל")
        host.speechFinished()
        host.listenForAnswer(40)
        host.hear("בהקלדה")
        host.heardRecording("בכפתור", null)
        host.heardAnswer("בלי ידיים", null)
        host.callEnded(40)
        host.hear("אחרי")
        host.called(50) // קראו לו — זו לא שאלה שלו
        host.listenForAnswer(50)
        host.hear("תשובה לקריאה")
        runCurrent()

        assertEquals(
            listOf("לפני" to null, "הקול עוד בהכנה" to null, "בזמן שהוא שואל" to 40L, "בהקלדה" to 40L, "בכפתור" to 40L,
                "בלי ידיים" to 40L, "אחרי" to null, "תשובה לקריאה" to null),
            events.filterIsInstance<HostEvent.Heard>().map { it.text to it.question },
        )
    }

    @Test
    fun `a question goes through the same stages and stays a question`() = runTest {
        val events = collectedEvents()
        clock = 40
        host.asking()
        host.listenForAnswer(40)

        host.nobodyAnswered(40)
        runCurrent()

        assertEquals(Call(40, CallStage.ANSWERING, question = true), state.call)
        assertEquals(listOf<HostEvent>(HostEvent.NobodyAnswered(40)), events)

        host.callEnded(40)
        host.asking()
        host.listenForAnswer(40)
        host.endListening(40)
        assertNull(state.call)
    }
}

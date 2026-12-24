package com.aigame.repository

import com.aigame.objects.HostEvent
import com.aigame.objects.SpeakerGuess
import com.aigame.state.AppStateManager
import com.aigame.state.Call
import com.aigame.state.CallStage
import com.aigame.state.Expression
import com.aigame.state.Phase
import com.aigame.state.Utterance
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("HostRepository")

// ============================================================
//  המארח: כל שינוי במצב שלו, וכל קלט שמעיר אותו, עובר כאן.
//  מי מחליט מתי — HostProcess (ו-RecordingProcess / WakeUpProcess /
//  RoomProcess לקלט, ו-WakeWordProcess לקריאה בשם). הם רק מאזינים וקוראים
//  לכאן; הכתיבה עצמה — רק כאן.
//
//      hear / heardRecording / wakeNow    הקלט — נכנס ל-events.hostEvents
//      awake / fallAsleep                 ער / ישן
//      thinking / preparingToSpeak        המוח חושב, הקול בהכנה
//      speak / speechFinished             מדבר, והמסך סיים להקריא (נרשם spokeUntil — לחלונות ההד)
//
//  קריאה בשם (HostState.call) — שלושה שלבים, ולכל שלב בעלים:
//      called           השם נשמע → CALLED, ו-Called           (WakeWordProcess)
//      listenForAnswer  סיים את המשפט: CALLED → LISTENING      (HostProcess)
//      nobodyAnswered   LISTENING → ANSWERING, ו-NobodyAnswered (WakeWordProcess)
//      heardAnswer      מה שההקשבה שמעה: Heard, או "לא ענו"     (RecordingProcess)
//      answering        LISTENING → ANSWERING                  (HostProcess)
//      endListening     LISTENING → נמחקת, בשקט                 (WakeWordProcess)
//      callEnded        הקריאה נמחקת                            (מי שסוגר)
//      asking           הוא עומד לשאול שאלה → CALLED, בלי Called   (HostProcess)
//  כל פונקציה מקבלת את at של הקריאה ומשנה רק אותה (heardAnswer — את זו שמקשיבה
//  עכשיו; אין כזו — התשובה נזרקת). קוראים להן משלושה תהליכים —
//  לכן הבדיקה, השינוי והאירוע קורים יחד, בתוך synchronized אחד.
// ============================================================

class HostRepository(
    private val stateManager: AppStateManager,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    private val call: Call? get() = stateManager.hostState.value.call

    /** טקסט מהפאנל — עובר בדיוק כמו משפט שנאמר במיקרופון. */
    fun hear(text: String) {
        val clean = text.trim()
        if (clean.isNotEmpty()) stateManager.events.addHostEvent(HostEvent.Heard(clean, question = questionAsked()))
    }

    /** מה שהמיקרופון שמע: טקסט — Heard, עם מי שזיהוי הקול חושב שדיבר; כלום — Misheard. */
    fun heardRecording(text: String?, speaker: SpeakerGuess?) {
        stateManager.events.addHostEvent(
            if (text.isNullOrBlank()) HostEvent.Misheard
            else HostEvent.Heard(text.trim(), speaker, question = questionAsked())
        )
    }

    /** השאלה שלו שכבר אפשר לענות עליה — הוא אומר אותה עכשיו, או מקשיב. null — אין, או שעוד לא פתח את הפה. */
    private fun questionAsked(): Long? {
        val state = stateManager.hostState.value
        val question = state.call?.takeIf { it.question } ?: return null
        return question.at.takeIf { question.stage == CallStage.LISTENING || state.phase == Phase.SPEAKING }
    }

    fun wakeNow() = stateManager.events.addHostEvent(HostEvent.WakeUp)

    /** הסוכן המאזין שמע משהו בחדר ששווה תגובה. */
    fun roomNoticed(what: String) = stateManager.events.addHostEvent(HostEvent.RoomNoticed(what))

    /** ער: מישהו התחיל לדבר איתו, או שתור נכשל והוא חוזר לעצמו. */
    fun awake() {
        stateManager.updateHost { it.copy(phase = Phase.AWAKE) }
    }

    /**
     * חוזר לישון — רק אם הוא עדיין ער, לא באמצע משהו אחר, ואין קריאה. הבדיקה בתוך העדכון עצמו: שלא יירדם
     * בדיוק כשקריאה מתחילה.
     */
    fun fallAsleep() {
        stateManager.updateHost {
            if (it.phase == Phase.AWAKE && it.call == null) {
                it.copy(phase = Phase.SLEEPING, expression = Expression.NEUTRAL, subtitle = null)
            } else {
                it
            }
        }
    }

    /** המוח חושב. הכתובית הקודמת יורדת. */
    fun thinking() {
        stateManager.updateHost { it.copy(phase = Phase.THINKING, subtitle = null) }
    }

    /** הקול בהכנה: נראה חושב — אלא אם הוא כבר מדבר (משפט המתנה). */
    fun preparingToSpeak() {
        stateManager.updateHost { if (it.phase == Phase.SPEAKING) it else it.copy(phase = Phase.THINKING) }
    }

    /** מדבר: ההבעה, והמשפט — הכתובית והקול. המסך מקריא, ובסוף speechFinished. */
    fun speak(expression: Expression, utterance: Utterance) {
        stateManager.updateHost {
            it.copy(phase = Phase.SPEAKING, expression = expression, subtitle = utterance.text, utterance = utterance)
        }
    }

    /** המוח ענה — השגיאה הקודמת יורדת מהמסך. */
    fun brainAnswered() {
        stateManager.updateEnvironment { it.copy(brainError = null) }
    }

    /** המוח נכשל — רשת, מפתח, מכסה. ההודעה מוצגת על המסך. */
    fun brainFailed(message: String) {
        stateManager.updateEnvironment { it.copy(brainError = message) }
    }

    /** המסך סיים להקריא — אפשר לעבור לאירוע הבא. נרשם מתי סיים: ממנו נמדדים חלונות ההד. */
    fun speechFinished() {
        val finishedAt = now()
        stateManager.updateHost {
            if (it.phase == Phase.SPEAKING) it.copy(phase = Phase.AWAKE, utterance = null, spokeUntil = finishedAt) else it
        }
    }

    // ============================================================
    //  קריאה בשם
    // ============================================================

    /** השם נשמע ב-[at]. רק כשאין קריאה: מתחילה קריאה, ו-HostProcess מקבל Called. יש כבר — כלום. */
    fun called(at: Long) {
        synchronized(lock) {
            if (call != null) return
            setCall(Call(at, CallStage.CALLED))
            stateManager.events.addHostEvent(HostEvent.Called(at))
        }
    }

    /**
     * הוא עומד לשאול שאלה שמחכים לתשובה עליה: כמו קריאה, רק שאף אחד לא קרא לו (ובלי Called). מתחילה לפני שהוא
     * מדבר, ב-CALLED — כך המיקרופון שמור לתשובה, והחדר לא תופס אותו ברגע שסיים; אחר כך listenForAnswer, כרגיל.
     * אם הוא באמצע לענות לקריאה (ANSWERING), השאלה מחליפה אותה: at חדש, אז callEnded של הישנה כבר לא נוגע בה.
     * @return ה-at של השאלה. null — קריאה אחרת עוד מחכה לו (CALLED, LISTENING), והיא נשארת.
     */
    fun asking(): Long? = synchronized(lock) {
        val old = call
        if (old != null && old.stage != CallStage.ANSWERING) return null
        val at = if (old == null) now() else maxOf(now(), old.at + 1)
        setCall(Call(at, CallStage.CALLED, question = true))
        at
    }

    /** סיים את המשפט המוכן — מקשיב לתשובה. רק מ-CALLED, ורק לקריאה הזו. */
    fun listenForAnswer(at: Long) {
        synchronized(lock) { move(at, from = CallStage.CALLED, to = CallStage.LISTENING) }
    }

    /**
     * הקשיב, ואף אחד לא ענה: LISTENING → ANSWERING, ו-NobodyAnswered — באותה פונקציה. ככה, ברגע שנשלח
     * "לא ענו", הקריאה כבר לא של מי שהקשיב.
     */
    fun nobodyAnswered(at: Long) {
        synchronized(lock) { nobodyAnsweredLocked(at) }
    }

    /**
     * מה שההקשבה בלי ידיים שמעה. טקסט — Heard, כמו מהכפתור. כלום — "לא ענו". אין קריאה שמקשיבה (רשת
     * הביטחון כבר סגרה) — נזרק: שלא יענה פתאום על משהו מלפני דקות.
     */
    fun heardAnswer(text: String?, speaker: SpeakerGuess?) {
        synchronized(lock) {
            val listening = call?.takeIf { it.stage == CallStage.LISTENING }
            if (listening == null) {
                log.info("תשובה בלי קריאה שמקשיבה — נזרקת: {}", text)
                return
            }
            if (text.isNullOrBlank()) nobodyAnsweredLocked(listening.at)
            else stateManager.events.addHostEvent(HostEvent.Heard(text.trim(), speaker, handsFree = true, question = questionAsked()))
        }
    }

    /** התשובה הגיעה, והוא עונה: LISTENING → ANSWERING. רק לקריאה הזו. */
    fun answering(at: Long) {
        synchronized(lock) { move(at, from = CallStage.LISTENING, to = CallStage.ANSWERING) }
    }

    /** הקריאה נגמרה — נמחקת, אם היא עדיין זו. */
    fun callEnded(at: Long) {
        synchronized(lock) { if (call?.at == at) setCall(null) }
    }

    /**
     * ההקשבה לקריאה [at] נגמרה בלי שמישהו לקח אותה — נמחקת, רק אם היא עדיין (at, LISTENING). הבדיקה בתוך ה-lock:
     * בין בדיקה מבחוץ לבין המחיקה HostProcess יכול להתחיל לענות (answering), והקריאה כבר שלו.
     */
    fun endListening(at: Long) {
        synchronized(lock) { if (call?.isIn(at, CallStage.LISTENING) == true) setCall(null) }
    }

    private fun nobodyAnsweredLocked(at: Long) {
        if (move(at, from = CallStage.LISTENING, to = CallStage.ANSWERING)) {
            stateManager.events.addHostEvent(HostEvent.NobodyAnswered(at))
        }
    }

    /** מעביר את הקריאה [at] מ-[from] ל-[to]. false — היא לא שם (קריאה אחרת, שלב אחר, או שאין). */
    private fun move(at: Long, from: CallStage, to: CallStage): Boolean {
        val current = call?.takeIf { it.isIn(at, from) } ?: return false
        setCall(current.copy(stage = to))
        return true
    }

    private fun setCall(value: Call?) {
        stateManager.updateHost { it.copy(call = value) }
    }
}

package com.aigame.repository

import com.aigame.audio.isSaturated
import com.aigame.audio.pcmLevel
import com.aigame.devices.Microphone
import com.aigame.objects.MicAudio
import com.aigame.state.AppStateManager
import com.aigame.storage.DataFiles
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("MicrophoneRepository")

// ============================================================
//  המיקרופון — אחד, ושלושה שרוצים אותו: הכפתור, החדר, וההקשבה לתשובה
//  (אחרי שקראו למארח בשם). כאן יודעים מי מקליט עכשיו. הכפתור גובר על
//  שניהם: חתיכה של החדר נקטעת ועדיין מגיעה לחדר; הקשבה — הופכת להקלטה
//  של הכפתור (באיתחול קול — נזרקת, ומתחילה הקלטה חדשה). גם ההקשבה קוטעת
//  חתיכה של החדר.
//
//    startListening / stopListening   הכפתור נלחץ / שוחרר → events.recordings
//    startRoomChunk / endRoomChunk    חתיכה של החדר (RoomProcess) → events.roomRecordings
//                                     ותוך כדי, כל קטע של 50ms → events.micAudio (לזיהוי השם)
//    discardRoomChunk                 החדר כובה — החתיכה נזרקת
//    startAnswer / endAnswer          ההקשבה לתשובה (WakeWordProcess) → events.answerRecordings
//                                     ותוך כדי, כל קטע של 50ms → events.micAudio (forAnswer)
//    inspect                          שומר את ההקלטה ובודק שהיא לא רוויה
//    finishedUnderstanding            ההקלטה (של הכפתור או של ההקשבה) עובדה — הכפתור שוב פנוי
//
//  קוראים לכאן מה-ViewModel, מ-RoomProcess ומ-WakeWordProcess — לכן "מי
//  מקליט" נבדק ומשתנה בתוך synchronized.
// ============================================================

/** מה קרה כשההקשבה לתשובה ניסתה להתחיל. */
sealed interface AnswerStart {
    /** המיקרופון מקליט לתשובה. [take] — מספר ההקלטה: הקטעים שלה יוצאים איתו. */
    data class Opened(val take: Int) : AnswerStart

    /** הכפתור כבר מוחזק — ההקלטה שלו תהיה התשובה. לא נפתח כלום. */
    data object Button : AnswerStart

    /** אין מיקרופון. */
    data object NoMic : AnswerStart
}

/** מה קרה כשההקשבה לתשובה נסגרה — מוחלט בתוך ה-lock. */
enum class AnswerEnd {
    /** ההקלטה נשלחה ל-events.answerRecordings, והמסך "חושב". */
    SENT,

    /** נסגר בלי הקלטה: ביקשו לזרוק אותה, או שיצאה קצרה מדי. */
    NOTHING,

    /** ההקשבה כבר לא של מי שסוגר — הכפתור לקח אותה (או שלא נפתחה). לא נעשה כלום. */
    NOT_MINE,
}

class MicrophoneRepository(
    private val stateManager: AppStateManager,
    private val files: DataFiles,
    private val microphone: Microphone,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private enum class Owner { NONE, BUTTON, ROOM, ANSWER }

    private val lock = Any()

    // מי מקליט עכשיו. volatile: הקול מגיע מהתהליכון של המיקרופון.
    @Volatile
    private var owner = Owner.NONE

    // מספר ההקלטה — חדש בכל חתיכה של החדר ובכל הקשבה. נקבע יחד עם owner, בתוך ה-lock, לפני שהמכשיר נפתח.
    @Volatile
    private var take = 0

    /**
     * הכפתור נלחץ. נקרא שוב ושוב כשמקש מוחזק (auto-repeat) — ולכן אידמפוטנטי.
     * באמצע הקשבה לתשובה — הכפתור לוקח אותה בלי לעצור את המכשיר: אותה הקלטה, ועכשיו היא של הכפתור.
     * באיתחול קול זה אחרת: ההקלטה של ההקשבה נזרקת ומתחילה חדשה — שטביעת הקול לא תתלכלך במה שנשמע לפני הלחיצה.
     */
    fun startListening() {
        synchronized(lock) {
            if (owner == Owner.BUTTON) return
            if (owner == Owner.ANSWER) {
                if (stateManager.voiceprintState.value.enrolling == null) {
                    owner = Owner.BUTTON
                    stateManager.updateMicrophone { it.copy(isAnswering = false, isListening = true) }
                    return
                }
                closeAnswerLocked()
            }
            if (owner == Owner.ROOM) endRoomChunkLocked()
            owner = Owner.BUTTON
            val ok = microphone.start(::onAudio)
            stateManager.updateEnvironment { it.copy(isMicrophoneAvailable = ok) }
            if (ok) stateManager.updateMicrophone { it.copy(isListening = true) } else owner = Owner.NONE
        }
    }

    /** הכפתור שוחרר. keep = false: ההקלטה נזרקת (ביטול). */
    fun stopListening(keep: Boolean) {
        synchronized(lock) {
            if (owner != Owner.BUTTON) return
            owner = Owner.NONE
            val recording = microphone.stop()?.takeIf { keep }
            // מרגע השחרור המסך מראה "חושב" — גם בשניות שבהן ההקלטה עוד הופכת לטקסט.
            stateManager.updateMicrophone { it.copy(isListening = false, level = 0f, isUnderstanding = recording != null) }
            if (recording != null) stateManager.events.addRecording(recording)
        }
    }

    /** מתחיל חתיכה של החדר — רק כשאף אחד לא מקליט. false = תפוס, או שאין מיקרופון. */
    fun startRoomChunk(): Boolean {
        synchronized(lock) {
            if (owner != Owner.NONE) return false
            owner = Owner.ROOM
            take++
            val ok = microphone.start(::onAudio)
            stateManager.updateEnvironment { it.copy(isMicrophoneAvailable = ok) }
            if (ok) stateManager.updateMicrophone { it.copy(isRecordingRoom = true) } else owner = Owner.NONE
            return ok
        }
    }

    /** החתיכה של החדר נגמרה — הולכת לחדר. */
    fun endRoomChunk() {
        synchronized(lock) { if (owner == Owner.ROOM) endRoomChunkLocked() }
    }

    /** החדר כובה באמצע חתיכה — היא נזרקת. */
    fun discardRoomChunk() {
        synchronized(lock) {
            if (owner != Owner.ROOM) return
            owner = Owner.NONE
            microphone.stop()
            stateManager.updateMicrophone { it.copy(isRecordingRoom = false) }
        }
    }

    /**
     * ההקשבה לתשובה מתחילה (WakeWordProcess, אחרי שהמארח אמר את המשפט המוכן).
     * הכפתור מוחזק — לא נוגעים במכשיר: ההקלטה שלו תהיה התשובה. חתיכה של החדר פתוחה — נקטעת, ועדיין מגיעה לחדר.
     */
    fun startAnswer(): AnswerStart {
        synchronized(lock) {
            if (owner == Owner.BUTTON) return AnswerStart.Button
            if (owner == Owner.ROOM) endRoomChunkLocked()
            owner = Owner.ANSWER
            take++
            val ok = microphone.start(::onAudio)
            stateManager.updateEnvironment { it.copy(isMicrophoneAvailable = ok) }
            if (!ok) {
                owner = Owner.NONE
                return AnswerStart.NoMic
            }
            stateManager.updateMicrophone { it.copy(isAnswering = true) }
            return AnswerStart.Opened(take)
        }
    }

    /** ההקשבה לתשובה נגמרת. keep = false: ההקלטה נזרקת (לא דיברו, או שהקריאה כבר לא רלוונטית). */
    fun endAnswer(keep: Boolean): AnswerEnd {
        synchronized(lock) {
            if (owner != Owner.ANSWER) return AnswerEnd.NOT_MINE
            val recording = closeAnswerLocked()?.takeIf { keep }
            // לא נשלח כלום — isUnderstanding נשאר כמו שהוא: אולי הקלטה של הכפתור עוד הופכת לטקסט.
            if (recording == null) return AnswerEnd.NOTHING
            // כמו בשחרור הכפתור: מרגע שההקלטה נשלחה המסך מראה "חושב".
            stateManager.updateMicrophone { it.copy(isUnderstanding = true) }
            stateManager.events.addAnswerRecording(recording)
            return AnswerEnd.SENT
        }
    }

    /**
     * קטע של 50ms מהמיקרופון — מהתהליכון שלו. בלי ה-lock: [owner] ו-[take] נקבעים בתוך ה-lock, וכאן רק קוראים אותם.
     * העוצמה — לכפתור ולתשובה, לא לחדר: שהטבעת לא תזוז כל הערב בגלל החדר. הקטעים יוצאים — מהחדר (לזיהוי השם)
     * ומהתשובה (למתי סיימו לדבר). את הכפתור לא מזהים.
     */
    private fun onAudio(pcm: ByteArray) {
        when (owner) {
            Owner.BUTTON -> stateManager.updateMicrophone { it.copy(level = pcmLevel(pcm, pcm.size)) }
            Owner.ROOM -> stateManager.events.addMicAudio(MicAudio(pcm, now(), take, forAnswer = false))
            Owner.ANSWER -> {
                stateManager.updateMicrophone { it.copy(level = pcmLevel(pcm, pcm.size)) }
                stateManager.events.addMicAudio(MicAudio(pcm, now(), take, forAnswer = true))
            }
            Owner.NONE -> Unit // קטע אחרון שהגיע אחרי שההקלטה כבר נסגרה
        }
    }

    /** סוגר את ההקשבה ומחזיר את ההקלטה. גם כשהמכשיר נופל בעצירה — לא נשארים "מקליט לתשובה". */
    private fun closeAnswerLocked(): ByteArray? {
        owner = Owner.NONE
        try {
            return microphone.stop()
        } finally {
            stateManager.updateMicrophone { it.copy(isAnswering = false, level = 0f) }
        }
    }

    private fun endRoomChunkLocked() {
        owner = Owner.NONE
        val chunk = microphone.stop()
        stateManager.updateMicrophone { it.copy(isRecordingRoom = false) }
        if (chunk != null) stateManager.events.addRoomRecording(chunk)
    }

    /** ההקלטה האחרונה נשמרת תמיד — אפשר לשמוע מה המיקרופון באמת קלט. הקלטה רוויה — המסך מזהיר. */
    fun inspect(wav: ByteArray) {
        files.write("last-recording.wav", wav)
        val tooLoud = isSaturated(wav)
        if (tooLoud) log.warn("ההקלטה רוויה: המיקרופון מוגבר מדי, והדיבור יוצא מעוות")
        stateManager.updateEnvironment { it.copy(isMicrophoneTooLoud = tooLoud) }
    }

    /** ההקלטה עובדה (או נכשלה) — המסך כבר לא "חושב" עליה. */
    fun finishedUnderstanding() {
        stateManager.updateMicrophone { it.copy(isUnderstanding = false) }
    }
}

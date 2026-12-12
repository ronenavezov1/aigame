package com.aigame.repository

import com.aigame.audio.isSaturated
import com.aigame.devices.Microphone
import com.aigame.state.AppStateManager
import com.aigame.storage.DataFiles
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("MicrophoneRepository")

// ============================================================
//  המיקרופון — אחד, ושני מי שרוצים אותו: הכפתור והחדר. כאן יודעים מי
//  מקליט עכשיו, והכפתור גובר: חתיכה של החדר נקטעת, ועדיין מגיעה לחדר.
//
//    startListening / stopListening   הכפתור נלחץ / שוחרר → events.recordings
//    startRoomChunk / endRoomChunk    חתיכה של החדר (RoomProcess) → events.roomRecordings
//    discardRoomChunk                 החדר כובה — החתיכה נזרקת
//    inspect                          שומר את ההקלטה ובודק שהיא לא רוויה
//    finishedUnderstanding            ההקלטה עובדה — הכפתור שוב פנוי
//
//  קוראים לכאן גם מה-ViewModel וגם מ-RoomProcess — לכן "מי מקליט" נבדק
//  ומשתנה בתוך synchronized.
// ============================================================

class MicrophoneRepository(
    private val stateManager: AppStateManager,
    private val files: DataFiles,
    private val microphone: Microphone,
) {
    private enum class Owner { NONE, BUTTON, ROOM }

    private val lock = Any()

    // מי מקליט עכשיו. volatile: העוצמה מגיעה מהתהליכון של המיקרופון.
    @Volatile
    private var owner = Owner.NONE

    /** הכפתור נלחץ. נקרא שוב ושוב כשמקש מוחזק (auto-repeat) — ולכן אידמפוטנטי. */
    fun startListening() {
        synchronized(lock) {
            if (owner == Owner.BUTTON) return
            if (owner == Owner.ROOM) endRoomChunkLocked()
            owner = Owner.BUTTON
            val ok = microphone.start { level ->
                if (owner == Owner.BUTTON) stateManager.updateMicrophone { it.copy(level = level) }
            }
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
            val ok = microphone.start { } // בלי עוצמה: שהטבעת לא תזוז כל הערב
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

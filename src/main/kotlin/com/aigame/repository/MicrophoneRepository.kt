package com.aigame.repository

import com.aigame.speech.isSaturated
import com.aigame.state.AppStateManager
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

private val log = LoggerFactory.getLogger("MicrophoneRepository")

// ============================================================
//  הכפתור: המסך מקליט, וכאן מקבלים את ההקלטה ושולחים אותה הלאה
//  (events.recordings). מי אמר ומה — RecordingProcess.
//
//    startListening / stopListening   הכפתור נלחץ / שוחרר
//    inspect                          שומר את ההקלטה ובודק שהיא לא רוויה
//    finishedUnderstanding            ההקלטה עובדה — הכפתור שוב פנוי
// ============================================================

class MicrophoneRepository(
    private val stateManager: AppStateManager,
    private val dataDir: Path,
) {

    /** נקרא שוב ושוב כשמקש מוחזק (auto-repeat) — ולכן אידמפוטנטי. */
    fun startListening() {
        stateManager.updateEnvironment { it.copy(isMicrophoneAvailable = true) }
        stateManager.updateMicrophone { it.copy(isListening = true) }
    }

    /** המסך ניסה להקליט ולא הצליח. */
    fun microphoneUnavailable() {
        stateManager.updateEnvironment { it.copy(isMicrophoneAvailable = false) }
    }

    /** @param recording WAV, או null אם הלחיצה הייתה קצרה מדי בשביל משפט. */
    fun stopListening(recording: ByteArray?) {
        if (!stateManager.microphoneState.value.isListening) return

        // מרגע השחרור המסך מראה "חושב" — גם בשניות שבהן ההקלטה עוד הופכת לטקסט.
        stateManager.updateMicrophone { it.copy(isListening = false, isUnderstanding = recording != null) }
        if (recording != null) stateManager.events.addRecording(recording)
    }

    /** ההקלטה האחרונה נשמרת תמיד — אפשר לשמוע מה המיקרופון באמת קלט. הקלטה רוויה — המסך מזהיר. */
    fun inspect(wav: ByteArray) {
        Files.write(dataDir.resolve("last-recording.wav"), wav)
        val tooLoud = isSaturated(wav)
        if (tooLoud) log.warn("ההקלטה רוויה: המיקרופון מוגבר מדי, והדיבור יוצא מעוות")
        stateManager.updateEnvironment { it.copy(isMicrophoneTooLoud = tooLoud) }
    }

    /** ההקלטה עובדה (או נכשלה) — המסך כבר לא "חושב" עליה. */
    fun finishedUnderstanding() {
        stateManager.updateMicrophone { it.copy(isUnderstanding = false) }
    }
}

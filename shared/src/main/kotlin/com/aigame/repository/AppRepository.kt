package com.aigame.repository

import com.aigame.devices.Microphone
import com.aigame.objects.FillerExamples
import com.aigame.objects.WakeSchedule
import com.aigame.speech.SpeakerRecognizer
import com.aigame.speech.SpeechToText
import com.aigame.speech.TextToSpeech
import com.aigame.speech.WakeWordDetector
import com.aigame.state.AppStateManager
import com.aigame.state.AppStates
import com.aigame.storage.DataFiles
import com.aigame.storage.MemoryStore

// ============================================================
//  הרפוזיטורי שה-ViewModel מחזיק. מקבל מבחוץ את מקור האמת ואת
//  השירותים — מוח, שמיעה, קול, טביעת קול, הגלאי של השם, אחסון
//  וקבצים. מי שבונה אותם: ServiceWiring, לפי מה שכל אפליקציה מעבירה לו.
//
//  ב-init בונה את הרפוזיטורים וטוען את הזיכרון (עם טביעות הקול),
//  לפי סדר השורות: כל שורה משתמשת רק במה שמעליה.
//
//      AppRepository
//        ├── states            המצב — מקור האמת היחיד, לקריאה בלבד
//        ├── microphone        MicrophoneRepository — המיקרופון: הכפתור, חתיכות של החדר, וההקשבה לתשובה
//        ├── speech            SpeechToTextRepository — הקלטה → טקסט
//        ├── voiceprints       VoiceprintRepository — איתחול וזיהוי טביעות קול
//        ├── wakeWord          WakeWordRepository — הגלאי ששומע את השם שלו
//        ├── memory            MemoryRepository — הזיכרון; מהמסך: מי נוכח
//        ├── room              RoomRepository — מה שנשמע בחדר, עד הסבב הבא של הסוכן המאזין
//        ├── host              HostRepository — הפקודות למארח
//        └── voice · fillers   הקול ומשפטי ההמתנה — בשביל HostProcess
// ============================================================

class AppRepository(
    appStateManager: AppStateManager,
    /** יש מוח (מפתח של Claude) — בשביל המסך. */
    isBrainConfigured: Boolean,
    stt: SpeechToText,
    tts: TextToSpeech,
    recognizer: SpeakerRecognizer,
    /** המיקרופון של הפלטפורמה. רק MicrophoneRepository נוגע בו. */
    microphoneDevice: Microphone,
    memoryStore: MemoryStore,
    files: DataFiles,
    /** השם של המארח — קבוע (HOST_NAME). הולך למסך ולזיהוי הדיבור. */
    val hostName: String,
    /** משפטי ההמתנה והקול שלהם — מ-filler-examples.json. */
    fillerExamples: FillerExamples,
    /** טווח ההתעוררות מההגדרות (.env). טווח שנשמר בפאנל גובר עליו. */
    val defaultWake: WakeSchedule,
    /** הגלאי של השם, מהפלטפורמה (אין מודל — NoWakeWordDetector). רק WakeWordRepository נוגע בו. */
    wakeWord: WakeWordDetector,
) : AutoCloseable {

    /** המצב, לקריאה בלבד: צילום (.value) או האזנה. לכתוב אפשר רק דרך הרפוזיטורים. */
    val states: AppStates = appStateManager

    val memory = MemoryRepository(appStateManager, memoryStore).also { it.load() }
    val speech = SpeechToTextRepository(appStateManager, stt, hostName)
    val voiceprints = VoiceprintRepository(appStateManager, recognizer)
    val wakeWord = WakeWordRepository(wakeWord)
    val room = RoomRepository(appStateManager)

    init {
        appStateManager.updateEnvironment {
            it.copy(
                isBrainConfigured = isBrainConfigured,
                isSpeechRecognitionConfigured = stt.isConfigured,
                isVoiceprintConfigured = recognizer.isConfigured,
                isWakeWordConfigured = wakeWord.isConfigured,
            )
        }
    }

    val voice = VoiceRepository(tts)

    // משפטי ההמתנה. ההקלטה שלהם רצה ברקע — ב-HostProcess.
    val fillers = FillerRepository(tts, files, fillerExamples)

    val host = HostRepository(appStateManager)
    val microphone = MicrophoneRepository(appStateManager, files, microphoneDevice)

    /**
     * סוגר את הגלאי של השם — גם אם תהליך עוד באמצע קטע: WakeWordRepository דואג שלא ייגע בו
     * אחרי זה. חוץ ממנו אין מה לסגור: שום דבר לא רץ כאן ברקע (זה של התהליכים), ואין מה לשמור —
     * כל שינוי בזיכרון כבר נכתב לקובץ.
     */
    override fun close() {
        wakeWord.close()
    }
}

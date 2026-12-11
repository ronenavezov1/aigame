package com.aigame.repository

import com.aigame.brain.Brain
import com.aigame.objects.WakeSchedule
import com.aigame.speech.SpeakerRecognizer
import com.aigame.speech.SpeechToText
import com.aigame.speech.TextToSpeech
import com.aigame.state.AppStateManager
import com.aigame.state.AppStates
import com.aigame.storage.DataFiles
import com.aigame.storage.MemoryStore
import com.aigame.storage.VoiceprintStore

// ============================================================
//  הרפוזיטורי שה-ViewModel מחזיק. מקבל מבחוץ את מקור האמת ואת
//  השירותים — מוח, שמיעה, קול, טביעת קול, אחסון וקבצים. מי שבונה
//  אותם: ServiceWiring, לפי מה שכל אפליקציה מעבירה לו.
//
//  ב-init בונה את הרפוזיטורים וטוען את הזיכרון ואת טביעות הקול,
//  לפי סדר השורות: כל שורה משתמשת רק במה שמעליה.
//
//      AppRepository
//        ├── states            המצב — מקור האמת היחיד, לקריאה בלבד
//        ├── microphone        MicrophoneRepository — הכפתור: שולח את ההקלטה הלאה
//        ├── speech            SpeechToTextRepository — הקלטה → טקסט
//        ├── voiceprints       VoiceprintRepository — איתחול וזיהוי טביעות קול
//        ├── memory            MemoryRepository — הזיכרון; מהמסך: מי נוכח
//        ├── host              HostRepository — הפקודות למארח
//        └── agent · voice · fillers   המוח, הקול ומשפטי ההמתנה — בשביל HostProcess
// ============================================================

class AppRepository(
    appStateManager: AppStateManager,
    brain: Brain,
    stt: SpeechToText,
    tts: TextToSpeech,
    recognizer: SpeakerRecognizer,
    memoryStore: MemoryStore,
    voiceprintStore: VoiceprintStore,
    files: DataFiles,
    /** השם של המארח — מ-style-examples.json. הולך למסך ולזיהוי הדיבור. */
    val hostName: String,
    /** טווח ההתעוררות מההגדרות (.env). טווח שנשמר בפאנל גובר עליו. */
    val defaultWake: WakeSchedule,
) : AutoCloseable {

    /** המצב, לקריאה בלבד: צילום (.value) או האזנה. לכתוב אפשר רק דרך הרפוזיטורים. */
    val states: AppStates = appStateManager

    val memory = MemoryRepository(appStateManager, memoryStore).also { it.load() }
    val speech = SpeechToTextRepository(appStateManager, stt, hostName)
    val voiceprints = VoiceprintRepository(appStateManager, recognizer, voiceprintStore).also { it.load() }
    val agent = AgentRepository(appStateManager, brain)

    init {
        appStateManager.updateEnvironment {
            it.copy(
                isBrainConfigured = agent.isConfigured,
                isSpeechRecognitionConfigured = stt.isConfigured,
                isVoiceprintConfigured = recognizer.isConfigured,
            )
        }
    }

    val voice = VoiceRepository(tts)

    // משפטי ההמתנה. ההקלטה שלהם רצה ברקע — ב-HostProcess.
    val fillers = FillerRepository(tts, files)

    val host = HostRepository(appStateManager)
    val microphone = MicrophoneRepository(appStateManager, files)

    /**
     * אין מה לסגור: שום דבר לא רץ כאן ברקע (זה של התהליכים), ואין מה לשמור —
     * כל שינוי בזיכרון כבר נכתב לקובץ. נשאר כאן כדי שיהיה מקום אחד לסגור בו.
     */
    override fun close() {}
}

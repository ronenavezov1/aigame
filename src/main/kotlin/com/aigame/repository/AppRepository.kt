package com.aigame.repository

import com.aigame.Env
import com.aigame.speech.GeminiApi
import com.aigame.speech.GeminiSpeechToText
import com.aigame.speech.GeminiTextToSpeech
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.NoSpeechToText
import com.aigame.speech.NoTextToSpeech
import com.aigame.speech.SherpaSpeakerRecognizer
import com.aigame.speech.SpeakerRecognizer
import com.aigame.state.AppStateManager
import com.aigame.state.AppStates
import com.aigame.storage.MemoryStorage
import com.aigame.storage.VoiceprintStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

private val log = LoggerFactory.getLogger("AppRepository")

// ============================================================
//  הרפוזיטורי שה-ViewModel מחזיק. מקבל את AppStateManager מ-Main,
//  טוען את הזיכרון מהקבצים, ובונה את שירותי הדיבור ואת הרפוזיטורים.
//  המיקרופון והרמקול הם של המסך, והתהליכים של Main — שם הם נבנים.
//
//  הכל נבנה ב-init, לפי סדר השורות: כל שורה משתמשת רק במה שמעליה.
//
//      AppRepository
//        ├── states            המצב — מקור האמת היחיד, לקריאה בלבד
//        ├── microphone        MicrophoneRepository — הכפתור: שולח את ההקלטה הלאה
//        ├── speech            SpeechToTextRepository — הקלטה → טקסט
//        ├── voiceprints       VoiceprintRepository — איתחול וזיהוי טביעות קול
//        ├── memory            MemoryRepository — הזיכרון; מהמסך: מי נוכח
//        └── host              HostRepository — המארח (Agent + Memory + Voice)
// ============================================================

class AppRepository(appStateManager: AppStateManager) : AutoCloseable {

    /** המצב, לקריאה בלבד: צילום (.value) או האזנה. לכתוב אפשר רק דרך הרפוזיטורים. */
    val states: AppStates = appStateManager

    // SupervisorJob: מאזין אחד שנכשל לא מפיל את השאר.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val dataDir: Path = Path.of(Env.get("PARTY_DATA_DIR", "data")).toAbsolutePath().also {
        Files.createDirectories(it)
        log.info("הזיכרון נשמר ב-{}", it)
    }

    val memory = MemoryRepository(appStateManager, MemoryStorage(dataDir)).also { it.load() }

    // שירותי הדיבור. מפתח אחד של Gemini = קול ושמיעה. בלעדיו: כתובית והקלדה.
    private val gemini = Env.get("GOOGLE_API_KEY")?.let(::GeminiApi)
        .also { if (it == null) log.warn("אין GOOGLE_API_KEY — בלי קול ובלי שמיעה") }
    private val stt = gemini?.let { GeminiSpeechToText(it, model = Env.get("GOOGLE_STT_MODEL", "gemini-3.8-flash")) }
        ?: NoSpeechToText
    val speech = SpeechToTextRepository(appStateManager, stt)
    private val tts = gemini?.let(::GeminiTextToSpeech) ?: NoTextToSpeech

    // טביעת קול: מודל מקומי. בלעדיו — כל מי שמדבר הוא "user".
    private val recognizer = speakerRecognizer(Path.of(Env.get("VOICEPRINT_MODEL", "models/wespeaker_en_voxceleb_resnet34_LM.onnx")))
    val voiceprints = VoiceprintRepository(appStateManager, recognizer, VoiceprintStorage(dataDir)).also { it.load() }

    private val agent = AgentRepository(appStateManager, memory)

    init {
        appStateManager.updateEnvironment {
            it.copy(
                isBrainConfigured = agent.isConfigured,
                isSpeechRecognitionConfigured = stt.isConfigured,
                isVoiceprintConfigured = recognizer.isConfigured,
            )
        }
    }

    private val voice = VoiceRepository(tts)

    // משפטי ההמתנה מוקלטים ברקע בהדלקה הראשונה, ונשמרים ב-data/fillers.
    private val fillers = FillerRepository(tts, dataDir.resolve("fillers")).also { scope.launch { it.prepare() } }

    val host = HostRepository(appStateManager, agent, memory, voice, fillers, scope).also { it.start() }
    val microphone = MicrophoneRepository(appStateManager, dataDir)

    /** עוצר את המאזינים. אין מה לשמור — כל שינוי בזיכרון כבר נכתב לקובץ. */
    override fun close() = scope.cancel()
}

/** יש מודל והספרייה המקומית נטענת — טביעת קול. אחרת בלעדיה, והמסיבה ממשיכה. */
private fun speakerRecognizer(model: Path): SpeakerRecognizer {
    if (!Files.exists(model)) {
        log.warn("אין מודל טביעת קול ב-{} — כל מי שמדבר הוא user", model.toAbsolutePath())
        return NoSpeakerRecognizer
    }
    return try {
        SherpaSpeakerRecognizer(model)
    } catch (e: UnsatisfiedLinkError) {
        log.error("הספרייה של טביעת הקול לא נטענה: {}", e.message)
        NoSpeakerRecognizer
    } catch (e: Exception) {
        log.error("טביעת הקול לא עלתה: {}", e.message)
        NoSpeakerRecognizer
    }
}

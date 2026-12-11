package com.aigame

import com.aiagent.lib.llm.AnthropicLlmClient
import com.aiagent.lib.llm.GoogleLlmClient
import com.aiagent.lib.llm.LocalLlmClient
import com.aiagent.lib.llm.RetryPolicy
import com.aigame.brain.Brain
import com.aigame.orchestrator.Llms
import com.aigame.orchestrator.OrchestratorBrain
import com.aigame.process.WakeSchedule
import com.aigame.speech.GeminiApi
import com.aigame.speech.GeminiSpeechToText
import com.aigame.speech.GeminiTextToSpeech
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.NoSpeechToText
import com.aigame.speech.NoTextToSpeech
import com.aigame.speech.SherpaSpeakerRecognizer
import com.aigame.speech.SpeakerRecognizer
import com.aigame.speech.SpeechToText
import com.aigame.speech.TextToSpeech
import com.aigame.storage.DataFiles
import com.aigame.storage.ExamplesStorage
import com.aigame.storage.FolderDataFiles
import com.aigame.storage.MemoryStorage
import com.aigame.storage.MemoryStore
import com.aigame.storage.VoiceprintStorage
import com.aigame.storage.VoiceprintStore
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

private val log = LoggerFactory.getLogger("AiWiring")

// במסיבה עדיף להיכשל מהר ולהגיד משהו: ניסיון חוזר אחד, אחרי שנייה.
private val PARTY_RETRY = RetryPolicy(maxAttempts = 2, firstDelayMs = 1_000)

/** כל מה ש-AppRepository מקבל מבחוץ — בנוי למחשב. */
class DesktopServices(
    val brain: Brain,
    val stt: SpeechToText,
    val tts: TextToSpeech,
    val recognizer: SpeakerRecognizer,
    val memoryStore: MemoryStore,
    val voiceprintStore: VoiceprintStore,
    val files: DataFiles,
    val hostName: String,
)

// ============================================================
//  השירותים של המחשב, מה-.env — המקום היחיד שבונה שירותים.
//
//    מוח       Claude (ANTHROPIC_API_KEY) → OrchestratorBrain
//    שמיעה/קול Gemini (GOOGLE_API_KEY). בלעדיו: כתובית והקלדה
//    טביעת קול  מודל מקומי (VOICEPRINT_MODEL). בלעדיו: כולם user
//    קבצים     PARTY_DATA_DIR (ברירת מחדל data/)
// ============================================================

object AiWiring {

    fun build(): DesktopServices {
        val dataDir = Path.of(Env.get("PARTY_DATA_DIR", "data")).toAbsolutePath()
        Files.createDirectories(dataDir)
        log.info("הזיכרון נשמר ב-{}", dataDir)

        // מה שכתבת לסוכן ב-resources: השם שלו, הסגנון, ומשימות לדוגמה.
        val examples = ExamplesStorage.load()

        // שירותי הדיבור. מפתח אחד של Gemini = קול ושמיעה.
        val gemini = Env.get("GOOGLE_API_KEY")?.let(::GeminiApi)
        if (gemini == null) log.warn("אין GOOGLE_API_KEY — בלי קול ובלי שמיעה")
        val stt = gemini?.let { GeminiSpeechToText(it, model = Env.get("GOOGLE_STT_MODEL", "gemini-3.8-flash")) } ?: NoSpeechToText
        val tts = gemini?.let(::GeminiTextToSpeech) ?: NoTextToSpeech

        return DesktopServices(
            brain = OrchestratorBrain(buildLlms(), examples),
            stt = stt,
            tts = tts,
            recognizer = speakerRecognizer(Path.of(Env.get("VOICEPRINT_MODEL", "models/wespeaker_en_voxceleb_resnet34_LM.onnx"))),
            memoryStore = MemoryStorage(dataDir),
            voiceprintStore = VoiceprintStorage(dataDir),
            files = FolderDataFiles(dataDir),
            hostName = examples.style.name,
        )
    }

    /** מתי הוא קם לבד: WAKE_MIN_MINUTES (ברירת מחדל 5) ו-WAKE_MAX_MINUTES (ברירת מחדל 10, לא פחות מהמינימום). */
    fun wakeSchedule(): WakeSchedule {
        val minMinutes = Env.get("WAKE_MIN_MINUTES")?.toLongOrNull() ?: 5
        val maxMinutes = (Env.get("WAKE_MAX_MINUTES")?.toLongOrNull() ?: 10).coerceAtLeast(minMinutes)
        return WakeSchedule(minMinutes * 60_000, maxMinutes * 60_000)
    }

    /** כל LLM שיש לו מפתח. איזה מהם מקבל כל סוכן — HostOrchestrator מחליט. */
    fun buildLlms(): Llms {
        val anthropicKey = Env.get("ANTHROPIC_API_KEY")
        if (anthropicKey == null) log.warn("אין ANTHROPIC_API_KEY — המארח לא יחשוב")
        val googleKey = Env.get("GOOGLE_API_KEY")

        return Llms(
            claude = anthropicKey?.let {
                AnthropicLlmClient(
                    apiKey = it,
                    workspaceId = Env.get("ANTHROPIC_WORKSPACE_ID"),
                    serverFallback = Env.get("ANTHROPIC_FALLBACKS", "true") != "false",
                    retry = PARTY_RETRY,
                )
            },
            gemini = googleKey?.let {
                GoogleLlmClient(apiKey = it, fastModel = "gemini-2.5-flash", smartModel = "gemini-2.5-pro", retry = PARTY_RETRY)
            },
            local = LocalLlmClient(),
        )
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
}

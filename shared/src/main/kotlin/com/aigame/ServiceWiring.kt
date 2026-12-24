package com.aigame

import com.aiagent.lib.llm.AnthropicLlmClient
import com.aiagent.lib.llm.LocalLlmClient
import com.aiagent.lib.llm.RetryPolicy
import com.aigame.orchestrator.Llms
import com.aigame.objects.HOST_NAME
import com.aigame.objects.HostExamples
import com.aigame.objects.WakeSchedule
import com.aigame.speech.GeminiApi
import com.aigame.speech.GeminiSpeechToText
import com.aigame.speech.GeminiTextToSpeech
import com.aigame.speech.NoSpeechToText
import com.aigame.speech.NoTextToSpeech
import com.aigame.speech.SpeakerRecognizer
import com.aigame.speech.SpeechToText
import com.aigame.speech.TextToSpeech
import com.aigame.speech.WakeWordDetector
import com.aigame.storage.DataFiles
import com.aigame.storage.ExamplesStorage
import com.aigame.storage.FolderDataFiles
import com.aigame.storage.MemoryStorage
import com.aigame.storage.MemoryStore
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

private val log = LoggerFactory.getLogger("ServiceWiring")

// במסיבה עדיף להיכשל מהר ולהגיד משהו: ניסיון חוזר אחד, אחרי שנייה.
private val PARTY_RETRY = RetryPolicy(maxAttempts = 2, firstDelayMs = 1_000)

/** כל מה ש-AppRepository והתהליכים מקבלים מבחוץ. */
class AppServices(
    /** ה-LLM-ים: Claude למארח. HostProcess בונה מהם HostOrchestrator בכל תור. */
    val llms: Llms,
    /** מה שכתבת לסוכן ב-resources: הסגנון, משימות לדוגמה, ומשפטי ההמתנה. */
    val examples: HostExamples,
    val stt: SpeechToText,
    val tts: TextToSpeech,
    val recognizer: SpeakerRecognizer,
    val memoryStore: MemoryStore,
    val files: DataFiles,
    /** השם שלו — קבוע: HOST_NAME. */
    val hostName: String,
    val wakeSchedule: WakeSchedule,
    /** הגלאי של השם, מהפלטפורמה. אין מודל — NoWakeWordDetector, ואף אחד לא מקשיב לשם. בלי ברירת מחדל: אי אפשר לשכוח אותו. */
    val wakeWord: WakeWordDetector,
) {
    /** יש מוח: המארח רץ על Claude. בלעדיו הוא אומר משפט קבוע. */
    val isBrainConfigured: Boolean get() = llms.claude != null
}

// ============================================================
//  המקום היחיד שבונה את השירותים — לשתי האפליקציות.
//
//  ההגדרות מגיעות כפונקציה: במחשב מה-.env (Env), באנדרואיד מה-BuildConfig.
//  את מה שתלוי בפלטפורמה — התיקייה, טביעת הקול והגלאי של השם — כל אפליקציה בונה בעצמה.
//
//    מוח       Claude (ANTHROPIC_API_KEY) → llms. את HostOrchestrator בונה HostProcess
//    מודל ביתי Ollama ברשת שלך (LOCAL_LLM_URL + LOCAL_LLM_MODEL) → llms. אף סוכן עוד לא משתמש בו
//    שמיעה/קול Gemini (GOOGLE_API_KEY). בלעדיו: כתובית והקלדה
//    קבצים     dataDir — הזיכרון, טביעות הקול, הקלטות
// ============================================================

object ServiceWiring {

    fun build(
        settings: (String) -> String?,
        dataDir: Path,
        recognizer: SpeakerRecognizer,
        wakeWord: WakeWordDetector,
    ): AppServices {
        Files.createDirectories(dataDir)
        log.info("הזיכרון נשמר ב-{}", dataDir)

        // מה שכתבת לסוכן ב-resources: הסגנון, משימות לדוגמה, ומשפטי ההמתנה.
        val examples = ExamplesStorage.load()

        // שירותי הדיבור. מפתח אחד של Gemini = קול ושמיעה.
        val gemini = settings("GOOGLE_API_KEY")?.let { GeminiApi(it) }
        if (gemini == null) log.warn("אין GOOGLE_API_KEY — בלי קול ובלי שמיעה")
        val stt = gemini?.let { GeminiSpeechToText(it, model = settings("GOOGLE_STT_MODEL") ?: "gemini-3.8-flash") } ?: NoSpeechToText
        val tts = gemini?.let(::GeminiTextToSpeech) ?: NoTextToSpeech

        return AppServices(
            llms = buildLlms(settings),
            examples = examples,
            stt = stt,
            tts = tts,
            recognizer = recognizer,
            memoryStore = MemoryStorage(dataDir),
            files = FolderDataFiles(dataDir),
            hostName = HOST_NAME,
            wakeSchedule = wakeSchedule(settings),
            wakeWord = wakeWord,
        )
    }

    /**
     * מתי הוא קם לבד, כשלא נשמר טווח במסך הערב: WAKE_MIN_MINUTES (ברירת מחדל 5) ו-WAKE_MAX_MINUTES (ברירת
     * מחדל 10, לא פחות מהמינימום). רק מה-.env של המחשב — האנדרואיד לא מעביר אותם, ושם זו תמיד ברירת המחדל.
     */
    fun wakeSchedule(settings: (String) -> String?): WakeSchedule {
        val minMinutes = settings("WAKE_MIN_MINUTES")?.toLongOrNull() ?: 5
        val maxMinutes = (settings("WAKE_MAX_MINUTES")?.toLongOrNull() ?: 10).coerceAtLeast(minMinutes)
        return WakeSchedule(minMinutes * 60_000, maxMinutes * 60_000)
    }

    /** Claude, והמודל הביתי אם יש לו כתובת ושם. Gemini כ-LLM לא בשימוש אצל אף סוכן. */
    fun buildLlms(settings: (String) -> String?): Llms {
        val anthropicKey = settings("ANTHROPIC_API_KEY")
        if (anthropicKey == null) log.warn("אין ANTHROPIC_API_KEY — המארח לא יחשוב")

        return Llms(
            claude = anthropicKey?.let {
                AnthropicLlmClient(
                    apiKey = it,
                    workspaceId = settings("ANTHROPIC_WORKSPACE_ID"),
                    serverFallback = settings("ANTHROPIC_FALLBACKS") != "false",
                    retry = PARTY_RETRY,
                )
            },
            local = localLlm(settings),
        )
    }

    /** המודל הביתי (Ollama), כמו כל שרת אחר: כתובת ושם מודל מההגדרות. בלי כתובת — אין, וזה בסדר. */
    private fun localLlm(settings: (String) -> String?): LocalLlmClient? {
        val url = settings("LOCAL_LLM_URL")?.let(::serverUrl) ?: return null
        val model = settings("LOCAL_LLM_MODEL")
        if (model == null) {
            log.warn("יש LOCAL_LLM_URL בלי LOCAL_LLM_MODEL — בלי המודל הביתי")
            return null
        }
        log.info("המודל הביתי: {} ב-{}", model, url)
        return LocalLlmClient(fastModel = model, baseUrl = url, retry = PARTY_RETRY)
    }

    /** הכתובת נכתבת ביד ומתחלפת — מספיק "192.168.0.10:11434". */
    internal fun serverUrl(text: String): String = text.trim().let { if ("://" in it) it else "http://$it" }
}

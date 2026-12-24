package com.aigame

import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.NoWakeWordDetector
import com.aigame.speech.SherpaSpeakerRecognizer
import com.aigame.speech.SherpaWakeWordDetector
import com.aigame.speech.SpeakerRecognizer
import com.aigame.speech.WakeWordDetector
import com.aigame.speech.WakeWordModel
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

private val log = LoggerFactory.getLogger("AiWiring")

// ============================================================
//  השירותים של המחשב. את הבנייה עצמה עושה ServiceWiring (ב-shared),
//  משותף עם האנדרואיד. כאן רק מה שמיוחד למחשב:
//
//    הגדרות      מה-.env (Env)
//    קבצים       PARTY_DATA_DIR (ברירת מחדל data/)
//    טביעת קול   sherpa של Linux, מהמודל ב-VOICEPRINT_MODEL. בלי המודל: כולם user
//    השם שלו     sherpa של Linux, מתיקיית המודל ב-WAKE_WORD_MODEL. בלי המודל: לא מקשיבים לשם
// ============================================================

object AiWiring {

    /**
     * התיקייה של המודל של השם, כש-WAKE_WORD_MODEL לא מוגדר — יחסית לתיקיית השורש. הטאבלט לוקח מאותה תיקייה
     * בבנייה (androidApp/build.gradle.kts; WakeWordBuildScriptTest בודק).
     */
    internal const val WAKE_WORD_MODEL_DIR = "models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01"

    fun build(): AppServices {
        val dataDir = Path.of(Env.get("PARTY_DATA_DIR", "data")).toAbsolutePath()
        val recognizer = speakerRecognizer(Path.of(Env.get("VOICEPRINT_MODEL", "models/wespeaker_en_voxceleb_resnet34_LM.onnx")))
        val wakeWord = wakeWordDetector(Path.of(Env.get("WAKE_WORD_MODEL", WAKE_WORD_MODEL_DIR)))
        return ServiceWiring.build({ Env.get(it) }, dataDir, recognizer, wakeWord)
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

    /**
     * יש תיקיית מודל עם כל הקבצים, והספרייה המקומית נטענת — הגלאי של השם. אחרת בלעדיו, והמסיבה ממשיכה.
     * קובץ בגודל לא נכון (קטוע), או מילה עם טוקן שאין במודל או עם סף שאינו מספר — גם בלעדיו:
     * SherpaWakeWordDetector זורק לפני sherpa, והשורה ביומן אומרת מה.
     */
    internal fun wakeWordDetector(dir: Path): WakeWordDetector {
        if (!Files.isDirectory(dir)) {
            log.warn("אין מודל של השם ב-{} — לא מקשיבים לשם", dir.toAbsolutePath())
            return NoWakeWordDetector
        }
        val missing = WakeWordModel.FILES.filterNot { Files.isRegularFile(dir.resolve(it)) }
        if (missing.isNotEmpty()) {
            log.warn("חסרים קבצים במודל של השם ב-{}: {} — לא מקשיבים לשם", dir.toAbsolutePath(), missing.joinToString())
            return NoWakeWordDetector
        }
        return try {
            SherpaWakeWordDetector(dir)
        } catch (e: UnsatisfiedLinkError) {
            log.error("הספרייה של הגלאי של השם לא נטענה: {}", e.message)
            NoWakeWordDetector
        } catch (e: Exception) {
            log.error("הגלאי של השם לא עלה: {}", e.message)
            NoWakeWordDetector
        }
    }
}

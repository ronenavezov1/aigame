package com.aigame

import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.SherpaSpeakerRecognizer
import com.aigame.speech.SpeakerRecognizer
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

private val log = LoggerFactory.getLogger("AiWiring")

// ============================================================
//  השירותים של המחשב. את הבנייה עצמה עושה ServiceWiring (ב-services),
//  משותף עם האנדרואיד. כאן רק מה שמיוחד למחשב:
//
//    הגדרות      מה-.env (Env)
//    קבצים       PARTY_DATA_DIR (ברירת מחדל data/)
//    טביעת קול   sherpa של Linux, מהמודל ב-VOICEPRINT_MODEL. בלעדיו: כולם user
// ============================================================

object AiWiring {

    fun build(): AppServices {
        val dataDir = Path.of(Env.get("PARTY_DATA_DIR", "data")).toAbsolutePath()
        val recognizer = speakerRecognizer(Path.of(Env.get("VOICEPRINT_MODEL", "models/wespeaker_en_voxceleb_resnet34_LM.onnx")))
        return ServiceWiring.build({ Env.get(it) }, dataDir, recognizer)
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

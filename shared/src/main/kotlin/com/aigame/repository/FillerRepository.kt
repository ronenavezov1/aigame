package com.aigame.repository

import com.aigame.objects.FillerExamples
import com.aigame.speech.SpeechStyle
import com.aigame.speech.SpeechVoice
import com.aigame.speech.TextToSpeech
import com.aigame.storage.DataFiles
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import kotlin.random.Random

private val log = LoggerFactory.getLogger("FillerRepository")

// ============================================================
//  משפטים מוקלטים מראש, שיוצאים בלי המתנה — מ-filler-examples.json:
//    משפטי המתנה  מבטלים את השקט של 10–15 שניות שבזמן שהמוח חושב
//    "לא הבנתי"   כשההקלטה לא הובנה — גם זה צריך לצאת מיד
//
//    prepare()          בהדלקה, ברקע: מקליט את מה שעוד לא מוקלט
//    pick / misheard()  משפט אקראי עם האודיו שלו — או null אם עוד אין
//
//  כל משפט נשמר בקובץ לפי התוכן שלו (המשפט והקול): מי שעורך את הקובץ —
//  המשפט החדש מוקלט מחדש, ולא יוצא עם ההקלטה של משפט אחר.
// ============================================================

class FillerRepository(
    private val tts: TextToSpeech,
    private val files: DataFiles,
    private val examples: FillerExamples,
    private val random: Random = Random.Default,
) {
    /** משפט המתנה מוכן. */
    class Filler(val text: String, val audio: ByteArray)

    private val style = SpeechStyle(SpeechVoice.parse(examples.voice) ?: SpeechVoice.PUCK, examples.delivery)

    suspend fun prepare() {
        record(examples.thinking, "thinking")
        record(examples.misheard, "misheard")
    }

    /** משפט המתנה, בזמן שהמוח חושב. */
    fun pick(): Filler? = pickFrom(examples.thinking, "thinking")

    /** "לא הבנתי". */
    fun misheard(): Filler? = pickFrom(examples.misheard, "misheard")

    private suspend fun record(lines: List<String>, kind: String) {
        for (text in lines) {
            val file = fileOf(kind, text)
            if (files.exists(file)) continue
            try {
                tts.synthesize(text, style)?.let { files.write(file, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("משפט המתנה לא הוקלט ({}): {}", text, e.message)
            }
        }
    }

    private fun pickFrom(lines: List<String>, kind: String): Filler? {
        val ready = lines.filter { files.exists(fileOf(kind, it)) }
        if (ready.isEmpty()) return null
        val text = ready.random(random)
        val audio = files.read(fileOf(kind, text)) ?: return null
        return Filler(text, audio)
    }

    // במחשב: data/fillers/. השם — טביעה של המשפט ושל הקול: משפט או קול אחרים, קובץ אחר.
    private fun fileOf(kind: String, text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$text|${style.voice}|${style.delivery}".toByteArray())
        return "fillers/$kind-${digest.take(8).joinToString("") { "%02x".format(it) }}.wav"
    }
}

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

// מעלים כשדרך ההקראה משתנה, וההקלטות השמורות כבר לא טובות: הן מוקלטות מחדש.
// 2 — בהקלטות שלפניה נאמרה בקול הוראת המשחק באנגלית (GeminiTextToSpeech.part).
private const val RECORDING_VERSION = 2

// ============================================================
//  משפטים מוקלטים מראש, שיוצאים בלי המתנה — מ-filler-examples.json:
//    משפטי המתנה  מבטלים את השקט של 10–15 שניות שבזמן שהמוח חושב
//    "לא הבנתי"   כשההקלטה לא הובנה — גם זה צריך לצאת מיד
//    קריאה בשם    "מה אתה רוצה??" / "מה?" כשקוראים לו, "טוב, לא משנה." כשלא ענו לו
//
//    prepare()          בהדלקה, ברקע: מקליט את מה שעוד לא מוקלט — את משפטי הקריאה ראשונים
//    pick / misheard()  משפט אקראי עם האודיו שלו — או null אם עוד אין
//    whenCalled / nobodyAnswered()  תמיד משפט: מוקלט אם יש; אם לא — בלי אודיו,
//                                   ויוצא בהקראה רגילה (לאט יותר, אבל הוא עונה)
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

    /** משפט לקריאה בשם. בלי אודיו — עוד לא הוקלט. */
    class ReadyLine(val text: String, val audio: ByteArray?)

    private val style = SpeechStyle(SpeechVoice.parse(examples.voice) ?: SpeechVoice.PUCK, examples.delivery)

    suspend fun prepare() {
        // קוראים לו כבר בהתחלה — משפטי הקריאה לא מחכים בתור אחרי כל משפטי ההמתנה.
        record(examples.called, "called")
        record(examples.calledAwake, "called-awake")
        record(examples.nobodyAnswered, "nobody")
        record(examples.thinking, "thinking")
        record(examples.misheard, "misheard")
    }

    /** משפט המתנה, בזמן שהמוח חושב. */
    fun pick(): Filler? = pickFrom(examples.thinking, "thinking")

    /** "לא הבנתי". */
    fun misheard(): Filler? = pickFrom(examples.misheard, "misheard")

    /** קראו לו בשם: "מה אתה רוצה??" — או, כשהוא כבר ער, "מה?". */
    fun whenCalled(awake: Boolean): ReadyLine =
        if (awake) readyFrom(examples.calledAwake, "called-awake", fixed = "מה?")
        else readyFrom(examples.called, "called", fixed = "מה אתה רוצה??")

    /** קראו לו, והוא הקשיב — ואף אחד לא ענה. */
    fun nobodyAnswered(): ReadyLine = readyFrom(examples.nobodyAnswered, "nobody", fixed = "טוב, לא משנה.")

    private suspend fun record(lines: List<String>, kind: String) {
        for (text in lines) {
            val file = fileOf(kind, text)
            if (files.exists(file)) continue
            try {
                tts.synthesize(text, style)?.let { files.write(file, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("משפט מוכן לא הוקלט ({}): {}", text, e.message)
            }
        }
    }

    // מוקלט — עם האודיו. אין — משפט מהקבוצה, בלי אודיו. קבוצה ריקה — המשפט הקבוע.
    private fun readyFrom(lines: List<String>, kind: String, fixed: String): ReadyLine {
        pickFrom(lines, kind)?.let { return ReadyLine(it.text, it.audio) }
        return ReadyLine(lines.randomOrNull(random) ?: fixed, audio = null)
    }

    private fun pickFrom(lines: List<String>, kind: String): Filler? {
        val ready = lines.filter { files.exists(fileOf(kind, it)) }
        if (ready.isEmpty()) return null
        val text = ready.random(random)
        val audio = files.read(fileOf(kind, text)) ?: return null
        return Filler(text, audio)
    }

    // במחשב: data/fillers/. השם — טביעה של המשפט, של הקול ושל הגרסה: משפט או קול אחרים, קובץ אחר.
    private fun fileOf(kind: String, text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$text|${style.voice}|${style.delivery}|$RECORDING_VERSION".toByteArray())
        return "fillers/$kind-${digest.take(8).joinToString("") { "%02x".format(it) }}.wav"
    }
}

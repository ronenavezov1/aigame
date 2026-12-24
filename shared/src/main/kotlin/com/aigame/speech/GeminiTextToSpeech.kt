package com.aigame.speech

import com.aigame.audio.wavOf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Base64

// ============================================================
//  טקסט → אודיו בעברית, דרך מודלי ההקראה של Gemini.
//
//  שולחים הוראת משחק + טקסט, ומקבלים אודיו. ההוראה אסור שתיאמר בקול, ואיך
//  מפרידים אותה תלוי במודל: 3.8 — בשדה משלה, 2.5 — בפרק מעל הטקסט (part).
//  כל SpeechVoice הוא מודל + קול: CHARON_PRO רץ על Pro (איכותי יותר,
//  איטי יותר), השאר על Flash. נגמרה המכסה היומית של מודל — עוברים לאחר.
// ============================================================

private const val QUICK_MODEL = "gemini-3.8-flash-tts"
private const val QUICK_BACKUP = "gemini-2.5-flash-preview-tts"
private const val RICH_MODEL = "gemini-2.5-pro-preview-tts"

// לכל מודל מכסה יומית משלו. נגמרה בראשון — עוברים לבא (withQuotaFallback).
private val QUICK_MODELS = listOf(QUICK_MODEL, QUICK_BACKUP, RICH_MODEL)
private val RICH_MODELS = listOf(RICH_MODEL, QUICK_MODEL, QUICK_BACKUP)

// מודלים שמקבלים את ההוראה בתוך הטקסט, מתחת לכותרת. כל השאר מקריאים את הטקסט מילה במילה.
private val NOTES_IN_TEXT = setOf(QUICK_BACKUP, RICH_MODEL)

// Gemini מחזיר PCM של 16 ביט, מונו, 24kHz — לפעמים בלי כותרת WAV.

class GeminiTextToSpeech(private val gemini: GeminiApi) : TextToSpeech {

    override suspend fun synthesize(text: String, style: SpeechStyle): ByteArray {
        val (models, voiceName) = when (style.voice) {
            SpeechVoice.CHARON_PRO -> RICH_MODELS to "Charon"
            SpeechVoice.PUCK -> QUICK_MODELS to "Puck"
            SpeechVoice.FENRIR -> QUICK_MODELS to "Fenrir"
        }
        val response = withQuotaFallback(models) { model -> gemini.generate(model, request(model, text, voiceName, style.delivery)) }
        val audio = partsOf(response).firstNotNullOfOrNull { it["inlineData"]?.jsonObject }
            ?.get("data")?.jsonPrimitive?.content
            ?: error("אין אודיו בתשובה")
        return asWav(Base64.getDecoder().decode(audio))
    }

    private fun request(model: String, text: String, voice: String, delivery: String): JsonObject = buildJsonObject {
        putJsonArray("contents") {
            add(buildJsonObject { putJsonArray("parts") { add(part(model, text, delivery)) } })
        }
        putJsonObject("generationConfig") {
            putJsonArray("responseModalities") { add("AUDIO") }
            putJsonObject("speechConfig") {
                // אצל 2.5 השפה כתובה בהוראה (ttsPrompt).
                if (model !in NOTES_IN_TEXT) put("languageCode", "he-IL")
                putJsonObject("voiceConfig") { putJsonObject("prebuiltVoiceConfig") { put("voiceName", voice) } }
            }
        }
    }

    /**
     * המשפט, והוראת המשחק כמו שהמודל מצפה לה.
     *
     * 3.8 מתייחס לטקסט כתמליל מדויק: עם הכותרות של ttsPrompt הוא אמר בקול
     * "Director's notes. Language: Hebrew…" לפני כל משפט. ההוראה — רק ב-speech_metadata.
     */
    private fun part(model: String, text: String, delivery: String): JsonObject = buildJsonObject {
        if (model in NOTES_IN_TEXT) {
            put("text", ttsPrompt(text, delivery))
        } else {
            put("text", text)
            val style = oneLine(delivery)
            if (style.isNotEmpty()) putJsonObject("speech_metadata") { put("style", style) }
        }
    }

    /** שורה אחת, בלי כותרות משלה — כדי שלא תיפתח בטעות פרק חדש. */
    private fun oneLine(delivery: String): String = delivery.replace(Regex("[\\r\\n#]+"), " ").trim().take(200)

    /**
     * למודלי 2.5: הוראת המשחק והטקסט בשני פרקים נפרדים, עם כותרות.
     *
     * כשהם היו צמודים ("Say this in Hebrew, cheeky:\n<טקסט>"), המודל הקריא
     * גם את ההוראה עצמה — בבדיקה מולו זה הוסיף כ-3 שניות דיבור כמעט בכל
     * פעם. עם כותרות הוא מקריא רק את מה שתחת TRANSCRIPT.
     */
    internal fun ttsPrompt(text: String, delivery: String): String = buildString {
        append("### DIRECTOR'S NOTES\nLanguage: Hebrew.")
        val notes = oneLine(delivery)
        if (notes.isNotEmpty()) append(" Delivery: $notes.")
        append("\n\n### TRANSCRIPT\n$text")
    }

    /** הרמקול קורא WAV. אם הגיע PCM גולמי (24kHz, 16 ביט, מונו) — עוטפים אותו בכותרת. */
    private fun asWav(audio: ByteArray): ByteArray {
        if (audio.size >= 4 && String(audio, 0, 4) == "RIFF") return audio
        return wavOf(audio, sampleRate = 24_000)
    }
}

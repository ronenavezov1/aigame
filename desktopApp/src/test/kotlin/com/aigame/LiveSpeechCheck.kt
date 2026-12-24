package com.aigame

import com.aiagent.lib.llm.AnthropicLlmClient
import com.aigame.orchestrator.HostInput
import com.aigame.orchestrator.HostOrchestrator
import com.aigame.audio.pcmSamples
import com.aigame.orchestrator.Llms
import com.aigame.speech.GeminiApi
import com.aigame.speech.GeminiSpeechToText
import com.aigame.speech.GeminiTextToSpeech
import com.aigame.speech.SpeechStyle
import com.aigame.speech.SpeechVoice
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * הקול מקצה לקצה, מול השירותים האמיתיים: Claude כותב משפט ובוחר קול וטון →
 * Gemini מקריא → Gemini מתמלל בחזרה את מה שהוקרא.
 *
 * ובדיקה שהוראת המשחק לא נאמרת בקול, במשפטים הקצרים של קריאה בשם.
 *
 * רק עם LIVE_SPEECH_CHECK=<תיקייה לקבצי ה-WAV>, ועם שני המפתחות ב-.env.
 */
class LiveSpeechCheck {

    @Test
    fun roundTrip() = runBlocking {
        val out = File(System.getenv("LIVE_SPEECH_CHECK") ?: return@runBlocking).apply { mkdirs() }
        val claude = AnthropicLlmClient(apiKey = Env.get("ANTHROPIC_API_KEY")!!)
        val gemini = GeminiApi(Env.get("GOOGLE_API_KEY")!!)
        val context = FakeContext(Llms(claude = claude))

        val inputs = listOf(
            "יאללה, אני מוכן לנאום הכתרה! תן לי הקדמה של מלך",
            "שמעת? רוני הפיל את הכוס על הספה",
        )
        inputs.forEachIndexed { i, text ->
            val output = HostOrchestrator(context).run(HostInput.Heard(text))
            println("=== ${output.style.voice} · ${output.style.delivery}\n    ${output.speech}")

            val started = System.currentTimeMillis()
            val wav = GeminiTextToSpeech(gemini).synthesize(output.speech, output.style)
            println("    הקראה: ${System.currentTimeMillis() - started}ms")
            File(out, "${i + 1}-${output.style.voice}.wav").writeBytes(wav)

            val heard = GeminiSpeechToText(gemini).transcribe(wav, hints = emptyList())
            println("    תמלול בחזרה: $heard")
            assertFalse(heard.isNullOrBlank())
        }
    }

    /** "מה?" עם ההוראה נמשך כ-8 שניות; בלעדיה — פחות משנייה. PUCK רץ על 3.8, ו-CHARON_PRO על 2.5. */
    @Test
    fun `the delivery is not spoken`() = runBlocking {
        val out = File(System.getenv("LIVE_SPEECH_CHECK") ?: return@runBlocking).apply { mkdirs() }
        val gemini = GeminiApi(Env.get("GOOGLE_API_KEY")!!)
        val delivery = "dry and deadpan, thinking out loud"

        listOf(
            SpeechVoice.PUCK to "מה?",
            SpeechVoice.PUCK to "מה אתה רוצה??",
            SpeechVoice.PUCK to "טוב, לא משנה.",
            SpeechVoice.CHARON_PRO to "מה?",
        ).forEachIndexed { i, (voice, text) ->
            val wav = GeminiTextToSpeech(gemini).synthesize(text, SpeechStyle(voice, delivery))
            File(out, "short-${i + 1}-$voice.wav").writeBytes(wav)
            val (samples, rate) = pcmSamples(wav)
            val seconds = samples.size.toDouble() / rate
            val heard = GeminiSpeechToText(gemini).transcribe(wav, hints = emptyList())
            println("=== $voice · $text · $seconds שניות · נשמע: $heard")

            assertTrue(seconds < 4, "$text ($voice): $seconds שניות — נאמר יותר מהמשפט")
            assertFalse(Regex("[A-Za-z]{3,}").containsMatchIn(heard.orEmpty()), "$text ($voice): $heard")
        }
    }
}

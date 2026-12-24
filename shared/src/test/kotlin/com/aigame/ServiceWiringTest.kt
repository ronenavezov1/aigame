package com.aigame

import com.aiagent.lib.llm.ModelTier
import com.aigame.objects.HOST_NAME
import com.aigame.objects.WakeSchedule
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.NoTextToSpeech
import com.aigame.speech.NoWakeWordDetector
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/** מה ServiceWiring בונה מכל מפת הגדרות — במחשב מה-.env, באנדרואיד מה-BuildConfig. */
class ServiceWiringTest {

    private val nothing: (String) -> String? = { null }

    @Test
    fun `no keys - no brain, no ears, no voice`() {
        val services = ServiceWiring.build(nothing, createTempDirectory("wiring"), NoSpeakerRecognizer, NoWakeWordDetector)

        assertFalse(services.isBrainConfigured)
        assertFalse(services.stt.isConfigured)
        assertSame(NoTextToSpeech, services.tts)
    }

    @Test
    fun `an Anthropic key - Claude only, no Gemini, and no home model without an address`() {
        val settings = mapOf("ANTHROPIC_API_KEY" to "test-anthropic", "GOOGLE_API_KEY" to "test-google")

        val llms = ServiceWiring.buildLlms(settings::get)

        assertNotNull(llms.claude)
        assertNull(llms.gemini)
        assertNull(llms.local)
    }

    @Test
    fun `a home model - by its address and name, with or without Claude`() {
        val settings = mapOf("LOCAL_LLM_URL" to "http://192.168.0.10:11434", "LOCAL_LLM_MODEL" to "gemma4:12b")

        val llms = ServiceWiring.buildLlms(settings::get)

        assertEquals("gemma4:12b", llms.local?.modelNameFor(ModelTier.FAST))
        assertNull(llms.claude)
    }

    @Test
    fun `an address without a model name - no home model`() {
        assertNull(ServiceWiring.buildLlms(mapOf("LOCAL_LLM_URL" to "http://192.168.0.10:11434")::get).local)
    }

    /** הכתובת נכתבת ביד, ומתחלפת: מספיק IP ופורט. */
    @Test
    fun `an address without http gets it`() {
        assertEquals("http://192.168.0.10:11434", ServiceWiring.serverUrl("192.168.0.10:11434"))
        assertEquals("http://192.168.0.10:11434", ServiceWiring.serverUrl(" http://192.168.0.10:11434 "))
        assertEquals("https://llm.example.com", ServiceWiring.serverUrl("https://llm.example.com"))
    }

    @Test
    fun `wake schedule - 5 to 10 minutes by default, max never below min`() {
        assertEquals(WakeSchedule(5 * 60_000, 10 * 60_000), ServiceWiring.wakeSchedule(nothing))

        val upsideDown = mapOf("WAKE_MIN_MINUTES" to "7", "WAKE_MAX_MINUTES" to "3")
        assertEquals(WakeSchedule(7 * 60_000, 7 * 60_000), ServiceWiring.wakeSchedule(upsideDown::get))
    }

    /** הגלאי של השם תלוי בפלטפורמה: אפליקציה בלי מודל מעבירה NoWakeWordDetector — ואף אחד לא מקשיב לשם. */
    @Test
    fun `without a detector - nothing listens for his name`() {
        val services = ServiceWiring.build(nothing, createTempDirectory("wiring"), NoSpeakerRecognizer, NoWakeWordDetector)

        assertSame(NoWakeWordDetector, services.wakeWord)
        assertFalse(services.wakeWord.isConfigured)
        assertFalse(services.wakeWord.hears(ByteArray(1_600) { 7 }))
    }

    /** מה שהאפליקציה בנתה — הוא שמגיע ל-AppRepository: בלי ברירת מחדל בדרך, ובלי להחליף אותו. */
    @Test
    fun `the detector the app built is the one the services carry`() {
        val detector = FakeWakeWord()

        val services = ServiceWiring.build(nothing, createTempDirectory("wiring"), NoSpeakerRecognizer, detector)

        assertSame(detector, services.wakeWord)
    }

    @Test
    fun `the host's name is fixed - ג'ימיקלוד`() {
        val services = ServiceWiring.build(nothing, createTempDirectory("wiring"), NoSpeakerRecognizer, NoWakeWordDetector)

        assertEquals("ג'ימיקלוד", HOST_NAME)
        assertEquals(HOST_NAME, services.hostName)
    }
}

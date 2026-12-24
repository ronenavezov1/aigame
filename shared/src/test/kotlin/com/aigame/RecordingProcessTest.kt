package com.aigame

import com.aigame.objects.HostEvent
import com.aigame.objects.Player
import com.aigame.process.RecordingProcess
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.MicrophoneRepository
import com.aigame.repository.SpeechToTextRepository
import com.aigame.repository.VoiceprintRepository
import com.aigame.speech.NoSpeechToText
import com.aigame.speech.SpeechToText
import com.aigame.state.AppStateManager
import com.aigame.storage.DataFiles
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ההקלטה — של הכפתור, או של ההקשבה לתשובה: מי אמר (טביעת קול) ומה (טקסט) — ולמארח. */
class RecordingProcessTest {

    private val files = InMemoryDataFiles()
    private val appStateManager = AppStateManager()
    private val memory = MemoryRepository(appStateManager, InMemoryMemoryStore())
    private val mic = FakeMicrophone()
    private val voices = VoiceprintRepository(appStateManager, FakeRecognizer(mapOf(1.toByte() to floatArrayOf(1f, 0f))))

    // אחד — לבדיקה ולתהליך: הבדיקה פותחת את הקריאה, והתהליך שולח אליה את התשובה.
    private val host = HostRepository(appStateManager)

    /** מה המארח שמע. */
    private fun TestScope.events(): List<HostEvent> {
        val events = mutableListOf<HostEvent>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { appStateManager.events.hostEvents.collect { events += it } }
        return events
    }

    /** המיקרופון, והתהליך שמעבד את ההקלטות שלו — כבר רץ. */
    private fun TestScope.microphone(stt: SpeechToText = NoSpeechToText, files: DataFiles = this@RecordingProcessTest.files): MicrophoneRepository {
        val microphone = MicrophoneRepository(appStateManager, files, mic)
        RecordingProcess(backgroundScope, appStateManager, host, memory, microphone, SpeechToTextRepository(appStateManager, stt, hostName = "בדיקון"), voices).start()
        return microphone
    }

    @Test
    fun `without speech recognition - the recording is kept and the host hears he misheard`() = runTest {
        val events = events()
        val microphone = microphone()

        microphone.startListening()
        assertTrue(appStateManager.microphoneState.value.isListening)

        mic.next = { byteArrayOf(1, 2, 3) }; microphone.stopListening(keep = true)
        runCurrent() // לא advanceUntilIdle: הוא לא מריץ עבודה ב-backgroundScope

        assertFalse(appStateManager.microphoneState.value.isListening)
        assertEquals(listOf<HostEvent>(HostEvent.Misheard), events)
        assertTrue(files.exists("last-recording.wav")) // ההקלטה האחרונה נשמרה
    }

    @Test
    fun `the host hears what was said - and who the voiceprint thinks said it`() = runTest {
        appStateManager.updateHostMemory { it.copy(players = mapOf("רוני" to Player("רוני", voiceprint = listOf(1f, 0f)))) }
        val events = events()
        val microphone = microphone(stt = object : SpeechToText {
            override val isConfigured = true
            override suspend fun transcribe(wav: ByteArray, hints: List<String>) = "עוד בירה"
        })

        microphone.startListening()
        mic.next = { recording(1, seconds = 1) }; microphone.stopListening(keep = true)
        runCurrent()

        val heard = events.single() as HostEvent.Heard
        assertEquals("עוד בירה", heard.text)
        assertEquals("רוני", heard.speaker?.name)
    }

    @Test
    fun `during setup the recording becomes a voiceprint - the host hears nothing`() = runTest {
        memory.addPlayer(Player("רוני"))
        val events = events()
        val microphone = microphone()
        voices.startEnrollment("רוני")

        microphone.startListening()
        mic.next = { recording(1) }; microphone.stopListening(keep = true)
        runCurrent()

        assertTrue(events.isEmpty())
        assertEquals(listOf(1f, 0f), appStateManager.hostMemoryState.value.player("רוני")?.voiceprint) // נשמר על השחקן
    }

    @Test
    fun `a saturated recording - the screen warns until a clean one comes`() = runTest {
        val microphone = microphone()

        microphone.startListening()
        mic.next = { voiceLike(150.0, volume = 4.0) }; microphone.stopListening(keep = true)
        runCurrent()
        assertTrue(appStateManager.environmentState.value.isMicrophoneTooLoud)

        microphone.startListening()
        mic.next = { voiceLike(150.0) }; microphone.stopListening(keep = true)
        runCurrent()
        assertFalse(appStateManager.environmentState.value.isMicrophoneTooLoud)
    }

    @Test
    fun `after a recording is handled - the button is free again`() = runTest {
        val microphone = microphone()

        microphone.startListening()
        mic.next = { byteArrayOf(1, 2, 3) }; microphone.stopListening(keep = true)
        runCurrent()

        assertFalse(appStateManager.microphoneState.value.isUnderstanding)
    }

    @Test
    fun `a recording that fails does not lock the button`() = runTest {
        // שמירת ההקלטה נכשלת, כל פעם — כמו דיסק מלא.
        val microphone = microphone(files = InMemoryDataFiles(failWrites = true))

        // השנייה מוכיחה שהתהליך עדיין חי: אם הוא מת, אף אחד לא משחרר את הכפתור.
        repeat(2) {
            microphone.startListening()
            mic.next = { byteArrayOf(1, 2, 3) }; microphone.stopListening(keep = true)
            runCurrent()
            assertFalse(appStateManager.microphoneState.value.isUnderstanding, "הקלטה ${it + 1}")
        }
    }

    @Test
    fun `two recordings back to back - both are handled`() = runTest {
        val events = events()
        val microphone = microphone()

        // בלי runCurrent ביניהן: השנייה מגיעה כשהראשונה עוד מחכה בתור.
        microphone.startListening()
        mic.next = { byteArrayOf(1, 2, 3) }; microphone.stopListening(keep = true)
        microphone.startListening()
        mic.next = { byteArrayOf(4, 5, 6) }; microphone.stopListening(keep = true)
        runCurrent()

        assertEquals(listOf<HostEvent>(HostEvent.Misheard, HostEvent.Misheard), events)
    }

    @Test
    fun `an answer recording reaches the host as the answer - never as enrollment`() = runTest {
        memory.addPlayer(Player("דנה"))
        val events = events()
        val microphone = microphone(stt = object : SpeechToText {
            override val isConfigured = true
            override suspend fun transcribe(wav: ByteArray, hints: List<String>) = "משימה"
        })
        host.called(1); host.listenForAnswer(1)
        voices.startEnrollment("דנה")

        microphone.startAnswer()
        mic.next = { recording(1) }; microphone.endAnswer(keep = true)
        runCurrent()

        assertEquals("משימה", assertIs<HostEvent.Heard>(events.last()).text)
        assertNull(assertNotNull(appStateManager.hostMemoryState.value.player("דנה")).voiceprint) // לא נשמרה טביעה
        assertEquals("דנה", appStateManager.voiceprintState.value.enrolling) // והאיתחול עוד מחכה להקלטה שלה
    }

    @Test
    fun `an answer nobody understood - nobody answered`() = runTest {
        val events = events()
        val microphone = microphone()
        host.called(1); host.listenForAnswer(1)

        microphone.startAnswer()
        mic.next = { byteArrayOf(1, 2, 3) }; microphone.endAnswer(keep = true)
        runCurrent()

        assertEquals(listOf(HostEvent.Called(1), HostEvent.NobodyAnswered(1)), events)
        assertFalse(appStateManager.microphoneState.value.isUnderstanding)
    }

    @Test
    fun `a button recording and an answer recording - one after the other, in order`() = runTest {
        val started = mutableListOf<String>() // מה התחיל להיות מתומלל, לפי הסדר
        val release = Channel<Unit>(Channel.UNLIMITED) // כל Unit — תמלול אחד נגמר
        val events = events()
        val microphone = microphone(stt = object : SpeechToText {
            override val isConfigured = true
            override suspend fun transcribe(wav: ByteArray, hints: List<String>): String {
                val text = if (wav.first() == 1.toByte()) "מהכפתור" else "מההקשבה"
                started += text
                release.receive()
                return text
            }
        })
        host.called(1); host.listenForAnswer(1)

        // בלי runCurrent ביניהן, ומיד אחרי start(): שתיהן מחכות כשהתהליך עוד לא רץ אפילו פעם אחת.
        microphone.startListening()
        mic.next = { byteArrayOf(1, 2, 3) }; microphone.stopListening(keep = true)
        microphone.startAnswer()
        mic.next = { byteArrayOf(2, 3, 4) }; microphone.endAnswer(keep = true)
        runCurrent()
        assertEquals(listOf("מהכפתור"), started) // השנייה מחכה שהראשונה תיגמר

        release.trySend(Unit); runCurrent()
        assertEquals(listOf("מהכפתור", "מההקשבה"), started)

        release.trySend(Unit); runCurrent()
        assertEquals(listOf("מהכפתור", "מההקשבה"), events.filterIsInstance<HostEvent.Heard>().map { it.text })
    }
}

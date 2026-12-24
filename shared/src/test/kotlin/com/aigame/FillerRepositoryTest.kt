package com.aigame

import com.aigame.objects.FillerExamples
import com.aigame.repository.FillerRepository
import com.aigame.speech.SpeechStyle
import com.aigame.speech.SpeechVoice
import com.aigame.speech.TextToSpeech
import com.aigame.storage.FolderDataFiles
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** משפטי ההמתנה: מה שכתוב ב-filler-examples.json, מוקלט פעם אחת ויוצא מיד. */
class FillerRepositoryTest {

    private val dir = Files.createTempDirectory("fillers")

    /** "מקליט" את הטקסט עצמו, וזוכר מה ביקשו ממנו. */
    private class RecordingTts : TextToSpeech {
        val asked = mutableListOf<Pair<String, SpeechStyle>>()
        override suspend fun synthesize(text: String, style: SpeechStyle): ByteArray {
            asked += text to style
            return text.toByteArray()
        }
    }

    @Test
    fun `the lines and the voice come from the examples`() = runTest {
        val tts = RecordingTts()
        val fillers = FillerRepository(
            tts, FolderDataFiles(dir),
            FillerExamples(thinking = listOf("רגע."), misheard = listOf("מה?"), voice = "FENRIR", delivery = "dry"),
        )

        fillers.prepare()

        assertEquals(listOf("רגע." to SpeechStyle(SpeechVoice.FENRIR, "dry"), "מה?" to SpeechStyle(SpeechVoice.FENRIR, "dry")), tts.asked)
        assertEquals("רגע.", fillers.pick()?.text)
        assertEquals("מה?", fillers.misheard()?.text)
    }

    /** מי שעורך את הקובץ לא ישמע את ההקלטה הישנה מתחת לכתובית החדשה. */
    @Test
    fun `a line that changed is recorded again, not played with the old audio`() = runTest {
        FillerRepository(RecordingTts(), FolderDataFiles(dir), FillerExamples(thinking = listOf("ישן"))).prepare()
        val tts = RecordingTts()
        val fillers = FillerRepository(tts, FolderDataFiles(dir), FillerExamples(thinking = listOf("חדש")))

        fillers.prepare()

        assertEquals(listOf("חדש"), tts.asked.map { it.first })
        assertEquals("חדש", fillers.pick()?.audio?.decodeToString())
    }

    @Test
    fun `a line already recorded is not recorded again`() = runTest {
        val examples = FillerExamples(thinking = listOf("רגע."))
        FillerRepository(RecordingTts(), FolderDataFiles(dir), examples).prepare()
        val tts = RecordingTts()

        FillerRepository(tts, FolderDataFiles(dir), examples).prepare()

        assertEquals(emptyList(), tts.asked)
    }

    /** ההקלטות עד 19.12.2026: ההוראה באנגלית נאמרה בקול לפני המשפט. מוקלטות מחדש, ולא מתנגנות. */
    @Test
    fun `a recording from before the spoken-instructions fix is recorded again`() = runTest {
        val files = FolderDataFiles(dir)
        files.write("fillers/called-awake-8a8dce69afd51df4.wav", "Director's notes… מה?".toByteArray())
        val tts = RecordingTts()
        val fillers = FillerRepository(tts, files, FillerExamples(calledAwake = listOf("מה?"), delivery = "dry and deadpan, thinking out loud"))

        assertNull(fillers.whenCalled(awake = true).audio)
        fillers.prepare()

        assertEquals(listOf("מה?"), tts.asked.map { it.first })
        assertEquals("מה?", fillers.whenCalled(awake = true).audio?.decodeToString())
    }

    @Test
    fun `a voice it does not know - the default voice`() = runTest {
        val tts = RecordingTts()

        FillerRepository(tts, FolderDataFiles(dir), FillerExamples(thinking = listOf("רגע."), voice = "בס עמוק")).prepare()

        assertEquals(SpeechVoice.PUCK, tts.asked.single().second.voice)
    }

    /** קוראים לו כבר בהתחלה — "מה אתה רוצה??" לא מחכה בתור אחרי כל משפטי ההמתנה. */
    @Test
    fun `the call lines are recorded first`() = runTest {
        val tts = RecordingTts()
        val fillers = FillerRepository(
            tts, FolderDataFiles(dir),
            FillerExamples(thinking = listOf("רגע."), called = listOf("מה אתה רוצה??"), nobodyAnswered = listOf("טוב, לא משנה.")),
        )

        fillers.prepare()

        assertEquals(listOf("מה אתה רוצה??", "טוב, לא משנה.", "רגע."), tts.asked.map { it.first })
    }

    /** עוד לא הוקלט — המשפט מהקבוצה יוצא בהקראה רגילה: לאט יותר, אבל הוא עונה. */
    @Test
    fun `a call line not recorded yet comes without audio`() {
        val fillers = FillerRepository(
            RecordingTts(), FolderDataFiles(dir),
            FillerExamples(called = listOf("מה אתה רוצה??"), calledAwake = listOf("נו?")),
        )

        val line = fillers.whenCalled(awake = false)

        assertEquals("מה אתה רוצה??", line.text)
        assertNull(line.audio)
        // המשפט מהקבוצה, לא המשפט הקבוע ("מה?").
        assertEquals("נו?", fillers.whenCalled(awake = true).text)
    }

    @Test
    fun `an empty group - the fixed line`() {
        val fillers = FillerRepository(RecordingTts(), FolderDataFiles(dir), FillerExamples())

        assertEquals("מה?", fillers.whenCalled(awake = true).text)
        assertEquals("מה אתה רוצה??", fillers.whenCalled(awake = false).text)
        assertEquals("טוב, לא משנה.", fillers.nobodyAnswered().text)
        assertNull(fillers.nobodyAnswered().audio)
    }

    @Test
    fun `a recorded call line comes with its audio`() = runTest {
        val fillers = FillerRepository(
            RecordingTts(), FolderDataFiles(dir),
            FillerExamples(called = listOf("מה אתה רוצה??"), calledAwake = listOf("מה?"), nobodyAnswered = listOf("טוב, לא משנה.")),
        )

        fillers.prepare()

        assertEquals("מה אתה רוצה??", fillers.whenCalled(awake = false).audio?.decodeToString())
        assertEquals("מה?", fillers.whenCalled(awake = true).audio?.decodeToString())
        assertEquals("טוב, לא משנה.", fillers.nobodyAnswered().audio?.decodeToString())
    }
}

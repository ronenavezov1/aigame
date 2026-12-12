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

    @Test
    fun `a voice it does not know - the default voice`() = runTest {
        val tts = RecordingTts()

        FillerRepository(tts, FolderDataFiles(dir), FillerExamples(thinking = listOf("רגע."), voice = "בס עמוק")).prepare()

        assertEquals(SpeechVoice.PUCK, tts.asked.single().second.voice)
    }
}

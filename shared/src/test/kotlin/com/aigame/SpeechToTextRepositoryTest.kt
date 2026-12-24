package com.aigame

import com.aigame.objects.Player
import com.aigame.repository.SpeechToTextRepository
import com.aigame.speech.SpeechToText
import com.aigame.state.AppStateManager
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** מה זיהוי הדיבור מקבל כרמזים: השמות שהכי קשה לו לשמוע נכון. */
class SpeechToTextRepositoryTest {

    /** גם מי שמסומן שלא פה: "היי, אני אורן, הגעתי" נאמר בדיוק אז. */
    @Test
    fun `hints - all the players, and the host's own name`() = runTest {
        val appStateManager = AppStateManager()
        appStateManager.updateHostMemory {
            it.copy(players = mapOf("רוני" to Player("רוני"), "אורן" to Player("אורן", present = false)))
        }
        val heardHints = mutableListOf<String>()
        val stt = object : SpeechToText {
            override val isConfigured = true
            override suspend fun transcribe(wav: ByteArray, hints: List<String>): String {
                heardHints += hints
                return "היי"
            }
        }

        SpeechToTextRepository(appStateManager, stt, hostName = "בדיקון").transcribe(byteArrayOf(1))

        assertEquals(listOf("רוני", "אורן", "בדיקון"), heardHints)
    }
}

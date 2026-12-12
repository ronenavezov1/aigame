package com.aigame

import com.aiagent.lib.llm.LlmResponse
import com.aiagent.lib.llm.LlmSendException
import com.aigame.process.HomeModelProcess
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** בהפעלה: המודל הביתי עונה? ה-IP שלו משתנה, אז צריך לדעת מיד ולא באמצע המסיבה. */
class HomeModelProcessTest {

    private val answering = ScriptedLlm { LlmResponse(textReply = "כן") }
    private val off = ScriptedLlm { throw LlmSendException("home", "fake", "fake", "Failed to connect") }

    @Test
    fun `on start the home model is asked once`() = runTest {
        HomeModelProcess(backgroundScope, answering).start()
        runCurrent()

        assertEquals(1, answering.seen.size)
    }

    @Test
    fun `it answers, or it does not - and a computer that is off is not a crash`() = runTest {
        assertTrue(HomeModelProcess(backgroundScope, answering).answers())
        assertFalse(HomeModelProcess(backgroundScope, off).answers())
    }

    @Test
    fun `no home model - nothing to ask`() = runTest {
        assertFalse(HomeModelProcess(backgroundScope, null).answers())
    }
}

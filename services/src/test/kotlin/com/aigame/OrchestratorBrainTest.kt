package com.aigame

import com.aiagent.lib.agent.AgentCapability
import com.aiagent.lib.agent.AgentHistory
import com.aiagent.lib.llm.LlmClient
import com.aiagent.lib.llm.LlmResponse
import com.aiagent.lib.llm.LlmSendException
import com.aiagent.lib.llm.ModelTier
import com.aigame.brain.BrainError
import com.aigame.brain.BrainException
import com.aigame.brain.HostInput
import com.aigame.objects.HostExamples
import com.aigame.orchestrator.Llms
import com.aigame.orchestrator.OrchestratorBrain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** המוח האמיתי: החריגות של הספרייה הופכות ל-BrainError — וביטול נשאר ביטול. */
class OrchestratorBrainTest {

    private val hello = HostInput.Heard("היי")

    @Test
    fun `a send failure becomes Failed with its message`() = runTest {
        val llm = ScriptedLlm { throw LlmSendException("host", "fake", "fake", "boom") }
        val brain = OrchestratorBrain(Llms(claude = llm), HostExamples())

        val e = assertFailsWith<BrainException> { brain.think(hello, FakeContext(Llms(claude = llm))) }

        assertEquals(BrainError.Failed("boom"), e.error)
    }

    @Test
    fun `cancellation is not turned into a brain error`() = runTest {
        val hanging = object : LlmClient {
            override val providerName = "hanging"
            override fun modelNameFor(tier: ModelTier) = "hanging"
            override suspend fun sendMessage(
                agentId: String,
                systemPrompt: String,
                history: List<AgentHistory>,
                availableCapabilities: List<AgentCapability>,
                tier: ModelTier,
            ): LlmResponse = awaitCancellation()
        }
        val brain = OrchestratorBrain(Llms(claude = hanging), HostExamples())
        var thrown: Throwable? = null

        val turn = launch {
            try {
                brain.think(hello, FakeContext(Llms(claude = hanging)))
            } catch (t: Throwable) {
                thrown = t
                throw t
            }
        }
        runCurrent()
        turn.cancel()
        turn.join()

        assertTrue(thrown is CancellationException, "נזרק: $thrown")
    }
}

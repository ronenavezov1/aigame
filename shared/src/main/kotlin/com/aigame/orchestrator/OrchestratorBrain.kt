package com.aigame.orchestrator

import com.aiagent.lib.llm.LlmNonFatalException
import com.aiagent.lib.llm.LlmSendException
import com.aigame.brain.AgentMemory
import com.aigame.brain.Brain
import com.aigame.brain.BrainError
import com.aigame.brain.BrainException
import com.aigame.brain.HostInput
import com.aigame.brain.HostOutput
import com.aigame.objects.HostExamples
import kotlinx.coroutines.TimeoutCancellationException
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("OrchestratorBrain")

// ============================================================
//  המוח האמיתי: HostOrchestrator מעל ה-LLM-ים של הספרייה.
//
//  הזיכרון מגיע מהמארח (AgentMemory), ה-LLM-ים והדוגמאות — מכאן.
//  החריגות של הספרייה הופכות ל-BrainError, כך שהקוד המשותף לא
//  מכיר אותן. ביטול — עובר הלאה כמו שהוא.
// ============================================================

class OrchestratorBrain(
    private val llms: Llms,
    private val examples: HostExamples,
) : Brain {

    /** המארח רץ על Claude — בלעדיו אין מוח. */
    override val isConfigured: Boolean get() = llms.claude != null

    override suspend fun think(input: HostInput, memory: AgentMemory): HostOutput =
        failingAsBrainErrors { HostOrchestrator(contextOf(memory)).run(input) }

    override suspend fun profile(name: String, memory: AgentMemory) =
        failingAsBrainErrors { HostOrchestrator(contextOf(memory)).profile(name) }

    private fun contextOf(memory: AgentMemory): HostOrchestratorContext =
        object : HostOrchestratorContext, AgentMemory by memory {
            override val llms = this@OrchestratorBrain.llms
            override val examples = this@OrchestratorBrain.examples
        }

    private inline fun <T> failingAsBrainErrors(block: () -> T): T = try {
        block()
    } catch (e: TimeoutCancellationException) {
        // ה-timeout של הסוכן עצמו — לא ביטול של מי שקרא לנו.
        throw BrainException(BrainError.Slow)
    } catch (e: LlmNonFatalException) {
        log.warn("סירוב: {}", e.errorMessage)
        throw BrainException(BrainError.Refused)
    } catch (e: LlmSendException) {
        throw BrainException(BrainError.Failed(e.errorMessage))
    }
}

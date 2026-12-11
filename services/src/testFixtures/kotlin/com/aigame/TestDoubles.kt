package com.aigame

import com.aiagent.lib.agent.AgentCapability
import com.aiagent.lib.agent.AgentHistory
import com.aiagent.lib.llm.LlmClient
import com.aiagent.lib.llm.LlmResponse
import com.aiagent.lib.llm.ModelTier
import com.aigame.objects.Ability
import com.aigame.objects.HostExamples
import com.aigame.objects.Player
import com.aigame.objects.Task
import com.aigame.orchestrator.HostOrchestratorContext
import com.aigame.orchestrator.Llms
import com.aigame.state.HostMemoryState

// ============================================================
//  כפילים לבדיקות של הסוכן — גם ל-services וגם ל-desktopApp
//  (testFixtures): מודל לפי תסריט, ו-context בלי קבצים ובלי state.
// ============================================================

/** מודל מזויף: עונה לפי תסריט, וזוכר מה קיבל. */
class ScriptedLlm(private val script: (List<AgentHistory>) -> LlmResponse) : LlmClient {
    val seen = mutableListOf<List<AgentHistory>>()
    val systemPrompts = mutableListOf<String>()
    override val providerName = "fake"
    override fun modelNameFor(tier: ModelTier) = "fake"
    override suspend fun sendMessage(
        agentId: String,
        systemPrompt: String,
        history: List<AgentHistory>,
        availableCapabilities: List<AgentCapability>,
        tier: ModelTier,
    ): LlmResponse {
        seen += history
        systemPrompts += systemPrompt
        return script(history)
    }
}

/** context בלי קבצים ובלי state: מה שהסוכן רושם נשאר כאן, כדי לבדוק אותו. */
class FakeContext(
    override val llms: Llms,
    override var memory: HostMemoryState = HostMemoryState(),
    override val examples: HostExamples = HostExamples(),
) : HostOrchestratorContext {
    override fun addPlayer(player: Player) {
        memory = memory.copy(players = memory.players + (player.name to player))
    }

    override fun grantAbility(player: String, ability: Ability) {
        memory = memory.copy(players = memory.players.mapValues { (name, p) ->
            if (name == player) p.copy(abilities = p.abilities + ability.hebrew) else p
        })
    }

    override fun useAbility(player: String, ability: Ability): Boolean {
        val has = memory.players[player]?.abilities?.contains(ability.hebrew) == true
        if (has) memory = memory.copy(players = memory.players.mapValues { (name, p) ->
            if (name == player) p.copy(abilities = p.abilities - ability.hebrew) else p
        })
        return has
    }

    override fun addTask(task: Task) {
        memory = memory.copy(players = memory.players.mapValues { (name, player) ->
            if (name in task.players) player.copy(tasks = player.tasks + task.text) else player
        })
    }
}

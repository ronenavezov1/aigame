package com.aigame

import com.aigame.brain.AgentMemory
import com.aigame.brain.Brain
import com.aigame.brain.BrainError
import com.aigame.brain.BrainException
import com.aigame.brain.HostInput
import com.aigame.brain.HostOutput
import com.aigame.objects.Ability
import com.aigame.objects.Player
import com.aigame.objects.Task
import com.aigame.repository.AgentRepository
import com.aigame.state.AppStateManager
import com.aigame.state.HostMemoryState
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** המוח מאחורי interface: AgentRepository תמיד מחזיר משהו להגיד, ומראה על המסך כשהמוח נתקע. */
class AgentRepositoryTest {

    private val appStateManager = AppStateManager()
    private val hello = HostInput.Heard("היי")

    /** זיכרון ריק — המוח המזויף לא נוגע בו. */
    private val memory = object : AgentMemory {
        override val memory = HostMemoryState()
        override fun addPlayer(player: Player) = Unit
        override fun addTask(task: Task) = Unit
        override fun grantAbility(player: String, ability: Ability) = Unit
        override fun useAbility(player: String, ability: Ability) = false
    }

    /** מוח שעונה מה ש-[answer] אומר — או זורק. */
    private class FakeBrain(override val isConfigured: Boolean = true, private val answer: () -> HostOutput) : Brain {
        var calls = 0
        override suspend fun think(input: HostInput, memory: AgentMemory): HostOutput {
            calls++
            return answer()
        }

        override suspend fun profile(name: String, memory: AgentMemory) = Unit
    }

    private suspend fun say(brain: Brain) = AgentRepository(appStateManager, brain).think(hello, memory).speech

    @Test
    fun `no brain - says so, without calling it`() = runTest {
        val brain = FakeBrain(isConfigured = false) { error("לא אמור להיקרא") }

        assertTrue("אין לי מוח" in say(brain))
        assertEquals(0, brain.calls)
    }

    @Test
    fun `the brain failed - a fixed line, and the error on the screen`() = runTest {
        val spoken = say(FakeBrain { throw BrainException(BrainError.Failed("boom")) })

        assertTrue("המוח שלי נתקע" in spoken, spoken)
        assertEquals("boom", appStateManager.environmentState.value.brainError)
    }

    @Test
    fun `a slow or refused brain - its own line, no error on the screen`() = runTest {
        assertTrue("חשבתי יותר מדי" in say(FakeBrain { throw BrainException(BrainError.Slow) }))
        assertTrue("על זה אני מדלג" in say(FakeBrain { throw BrainException(BrainError.Refused) }))
        assertNull(appStateManager.environmentState.value.brainError)
    }

    @Test
    fun `success clears the old error`() = runTest {
        appStateManager.updateEnvironment { it.copy(brainError = "ישן") }

        assertEquals("שלום", say(FakeBrain { HostOutput("שלום") }))
        assertNull(appStateManager.environmentState.value.brainError)
    }
}

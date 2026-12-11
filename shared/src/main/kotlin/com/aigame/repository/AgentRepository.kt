package com.aigame.repository

import com.aigame.brain.AgentMemory
import com.aigame.brain.Brain
import com.aigame.brain.BrainError
import com.aigame.brain.BrainException
import com.aigame.brain.HostInput
import com.aigame.brain.HostOutput
import com.aigame.state.AppStateManager
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("AgentRepository")

// מה המארח אומר כשהוא לא יכול לחשוב. קבוע — אין מודל שיכתוב אותו.
private const val NO_BRAIN = "אין לי מוח עדיין. מישהו צריך לשים מפתח בקובץ .env."
private const val BROKEN_BRAIN = "רגע, המוח שלי נתקע. תנסו שוב עוד שנייה."
private const val SLOW_BRAIN = "חשבתי יותר מדי ושכחתי מה רציתי להגיד. עוד פעם?"
private const val REFUSED = "על זה אני מדלג. מישהו אחר?"

// המוח: שולח למוח (Brain) קלט וזיכרון, ותמיד מחזיר פלט. כשהמוח לא עונה, המארח
// עדיין אומר משהו — עדיף "המוח שלי נתקע" מאשר פרצוף קפוא.
//
// איזה מוח — לא עניינו: במשחק עצמו הוא HostOrchestrator מעל Claude, בבדיקות מזויף.
// את הזיכרון שהמוח רואה וכותב אליו (AgentMemory) נותן המארח.
class AgentRepository(
    private val stateManager: AppStateManager,
    private val brain: Brain,
) {

    /** יש מוח — בלעדיו המארח אומר משפט קבוע. */
    val isConfigured: Boolean get() = brain.isConfigured

    suspend fun think(input: HostInput, memory: AgentMemory): HostOutput {
        if (!isConfigured) return HostOutput(NO_BRAIN)

        return try {
            brain.think(input, memory)
                .also { stateManager.updateEnvironment { it.copy(brainError = null) } }
        } catch (e: BrainException) {
            when (val error = e.error) {
                BrainError.Slow -> {
                    log.warn("המארח לא סיים בזמן")
                    HostOutput(SLOW_BRAIN)
                }

                BrainError.Refused -> HostOutput(REFUSED) // הסיבה כבר ביומן — המוח רשם אותה

                is BrainError.Failed -> {
                    log.error("המארח נכשל: {}", error.message)
                    stateManager.updateEnvironment { it.copy(brainError = error.message) }
                    HostOutput(BROKEN_BRAIN)
                }
            }
        }
    }

    /** מנתח השחקנים: מעדכן רקע ואופי של מי שדיבר. רץ ברקע — כישלון רק נרשם ביומן. */
    suspend fun profile(name: String, memory: AgentMemory) {
        if (!isConfigured) return
        try {
            brain.profile(name, memory)
        } catch (e: BrainException) {
            log.warn("מנתח השחקנים לא הצליח ({}): {}", name, e.error)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("מנתח השחקנים נכשל ({}): {}", name, e.message)
        }
    }
}

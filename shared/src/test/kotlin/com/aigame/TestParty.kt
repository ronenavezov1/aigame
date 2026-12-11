package com.aigame

import com.aiagent.lib.llm.LlmClient
import com.aigame.objects.HostExamples
import com.aigame.orchestrator.Llms
import com.aigame.orchestrator.OrchestratorBrain
import com.aigame.process.HostProcess
import com.aigame.repository.AgentRepository
import com.aigame.repository.FillerRepository
import com.aigame.repository.HostRepository
import com.aigame.repository.MemoryRepository
import com.aigame.repository.VoiceRepository
import com.aigame.speech.NoTextToSpeech
import com.aigame.state.AppStateManager
import com.aigame.state.Expression
import com.aigame.state.HostMemoryState
import com.aigame.state.Phase
import com.aigame.storage.FolderDataFiles
import com.aigame.storage.MemoryStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import java.nio.file.Path
import kotlin.random.Random

/**
 * המארח עם אותו חיווט כמו ב-AppRepository ו-Main: מצב, זיכרון על הדיסק, המוח האמיתי מעל מודל מזויף,
 * ו-HostProcess שכבר רץ.
 * במקום מסך — מאזין שמקריא כל מה שהמארח אומר, ומדווח שסיים.
 *
 * הסקופ הוא לא backgroundScope: advanceUntilIdle לא מחכה לעבודה שרצה שם,
 * והתהליך הוא בדיוק עבודה כזו.
 */
class TestParty(
    test: TestScope,
    llm: LlmClient?,
    dir: Path,
    fillers: FillerRepository = FillerRepository(NoTextToSpeech, FolderDataFiles(dir)),
    random: Random = Random(7),
) {
    val scope = CoroutineScope(StandardTestDispatcher(test.testScheduler) + SupervisorJob())
    val appStateManager = AppStateManager()
    val host: HostRepository
    val process: HostProcess

    /** מה שה"מסך" הקריא: טקסט והבעה. */
    val spoken = mutableListOf<Pair<String, Expression>>()

    /** הזיכרון כרגע, ב-state. */
    val memory: HostMemoryState get() = appStateManager.hostMemoryState.value

    init {
        val memoryRepository = MemoryRepository(appStateManager, MemoryStorage(dir)).also { it.load() }
        val agent = AgentRepository(appStateManager, OrchestratorBrain(Llms(claude = llm), HostExamples()))
        appStateManager.updateEnvironment { it.copy(isBrainConfigured = agent.isConfigured) }
        val voice = VoiceRepository(NoTextToSpeech)
        host = HostRepository(appStateManager)
        process = HostProcess(scope, appStateManager, host, agent, memoryRepository, voice, fillers, random).also { it.start() }

        scope.launch {
            appStateManager.hostState.collect { state ->
                if (state.phase == Phase.SPEAKING) {
                    spoken += state.subtitle.orEmpty() to state.expression
                    host.speechFinished()
                }
            }
        }
    }

    fun close() = scope.cancel()
}

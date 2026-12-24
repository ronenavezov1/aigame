package com.aigame

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.aigame.process.HomeModelProcess
import com.aigame.process.HostProcess
import com.aigame.process.RecordingProcess
import com.aigame.process.RoomProcess
import com.aigame.process.WakeUpProcess
import com.aigame.process.WakeWordProcess
import com.aigame.repository.AppRepository
import com.aigame.state.AppStateManager
import com.aigame.view.PartyScreen
import com.aigame.devices.JavaSoundMicrophone
import com.aigame.devices.JavaSoundSpeaker
import com.aigame.viewmodel.EveningViewModel
import com.aigame.viewmodel.PartyViewModel
import com.aigame.viewmodel.PlayersViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("Main")

// ============================================================
//  נקודת הכניסה.
//
//  השכבות, מלמעלה למטה:
//
//    view/         צד המשתמש: המסך, ו-devices/ — מיקרופון ורמקול
//    viewmodel/    שלושה: הפרצוף, הערב, השחקנים — states למסך, ואירועים לרפוזיטורים
//    repository/   פסיביים: עושים משהו רק כשקוראים להם, ומעדכנים states
//    process/      חיים בלי מסך: start / stop, מאזינים ומגיבים. Main מפעיל אותם
//    state/        AppStateManager וה-States — מקור האמת היחיד
//    storage/      הזיכרון על הדיסק (data/) — מה שמחזיק את המסיבה בין הפעלות
//    orchestrator/ הסוכן (HostOrchestrator): קלט → פלט. רץ כמו בארגז חול —
//                  כל מה שיש לו מגיע ב-context: LLM-ים, זיכרון ויכולות
//    objects/      אובייקטי-תחום: שחקן, שורת שיחה, משימה, אירוע
//    speech/       קול ↔ טקסט (גוגל). שירות, לא סוכן
//
//  shared/ מחזיק את כל השכבות האלה חוץ מ-view/, ואת ServiceWiring שבונה את
//  השירותים. כאן: view/ (המסך למחשב — עותק שלו ב-androidApp), devices/
//  (מיקרופון ורמקול), Main, ו-AiWiring שמעביר ל-ServiceWiring את ה-.env.
//
//  הקובץ הזה בונה את מקור האמת, את AppRepository, את התהליכים, ואת הצד
//  של המשתמש: חלון, מיקרופון ורמקול. התהליכים מתחילים לפני שהחלון נפתח —
//  כדי שאף אירוע לא יישלח כשעוד אף אחד לא מאזין.
//
//  הכללים המלאים: CLAUDE.md.
// ============================================================

fun main() {
    val stateManager = AppStateManager()
    // השירותים של המחשב, מה-.env: מוח, שמיעה, קול, טביעת קול, הגלאי של השם, אחסון. AppRepository לא יודע מה הם.
    val services = AiWiring.build()
    // המיקרופון של המחשב. רק MicrophoneRepository נוגע בו — גם הכפתור וגם ההקשבה לחדר עוברים דרכו.
    val microphone = JavaSoundMicrophone()
    val app = AppRepository(
        stateManager, services.isBrainConfigured, services.stt, services.tts, services.recognizer, microphone,
        services.memoryStore, services.files, services.hostName, services.examples.fillers, services.wakeSchedule,
        services.wakeWord,
    )

    // התהליכים, לפי סדר ההפעלה: מי שמאזין לפני מי ששולח. SupervisorJob: תהליך
    // אחד שנופל לא מפיל את השאר.
    val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val schedule = app.defaultWake
    val processes = listOf(
        HostProcess(processScope, stateManager, app.host, app.memory, app.voice, app.fillers, services.llms, services.examples),
        RecordingProcess(processScope, stateManager, app.host, app.memory, app.microphone, app.speech, app.voiceprints),
        WakeUpProcess(processScope, stateManager, app.host, app.memory, schedule),
        // מאזין לקטעי החדר — לפני RoomProcess, שפותח את ההקשבה לחדר, ומשם הם באים.
        WakeWordProcess(processScope, stateManager, app.host, app.microphone, app.wakeWord),
        RoomProcess(processScope, stateManager, app.microphone, app.speech, app.room, app.memory, app.host, services.llms, app.hostName),
        HomeModelProcess(processScope, services.llms.local),
    )
    processes.forEach { it.start() }
    log.info(
        "{} מוכן. מתעורר לבד אחרי {}–{} דקות של שקט. {}", app.hostName, schedule.minMs / 60_000, schedule.maxMs / 60_000,
        if (app.wakeWord.isConfigured) "יש גלאי של השם — מקשיב לשם כשההקשבה לחדר רצה" else "אין גלאי של השם — לא מקשיב לשם",
    )

    // ה-ViewModels חיים כל זמן שהמשחק פתוח: הפרצוף, מסך הערב ומסך השחקנים.
    val viewModels = ViewModels(PartyViewModel(app), EveningViewModel(app), PlayersViewModel(app))
    val speaker = JavaSoundSpeaker()

    // גם סגירת חלון, גם Ctrl+C בטרמינל — שתיהן עוברות כאן. קודם התהליכים, אחר כך
    // ה-ViewModels, ובסוף הרפוזיטורים — app.close סוגר את הגלאי של השם אחרי stop של WakeWordProcess
    // (קטע שעוד באמצע — WakeWordRepository מחכה לו).
    // אין מה לשמור: כל שינוי בזיכרון כבר נכתב לקובץ, אז גם נפילת חשמל לא מאבדת כלום.
    Runtime.getRuntime().addShutdownHook(
        Thread({
            processes.reversed().forEach { it.stop() }
            viewModels.close()
            app.close()
        }, "stop-on-exit"),
    )

    application {
        val windowState = rememberWindowState(placement = WindowPlacement.Maximized)

        Window(onCloseRequest = ::exitApplication, state = windowState, title = app.hostName, icon = rememberVectorPainter(AppIcon)) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                PartyScreen(
                    party = viewModels.party,
                    evening = viewModels.evening,
                    players = viewModels.players,
                    speaker = speaker,
                    onToggleFullscreen = {
                        windowState.placement =
                            if (windowState.placement == WindowPlacement.Fullscreen) WindowPlacement.Maximized
                            else WindowPlacement.Fullscreen
                    },
                )
            }
        }
    }
}

/** שלושת ה-ViewModels של המסך, ביחד — נסגרים ביחד. */
private class ViewModels(val party: PartyViewModel, val evening: EveningViewModel, val players: PlayersViewModel) {
    fun close() {
        party.close()
        evening.close()
        players.close()
    }
}

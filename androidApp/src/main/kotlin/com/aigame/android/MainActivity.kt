package com.aigame.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets as ComposeInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import com.aigame.ServiceWiring
import com.aigame.devices.AndroidMicrophone
import com.aigame.devices.AndroidSpeaker
import com.aigame.process.AppProcess
import com.aigame.process.HomeModelProcess
import com.aigame.process.HostProcess
import com.aigame.process.RecordingProcess
import com.aigame.process.RoomProcess
import com.aigame.process.WakeUpProcess
import com.aigame.process.WakeWordProcess
import com.aigame.repository.AppRepository
import com.aigame.speech.AndroidSpeakerRecognizer
import com.aigame.speech.AndroidWakeWordDetector
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.NoWakeWordDetector
import com.aigame.speech.SpeakerRecognizer
import com.aigame.speech.WakeWordDetector
import com.aigame.state.AppStateManager
import com.aigame.view.LocalSystemBars
import com.aigame.view.PartyScreen
import com.aigame.viewmodel.EveningViewModel
import com.aigame.viewmodel.PartyViewModel
import com.aigame.viewmodel.PlayersViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("MainActivity")

// ============================================================
//  נקודת הכניסה בטאבלט — כמו Main במחשב.
//
//  בונה את מקור האמת, את השירותים (ServiceWiring, מההגדרות שב-BuildConfig),
//  את AppRepository ואת התהליכים, ומפעיל אותם לפני שהמסך עולה — כדי שאף
//  אירוע לא יישלח כשעוד אף אחד לא מאזין.
//
//  מסך מלא, מסתובב לפי הגדרות הסיבוב של אנדרואיד, והמסך לא נכבה באמצע ערב.
// ============================================================

class MainActivity : ComponentActivity() {

    // SupervisorJob: תהליך אחד שנופל לא מפיל את השאר.
    private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var app: AppRepository
    private lateinit var processes: List<AppProcess>
    private lateinit var party: PartyViewModel
    private lateinit var evening: EveningViewModel
    private lateinit var players: PlayersViewModel

    // נרשם כשה-Activity נוצרת — registerForActivityResult חייב לפני onStart.
    private val askForPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        answers.forEach { (permission, granted) -> log.info("{}: {}", permission.substringAfterLast('.'), if (granted) "אושרה" else "נדחתה") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val missing = neededPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) askForPermissions.launch(missing.toTypedArray())

        val stateManager = AppStateManager()
        val services = ServiceWiring.build(AndroidSettings.settings(), filesDir.toPath(), speakerRecognizer(), wakeWordDetector())
        // המיקרופון של הטאבלט. רק MicrophoneRepository נוגע בו — גם הכפתור וגם ההקשבה לחדר.
        app = AppRepository(
            stateManager, services.isBrainConfigured, services.stt, services.tts, services.recognizer, AndroidMicrophone(this),
            services.memoryStore, services.files, services.hostName, services.examples.fillers, services.wakeSchedule,
            services.wakeWord,
        )

        // לפי סדר ההפעלה: מי שמאזין לפני מי ששולח.
        processes = listOf(
            HostProcess(processScope, stateManager, app.host, app.memory, app.voice, app.fillers, services.llms, services.examples),
            RecordingProcess(processScope, stateManager, app.host, app.memory, app.microphone, app.speech, app.voiceprints),
            WakeUpProcess(processScope, stateManager, app.host, app.memory, app.defaultWake),
            // מאזין לקטעי החדר — לפני RoomProcess, שפותח את ההקשבה לחדר, ומשם הם באים.
            WakeWordProcess(processScope, stateManager, app.host, app.microphone, app.wakeWord),
            RoomProcess(processScope, stateManager, app.microphone, app.speech, app.room, app.memory, app.host, services.llms, app.hostName),
            HomeModelProcess(processScope, services.llms.local),
        )
        processes.forEach { it.start() }
        log.info(
            "{} מוכן. {}", app.hostName,
            if (app.wakeWord.isConfigured) "יש גלאי של השם — מקשיב לשם כשההקשבה לחדר רצה" else "אין גלאי של השם — לא מקשיב לשם",
        )

        party = PartyViewModel(app)
        evening = EveningViewModel(app)
        players = PlayersViewModel(app)
        val speaker = AndroidSpeaker()
        setContent {
            // הפסים מוסתרים (hideSystemBars), וחוזרים בהחלקה מעל התוכן — ואז הגובה שלהם לא מדווח.
            // לכן המסך מקבל את הגובה שהיה להם אילו היו גלויים, ועוד החור של המצלמה והמקלדת.
            @OptIn(ExperimentalLayoutApi::class)
            val bars = ComposeInsets.statusBarsIgnoringVisibility
                .union(ComposeInsets.navigationBarsIgnoringVisibility)
                .union(ComposeInsets.displayCutout)
                .union(ComposeInsets.ime)
            CompositionLocalProvider(LocalSystemBars provides bars) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    PartyScreen(
                        party = party,
                        evening = evening,
                        players = players,
                        speaker = speaker,
                        onToggleFullscreen = {}, // כבר במסך מלא
                    )
                }
            }
        }
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // למשל אחרי חלון ההרשאה — הפסים חוזרים, ומסתירים שוב.
        if (hasFocus) hideSystemBars()
    }

    /**
     * קודם התהליכים, אחר כך ה-ViewModels, ובסוף הרפוזיטורים — app.close סוגר את הגלאי של השם אחרי stop של
     * WakeWordProcess (קטע שעוד באמצע — WakeWordRepository מחכה לו). כל שינוי בזיכרון כבר נכתב לקובץ.
     */
    override fun onDestroy() {
        processes.reversed().forEach { it.stop() }
        party.close()
        evening.close()
        players.close()
        app.close()
        processScope.cancel()
        super.onDestroy()
    }

    /**
     * מיקרופון — סירוב = כמו מחשב בלי מיקרופון: שורה בהודעה, והקלדה במסך הערב.
     * הרשת הביתית — רק אם יש מודל ביתי, ורק מאנדרואיד 17 (37), שם היא חסומה בלי אישור.
     */
    private fun neededPermissions(): List<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (BuildConfig.LOCAL_LLM_URL.isNotBlank() && Build.VERSION.SDK_INT >= 37) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    /** הפס העליון והתחתון נעלמים. החלקה מהקצה מחזירה אותם לרגע. */
    private fun hideSystemBars() {
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** יש מודל באפליקציה והספרייה נטענת — טביעת קול. אחרת בלעדיה, והמסיבה ממשיכה. */
    private fun speakerRecognizer(): SpeakerRecognizer {
        val model = BuildConfig.VOICEPRINT_MODEL
        if (assets.list("")?.contains(model) != true) {
            log.warn("אין מודל טביעת קול באפליקציה ({}) — כל מי שמדבר הוא user", model)
            return NoSpeakerRecognizer
        }
        return try {
            AndroidSpeakerRecognizer(assets, model)
        } catch (e: UnsatisfiedLinkError) {
            log.error("הספרייה של טביעת הקול לא נטענה: {}", e.message)
            NoSpeakerRecognizer
        } catch (e: Exception) {
            log.error("טביעת הקול לא עלתה: {}", e.message)
            NoSpeakerRecognizer
        }
    }

    /**
     * יש באפליקציה את כל הקבצים של המודל של השם והספרייה נטענת — הגלאי של השם. אחרת בלעדיו, והמסיבה ממשיכה.
     * בודקים את הקבצים לפני sherpa: asset חסר מפיל שם את כל האפליקציה, בלי חריגה.
     */
    private fun wakeWordDetector(): WakeWordDetector {
        val dir = BuildConfig.WAKE_WORD_MODEL
        val present = assets.list(dir).orEmpty().toSet()
        if (present.isEmpty()) {
            log.warn("אין מודל של השם באפליקציה ({}) — לא מקשיבים לשם", dir)
            return NoWakeWordDetector
        }
        val missing = AndroidWakeWordDetector.ASSETS.filterNot { it in present }
        if (missing.isNotEmpty()) {
            log.warn("חסרים קבצים במודל של השם באפליקציה ({}): {} — לא מקשיבים לשם", dir, missing.joinToString())
            return NoWakeWordDetector
        }
        return try {
            AndroidWakeWordDetector(assets, dir)
        } catch (e: UnsatisfiedLinkError) {
            log.error("הספרייה של הגלאי של השם לא נטענה: {}", e.message)
            NoWakeWordDetector
        } catch (e: Exception) {
            log.error("הגלאי של השם לא עלה: {}", e.message)
            NoWakeWordDetector
        }
    }
}

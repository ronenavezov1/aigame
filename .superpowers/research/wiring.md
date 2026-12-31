# החיווט של האפליקציות היום — איפה נכנסים הגלאי של השם ו-`WakeWordProcess`

מחקר בלבד. שום קובץ בפרויקט לא שונה. מספרי השורות — מהמצב הנוכחי של העץ (ענף `feature/called-by-name`, לא מחויב).
`Main.kt` ו-`MainActivity.kt` **לא שונו** בענף הזה (לא מופיעים ב-`git status`).

---

## 0. בקצרה — מה חייב להשתנות כדי שהשם יעבוד

1. **פער קריטי:** `Main` ו-`MainActivity` בונים את `AppRepository` עם 11 ארגומנטים לפי מיקום, ו**לא מעבירים את
   `services.wakeWord`**. הפרמטר ה-12 (`wakeWord: WakeWordDetector = NoWakeWordDetector`) נופל לברירת המחדל. כלומר:
   גם אם `ServiceWiring.build` יקבל גלאי אמיתי, `app.wakeWord` יעטוף את `NoWakeWordDetector`, ו-`WakeWordProcess`
   ייצא מ-`onStart` מיד ("אין גלאי של השם"). צריך להוסיף `services.wakeWord` כארגומנט האחרון בשני המקומות.
2. להעביר גלאי ל-`ServiceWiring.build(..., wakeWord = ...)` — במחשב ב-`AiWiring.build`, בטאבלט ב-`MainActivity.onCreate`.
3. להוסיף את `WakeWordProcess(processScope, stateManager, app.host, app.microphone, app.wakeWord)` לרשימת התהליכים —
   **בין `WakeUpProcess` ל-`RoomProcess`** (נימוק בסעיף 4).
4. הסגירה כבר מטופלת: `processes.reversed().forEach { it.stop() }` → `app.close()` → `WakeWordRepository.close()` →
   `detector.close()`. אין צורך לשנות את קוד היציאה.
5. אנדרואיד: משימת העתקה חדשה (או הכללה של `CopyVoiceprintModel`) — המשימה הקיימת יודעת להעתיק **קובץ אחד** בלבד,
   ומודל KWS הוא כמה קבצים.

---

## 1. המחשב — `desktopApp`

### `desktopApp/src/main/kotlin/com/aigame/Main.kt`

| שורות | מה יש שם היום |
|---|---|
| 10–14 | imports של התהליכים: `HomeModelProcess`, `HostProcess`, `RecordingProcess`, `RoomProcess`, `WakeUpProcess` (אין `WakeWordProcess`) |
| 58 | `val stateManager = AppStateManager()` |
| 59–60 | `val services = AiWiring.build()` — ההערה: "מוח, שמיעה, קול, טביעת קול, אחסון" |
| 62 | `val microphone = JavaSoundMicrophone()` |
| 63–66 | `AppRepository(stateManager, services.isBrainConfigured, services.stt, services.tts, services.recognizer, microphone, services.memoryStore, services.files, services.hostName, services.examples.fillers, services.wakeSchedule,)` — **11 ארגומנטים, בלי `services.wakeWord`** |
| 70 | `val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)` |
| 71 | `val schedule = app.defaultWake` |
| 72–78 | רשימת התהליכים (ראו סעיף 4) |
| 79 | `processes.forEach { it.start() }` |
| 80 | `log.info("{} מוכן. מתעורר לבד אחרי {}–{} דקות של שקט", ...)` |
| 83 | `ViewModels(PartyViewModel(app), EveningViewModel(app), PlayersViewModel(app))` — **אחרי** start |
| 89–95 | shutdown hook (`"stop-on-exit"`): `processes.reversed().forEach { it.stop() }` → `viewModels.close()` → `app.close()` |
| 97–115 | `application { Window(...) { PartyScreen(...) } }` |

הערה: במחשב `processScope` לא מבוטל ביציאה (ה-JVM נגמר). `stop()` של `AppProcess` רק מבטל את ה-job, לא מחכה —
ולכן `WakeWordRepository` מחזיק lock + דגל `closed` (קריאה לגלאי sherpa סגור = קריסת native).

### `desktopApp/src/main/kotlin/com/aigame/AiWiring.kt` (45 שורות)

```kotlin
object AiWiring {
    fun build(): AppServices {
        val dataDir = Path.of(Env.get("PARTY_DATA_DIR", "data")).toAbsolutePath()                                   // 24
        val recognizer = speakerRecognizer(Path.of(Env.get("VOICEPRINT_MODEL", "models/wespeaker_en_voxceleb_resnet34_LM.onnx"))) // 25
        return ServiceWiring.build({ Env.get(it) }, dataDir, recognizer)                                             // 26
    }
    private fun speakerRecognizer(model: Path): SpeakerRecognizer { ... }                                            // 29–44
}
```

- שורות 12–19: הערת הראש — "טביעת קול  sherpa של Linux, מהמודל ב-VOICEPRINT_MODEL. בלעדיו: כולם user". שורה
  חדשה לגלאי תיכנס כאן.
- הנתיב יחסי לתיקיית העבודה. `desktopApp/build.gradle.kts` שורות 61–63 קובעות `workingDir = rootProject.projectDir`
  לכל `JavaExec` (ושורה 67 — גם לבדיקות), כך ש-`models/...` נפתר מול השורש.

### `desktopApp/src/main/kotlin/com/aigame/Env.kt`

- `Env.get(key: String): String?` — משתנה סביבה לא ריק, אחרת `.env` מהתיקייה הנוכחית (`File(".env")`), אחרת null.
- `Env.get(key: String, default: String): String`.
- הפירוק: `KEY=value`, בלי `#`, מוריד מרכאות. עצלני (`by lazy`), כותב ביומן "נטענו N הגדרות מ-.env".

### `desktopApp/build.gradle.kts`

| שורות | מה |
|---|---|
| 18 | `implementation(project(":shared"))` |
| 28–30 | `implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx-jvm:v1.13.8")`, `runtimeOnly("com.github.k2-fsa.sherpa-onnx:sherpa-onnx-native-lib-linux-x64:v1.13.8")` — **אותן תלויות מספיקות ל-KWS**, אין מה להוסיף |
| 35–37 | `testImplementation(kotlin("test"))`, `kotlinx-coroutines-test:1.11.0`, `testFixtures(project(":shared"))` |
| 52–58 | `compose.desktop.application { mainClass = "com.aigame.MainKt"; jvmArgs += "--enable-native-access=ALL-UNNAMED" }` |
| 61–63 | `tasks.withType<JavaExec>().configureEach { workingDir = rootProject.projectDir }` |
| 65–68 | `tasks.test { useJUnitPlatform(); workingDir = rootProject.projectDir }` |

`settings.gradle.kts`: JitPack רק לקבוצה `com.github.k2-fsa.sherpa-onnx` (שורות 83–85); `include(":shared", ":desktopApp", ":androidApp")`;
`includeBuild("../aiagent-lib")`. אין צורך לשנות.

---

## 2. הטאבלט — `androidApp`

### `androidApp/src/main/kotlin/com/aigame/android/MainActivity.kt`

| שורות | מה יש שם היום |
|---|---|
| 26–31 | imports: `AppProcess`, `HomeModelProcess`, `HostProcess`, `RecordingProcess`, `RoomProcess`, `WakeUpProcess` |
| 33–35 | imports: `AndroidSpeakerRecognizer`, `NoSpeakerRecognizer`, `SpeakerRecognizer` |
| 63 | `private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)` |
| 64–68 | `lateinit var app / processes: List<AppProcess> / party / evening / players` |
| 79–80 | בקשת הרשאות (`RECORD_AUDIO`; `ACCESS_LOCAL_NETWORK` רק עם `LOCAL_LLM_URL` ו-SDK ≥ 37) — אסינכרוני, לא מחכים לתשובה |
| 82 | `val stateManager = AppStateManager()` |
| 83 | `val services = ServiceWiring.build(AndroidSettings.settings(), filesDir.toPath(), speakerRecognizer())` — **בלי wakeWord** |
| 85–88 | `app = AppRepository(stateManager, services.isBrainConfigured, services.stt, services.tts, services.recognizer, AndroidMicrophone(this), services.memoryStore, services.files, services.hostName, services.examples.fillers, services.wakeSchedule,)` — **11 ארגומנטים, בלי `services.wakeWord`** |
| 91–97 | רשימת התהליכים (סעיף 4) |
| 98 | `processes.forEach { it.start() }` |
| 99 | `log.info("{} מוכן", app.hostName)` |
| 101–103 | שלושת ה-ViewModels — אחרי start |
| 105–124 | `setContent { ... PartyScreen(...) }` |
| 135–143 | `onDestroy()`: `processes.reversed().forEach { it.stop() }` → `party/evening/players.close()` → `app.close()` → `processScope.cancel()` → `super.onDestroy()` |
| 162–178 | `private fun speakerRecognizer(): SpeakerRecognizer` — התבנית שהגלאי צריך לחקות (סעיף 5) |

סיבוב לא בונה את ה-Activity מחדש: ב-`AndroidManifest.xml` שורה 41 —
`android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|navigation|uiMode|density|fontScale|locale|layoutDirection"`,
ו-`android:screenOrientation="fullUser"` (שורה 40). כלומר המודל נטען פעם אחת ל-`onCreate`.

### `androidApp/src/main/kotlin/com/aigame/android/AndroidSettings.kt`

מפה קבועה של 7 מפתחות מ-`BuildConfig` (`ANTHROPIC_API_KEY`, `ANTHROPIC_WORKSPACE_ID`, `ANTHROPIC_FALLBACKS`,
`GOOGLE_API_KEY`, `GOOGLE_STT_MODEL`, `LOCAL_LLM_URL`, `LOCAL_LLM_MODEL`); `settings(): (String) -> String?` — ריק → null.
**`VOICEPRINT_MODEL` לא נמצא כאן** — `MainActivity` קורא אותו ישירות מ-`BuildConfig`.

### `androidApp/build.gradle.kts`

| שורות | מה |
|---|---|
| 8–9 | הערת הראש: "טביעת הקול — המודל מ-models/ (לא ב-git) מועתק ל-assets בזמן הבנייה. אין מודל — האפליקציה נבנית בלעדיו, וכל מי שמדבר הוא user." |
| 18–22 | `val settingKeys = listOf(...)` — 7 המפתחות מה-`.env` → `BuildConfig` (חסר = `""`) |
| 25–28 | `val dotEnv` — אותו פירוק כמו `Env` |
| 31 | `fun javaString(value: String)` |
| 33 | `val voiceprintModel = "wespeaker_en_voxceleb_resnet34_LM.onnx"` — **קבוע בסקריפט, לא מה-.env** |
| 47 | `ndk { abiFilters += "arm64-v8a" }` — "הטאבלט (CHCNAV LT800) — arm64. בלי שאר המעבדים: sherpa מגיעה עם ארבעה." |
| 49 | `settingKeys.forEach { key -> buildConfigField("String", key, javaString(dotEnv[key].orEmpty())) }` |
| 50 | `buildConfigField("String", "VOICEPRINT_MODEL", javaString(voiceprintModel))` |
| 53–56 | `buildFeatures { compose = true; buildConfig = true }` |
| 72 | `logger.lifecycle("androidApp: {} מתוך {} ההגדרות נמצאו ב-.env", ...)` |
| 74–95 | `abstract class CopyVoiceprintModel : DefaultTask()` (ראו סעיף 7) |
| 97–99 | `val copyVoiceprintModel = tasks.register<CopyVoiceprintModel>("copyVoiceprintModel") { model.from(rootProject.file("models/$voiceprintModel")) }` |
| 101–105 | `androidComponents { onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(copyVoiceprintModel, CopyVoiceprintModel::outputDir) } }` |
| 108 | `configurations.all { exclude(group = "com.google.genai") }` |
| 119 | `implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8")` — ה-AAR, **מכיל גם KWS** (אין מה להוסיף) |

אין `androidResources { noCompress ... }`. בבנייה שקיימת בדיסק, ה-`.onnx` נדחס ב-APK
(`androidApp/build/intermediates/compressed_assets/debug/compressDebugAssets/out/assets/wespeaker_en_voxceleb_resnet34_LM.onnx.jar`).
זה עובד היום לטביעת הקול. לגלאי זו אופטימיזציה אפשרית, לא חובה (לא נבדק).

### `androidApp/src/main/kotlin/com/aigame/speech/AndroidSpeakerRecognizer.kt`

```kotlin
class AndroidSpeakerRecognizer(assets: AssetManager, modelAsset: String) : SpeakerRecognizer {
    private val extractor = SpeakerEmbeddingExtractor(assets, SpeakerEmbeddingExtractorConfig(model = modelAsset, numThreads = 2, debug = false, provider = "cpu"))
    override val isConfigured = true
    @Synchronized override fun voiceprint(wav: ByteArray): FloatArray? { val (samples, sampleRate) = pcmSamples(wav); ... stream.release() }
}
```
המקבילה במחשב: `desktopApp/src/main/kotlin/com/aigame/speech/SherpaSpeakerRecognizer.kt` —
`class SherpaSpeakerRecognizer(model: Path)`, `SpeakerEmbeddingExtractorConfig.builder().setModel(model.toString()).setNumThreads(2).build()`.
**לאף אחד מהם אין `close()`** (ל-`SpeakerRecognizer` אין) — לגלאי יש, והוא צריך לקרוא ל-`release()` של ה-spotter וה-stream.
המקום הטבעי לגלאי: `desktopApp/src/main/kotlin/com/aigame/speech/` ו-`androidApp/src/main/kotlin/com/aigame/speech/`
(CLAUDE.md: `speech/` — "טביעת הקול, sherpa (בכל אפליקציה)").

---

## 3. `shared` — מה כבר מוכן

### `shared/src/main/kotlin/com/aigame/ServiceWiring.kt`

- `class AppServices(..., val wakeSchedule: WakeSchedule, val wakeWord: WakeWordDetector = NoWakeWordDetector)` — שורות 35–53 (wakeWord בשורה 49).
- `fun build(settings: (String) -> String?, dataDir: Path, recognizer: SpeakerRecognizer, wakeWord: WakeWordDetector = NoWakeWordDetector): AppServices` — שורות 69–99; מעביר `wakeWord = wakeWord` בשורה 97. לא נוגע בו מעבר לזה.
- `ServiceWiring` לא בונה גלאי בעצמו — נכון לפי CLAUDE.md ("מה שקיים רק בפלטפורמה אחת: interface ב-shared, המימוש באפליקציה"). אין צורך לשנות.

### `shared/src/main/kotlin/com/aigame/repository/AppRepository.kt`

- בנאי (שורות 36–55): `appStateManager, isBrainConfigured, stt, tts, recognizer, microphoneDevice, memoryStore, files, hostName, fillerExamples, defaultWake, wakeWord: WakeWordDetector = NoWakeWordDetector` — `wakeWord` הוא הפרמטר ה-12, האחרון.
- שורה 63: `val wakeWord = WakeWordRepository(wakeWord)`.
- שורות 66–74: `init` מעדכן `EnvironmentState` עם `isBrainConfigured`, `isSpeechRecognitionConfigured`, `isVoiceprintConfigured`. **אין `isWakeWordConfigured`** ב-`EnvironmentState` (`shared/src/main/kotlin/com/aigame/state/EnvironmentState.kt`). המסך לא יודע אם יש גלאי. זו החלטה פתוחה (סעיף 12).
- שורות 89–91: `override fun close() { wakeWord.close() }`.

### `shared/src/main/kotlin/com/aigame/speech/WakeWordDetector.kt`

```kotlin
interface WakeWordDetector {
    val isConfigured: Boolean
    fun hears(pcm: ByteArray): Boolean   // קטע אחד: PCM 16 ביט, 16kHz, מונו; יחד עם הקודמים מאז reset
    fun reset()
    fun close()                          // אחרי זה אסור לקרוא לו
}
object NoWakeWordDetector : WakeWordDetector { isConfigured = false; hears = false; reset/close = {} }
```
הערת הראש (שורות 8–9): "המימוש (sherpa) — בכל אפליקציה, בשלב אחר." — צריך עדכון.

### `shared/src/main/kotlin/com/aigame/repository/WakeWordRepository.kt`

`class WakeWordRepository(private val detector: WakeWordDetector)` — `isConfigured`, `hears(pcm)` (תופס `Exception`,
רושם פעם אחת עד שהוא עובד שוב, מחזיר false), `reset()`, `close()` (פעם אחת, תופס חריגה). שלושתן תחת `lock` אחד,
ואחרי `close` — `hears` מחזיר false ו-`reset` לא עושה כלום. **שימו לב:** נתפס רק `Exception`, לא `Error` — גלאי
שזורק `UnsatisfiedLinkError` באמצע ריצה יעבור הלאה ל-`listenForName` (שגם הוא תופס רק `Exception`) ולמטפל של
`AppProcess`. בפועל הספרייה נטענת בבנאי, אז זה ייתפס כבר ב-`AiWiring` / `MainActivity`.

### `shared/src/main/kotlin/com/aigame/process/WakeWordProcess.kt`

```kotlin
class WakeWordProcess(
    scope: CoroutineScope,
    private val states: AppStates,
    private val host: HostRepository,
    private val microphone: MicrophoneRepository,
    private val wakeWord: WakeWordRepository,
) : AppProcess(scope)
```
- אין פרמטר `now` (בניגוד לניסוח במסמך העיצוב — "מקבל `now` מוזרק"): הזמן מגיע מ-`MicAudio.at`.
- `onStart()` (שורות 176–186): `if (!wakeWord.isConfigured) { log.info("אין גלאי של השם — לא מקשיבים לשם"); return }`;
  אחרת `measureNoise()` ו-`listenForName()` ב-`UNDISPATCHED`, `followCalls()` ו-`safetyNet()` רגיל.
- הערת הראש, שורות 158–159: "עוד לא מופעל: Main / MainActivity לא מריצים אותו..." — צריך למחוק כשמפעילים.
- `hears` נקרא מתהליכון של `Dispatchers.Default`, בערך 20 פעם בשנייה, קטע של 1,600 בתים (`CHUNK_BYTES = 1600` ב-
  `JavaSoundMicrophone.kt:75` וב-`AndroidMicrophone.kt:21`; הקריאה האחרונה יכולה להיות קצרה יותר).

### מאיפה בא הקול לגלאי — תלות חשובה

`events.micAudio` נשלח **רק** מ-`MicrophoneRepository.onAudio` (שורות 179–185): בבעלים `Owner.ROOM` (`forAnswer = false`)
ובבעלים של ההקשבה לתשובה (`forAnswer = true`). לא בזמן הכפתור. חתיכה של החדר נפתחת רק ב-`RoomProcess.record()`
(`RoomProcess.kt`, אחרי שורה 93), וזה קורה רק אם:
- `llms.claude != null && speech.isConfigured` — אחרת: "אין Claude או אין זיהוי דיבור — לא מקשיבים לחדר", והלולאה יוצאת;
- `clock.roomListening` (ברירת מחדל `true`, `PartyClock.kt:26`), המיקרופון פנוי, המארח לא מדבר, ואין קריאה פתוחה (או שהיא ב-`ANSWERING`).

**מסקנה:** בלי `ANTHROPIC_API_KEY` או בלי `GOOGLE_API_KEY` הגלאי לא יקבל אף קטע, גם אם הוא נטען. זה תואם את ההיגיון
(בלי מוח ובלי שמיעה אין מה לעשות עם הקריאה), אבל כדאי שהבונה יידע, ואולי ירשום שורה ביומן. גם: בזמן שהמארח מדבר
(`Phase.SPEAKING`) החתיכה נחתכת — אין קול לגלאי (ראו המסמך: "אחר כך, כשינוי נפרד בהקשבה לחדר").

---

## 4. התהליכים — איך נבנים, ובאיזה סדר

היום, זהה בשתי האפליקציות (Main.kt:72–78, MainActivity.kt:91–97):

```kotlin
HostProcess(processScope, stateManager, app.host, app.memory, app.voice, app.fillers, services.llms, services.examples),
RecordingProcess(processScope, stateManager, app.host, app.memory, app.microphone, app.speech, app.voiceprints),
WakeUpProcess(processScope, stateManager, app.host, app.memory, schedule /* MainActivity: app.defaultWake */),
RoomProcess(processScope, stateManager, app.microphone, app.speech, app.room, app.memory, app.host, services.llms, app.hostName),
HomeModelProcess(processScope, services.llms.local),
```

ההבדל היחיד: Main מעביר `schedule` (= `app.defaultWake`, שורה 71, כי הוא משמש גם ביומן בשורה 80), MainActivity —
`app.defaultWake` ישירות.

הבנאים (ב-`shared/src/main/kotlin/com/aigame/process/`):
- `HostProcess(scope, states: AppStates, host, memory, voice, fillers, llms: Llms, examples: HostExamples, random = Random.Default)` — מאזין ל-`hostEvents` ב-UNDISPATCHED.
- `RecordingProcess(scope, states, host, memory, microphone, speech, voiceprints)` — `recordings` ו-`answerRecordings`, שניהם UNDISPATCHED.
- `WakeUpProcess(scope, states, host, memory, schedule: WakeSchedule, random = Random.Default)`.
- `RoomProcess(scope, states, microphone, speech, room, memory, host, llms, hostName, now = System::currentTimeMillis)` — `ears()` UNDISPATCHED; `record()` (פותח את המיקרופון → מייצר `micAudio`) ב-launch רגיל.
- `HomeModelProcess(scope, model: LlmClient?)`.
- `AppProcess.start()` (`AppProcess.kt:29–36`) מריץ את `onStart` ב-UNDISPATCHED בתוך `supervisorScope` עם `CoroutineExceptionHandler`; `stop()` מבטל, לא מחכה.

**איפה `WakeWordProcess` נכנס:** בין `WakeUpProcess` ל-`RoomProcess`:

```kotlin
HostProcess(...),        // מאזין ל-hostEvents — host.called(at) שולח Called
RecordingProcess(...),   // מאזין ל-answerRecordings — endAnswer(keep = true) שולח לשם
WakeUpProcess(...),
WakeWordProcess(processScope, stateManager, app.host, app.microphone, app.wakeWord),   // מאזין ל-micAudio
RoomProcess(...),        // record() פותח את חתיכת החדר → micAudio מתחיל לזרום
HomeModelProcess(...),
```
הנימוק: "מי שמאזין לפני מי ששולח" (הערה ב-Main.kt:68, MainActivity.kt:90, ו-CLAUDE.md: "תהליך מתחיל להאזין לפני
שמישהו שולח"). `WakeWordProcess` שולח (דרך `HostRepository.called` → `hostEvents`) ל-`HostProcess`, ודרך
`MicrophoneRepository.endAnswer` → `answerRecordings` ל-`RecordingProcess` — שניהם כבר מאזינים. הוא מאזין ל-`micAudio`,
שמתחיל לזרום רק כש-`RoomProcess.record()` פותח חתיכה — ולכן לפניו. מעשית, כל מיקום לפני שהחלון נפתח עובד
(`record()` הוא launch רגיל וההרשמה של `WakeWordProcess` ב-UNDISPATCHED), אבל הסדר הזה עקבי עם הכלל.
ביציאה `reversed()` עוצר אותו אחרי `RoomProcess` ולפני `WakeUpProcess`, ואז `app.close()` סוגר את הגלאי.

`stateManager` מועבר כ-`AppStates` (כמו לכל התהליכים) — עומד בכלל "Process ... מקבל רק את AppStates".

---

## 5. איך מטופל היום מודל חסר

### במחשב — `AiWiring.speakerRecognizer(model: Path)` (AiWiring.kt:29–44)
```kotlin
if (!Files.exists(model)) { log.warn("אין מודל טביעת קול ב-{} — כל מי שמדבר הוא user", model.toAbsolutePath()); return NoSpeakerRecognizer }
return try { SherpaSpeakerRecognizer(model) }
catch (e: UnsatisfiedLinkError) { log.error("הספרייה של טביעת הקול לא נטענה: {}", e.message); NoSpeakerRecognizer }
catch (e: Exception)            { log.error("טביעת הקול לא עלתה: {}", e.message); NoSpeakerRecognizer }
```
### בטאבלט — `MainActivity.speakerRecognizer()` (MainActivity.kt:162–178)
```kotlin
val model = BuildConfig.VOICEPRINT_MODEL
if (assets.list("")?.contains(model) != true) { log.warn("אין מודל טביעת קול באפליקציה ({}) — כל מי שמדבר הוא user", model); return NoSpeakerRecognizer }
return try { AndroidSpeakerRecognizer(assets, model) }
catch (e: UnsatisfiedLinkError) { log.error("הספרייה של טביעת הקול לא נטענה: {}", e.message); NoSpeakerRecognizer }
catch (e: Exception)            { log.error("טביעת הקול לא עלתה: {}", e.message); NoSpeakerRecognizer }
```
`assets.list("")` מחזיר את השמות ברמה העליונה של ה-assets, **כולל שמות של תיקיות** — אז אותה בדיקה עובדת גם לתיקייה
של מודל KWS (`contains("<dir>")`). אפשר לבדוק גם את הקבצים בתוכה עם `assets.list("<dir>")`.
### בזמן הבנייה — `CopyVoiceprintModel.copy()` (build.gradle.kts:82–94)
אין קובץ → `logger.warn("אין מודל טביעת קול ב-models/ — האפליקציה נבנית בלי טביעת קול")`, תיקיית הפלט ריקה, והבנייה
ממשיכה. יש → `logger.lifecycle("המודל הועתק: {} ({} MB)", ...)`.

**התבנית לגלאי — אותה בדיוק:** אין מודל / הספרייה לא נטענת / הבנאי זרק → `NoWakeWordDetector` + שורה ביומן, והמסיבה
ממשיכה (וגם `WakeWordProcess` כותב "אין גלאי של השם — לא מקשיבים לשם").

---

## 6. שמות ההגדרות של נתיבי מודלים

| איפה | שם | ערך / ברירת מחדל | מקור |
|---|---|---|---|
| מחשב | `VOICEPRINT_MODEL` | `models/wespeaker_en_voxceleb_resnet34_LM.onnx` | `Env.get` (סביבה או `.env`); **לא כתוב ב-`.env.example` ולא ב-`.env`** — רק ברירת המחדל בקוד |
| מחשב | `PARTY_DATA_DIR` | `data` | `Env.get`; כתוב ב-`.env.example` |
| טאבלט | `BuildConfig.VOICEPRINT_MODEL` | `"wespeaker_en_voxceleb_resnet34_LM.onnx"` (שם ה-asset) | `val voiceprintModel` בסקריפט (שורה 33) → `buildConfigField` (שורה 50); **לא מה-.env**, לא ב-`settingKeys` ולא ב-`AndroidSettings` |
| טאבלט | תיקיית הנתונים | `filesDir.toPath()` | MainActivity.kt:83 |

הצעה לשם מקביל: `WAKE_WORD_MODEL` — במחשב משתנה ב-`Env` (תיקייה, ברירת מחדל `models/<תיקיית-KWS>`), ובטאבלט
`BuildConfig.WAKE_WORD_MODEL` = שם התיקייה ב-assets, מקבוע בסקריפט (כמו `voiceprintModel`). זה עקבי עם הקיים.

### המודלים שכבר בדיסק (`models/`, ב-`.gitignore`)
- `models/wespeaker_en_voxceleb_resnet34_LM.onnx` (26.5 MB) — טביעת קול.
- `models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20/` (39 MB בסך הכל): `encoder|decoder|joiner-epoch-13-avg-2-chunk-{8,16}-left-64[.int8].onnx`,
  `tokens.txt`, `en.phone`, `test_wavs/` (עם `keywords.txt` לדוגמה, בפונמות ARPAbet לאנגלית, למשל `L AY1 T AH1 P @LIGHT_UP`).
  סט int8 אחד (chunk-16): בערך 5.4 MB.
- `models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01/` (20 MB): `encoder|decoder|joiner-epoch-12-avg-2-chunk-16-left-64[.int8].onnx`,
  `tokens.txt`, `bpe.model`, `keywords.txt` (BPE, למשל `▁HI ▁GO O G LE`), `keywords_raw.txt`. נמצא בתת-תיקייה `dl-gigaspeech/` — נראה כמו הורדה זמנית.
- `.gitignore` אומר "מודלים שהורדו ... יורדים מחדש לפי README", אבל **ב-README אין הוראות הורדה** לאף מודל.

---

## 7. משימת ההעתקה ל-assets (אנדרואיד)

```kotlin
abstract class CopyVoiceprintModel : DefaultTask() {
    @get:InputFiles abstract val model: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @TaskAction fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively(); out.mkdirs()
        val source = model.files.singleOrNull { it.exists() }          // קובץ אחד בלבד
        if (source == null) { logger.warn("אין מודל טביעת קול ב-models/ — ..."); return }
        source.copyTo(out.resolve(source.name))                          // copyTo — קובץ, לא תיקייה
        logger.lifecycle("המודל הועתק: {} ({} MB)", source.name, source.length() / 1_000_000)
    }
}
val copyVoiceprintModel = tasks.register<CopyVoiceprintModel>("copyVoiceprintModel") { model.from(rootProject.file("models/$voiceprintModel")) }
androidComponents { onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(copyVoiceprintModel, CopyVoiceprintModel::outputDir) } }
```
- AGP קבע את תיקיית הפלט: `androidApp/build/generated/assets/copyVoiceprintModel/` (נמצא בדיסק, עם הקובץ בתוכו),
  וממוזג ל-`androidApp/build/intermediates/assets/debug/mergeDebugAssets/`. הקובץ יושב ברמה העליונה של ה-assets.
- לכל משימה רשומה יש תיקייה משלה, ולכן `deleteRecursively()` של משימה אחת לא מוחק את מה שהשנייה העתיקה. משימה שנייה
  (`copyWakeWordModel`) עם `addGeneratedSourceDirectory` נוסף ב-`onVariants` לא תתנגש.
- למודל KWS צריך להעתיק **כמה קבצים לתיקייה** (`out.resolve("<dir>")`): encoder, decoder, joiner, `tokens.txt` וקובץ
  מילות המפתח. כדאי לא להעתיק את `test_wavs/` ואת הגרסאות שלא בשימוש (לא-int8 / chunk-8) — מ-39 MB לבערך 5.4 MB.
  שתי אפשרויות: משימה חדשה דומה עם `@get:InputFiles` לרשימת קבצים ו-`copyTo(out.resolve(dir).resolve(it.name))`, או
  להכליל את `CopyVoiceprintModel` למשימה אחת (`CopyModel`) עם שם תיקיית יעד אופציונלי. חסר → `logger.warn` והבנייה
  ממשיכה, כמו היום.
- `abiFilters += "arm64-v8a"` כבר משאיר רק arm64 מתוך ארבעת המעבדים של ה-AAR (`jni/arm64-v8a/libsherpa-onnx-jni.so`
  ו-`libonnxruntime.so` — אותן ספריות לטביעת קול ול-KWS). אין שינוי.

---

## 8. בדיקות שבונות שירותים

- **`desktopApp/src/test`** (`FaceSnapshots.kt`, `LiveHostCheck.kt`, `LiveSpeechCheck.kt`, `LiveVoiceprintCheck.kt`):
  **אף בדיקה לא קוראת ל-`AiWiring.build()` או ל-`ServiceWiring.build()`**, ואף אחת לא בונה `AppRepository` או את `Main`.
  - `LiveHostCheck.kt:49` — רק `ServiceWiring.buildLlms { Env.get(it) }`, ושורה 54 בונה `HostProcess` ביד. רץ רק עם `LIVE_HOST_CHECK`.
  - `LiveVoiceprintCheck.kt:36` — `SherpaSpeakerRecognizer(Path.of("models/wespeaker_en_voxceleb_resnet34_LM.onnx"))` ישירות, רק עם
    `LIVE_VOICEPRINT_CHECK=1`. **זו התבנית לבדיקה חיה של הגלאי** (למשל `LiveWakeWordCheck` עם `LIVE_WAKE_WORD_CHECK`,
    שמאכילה WAV בקטעים של 1,600 בתים ובודקת `hears`). אפשר לייצר "ג'ימיקלוד" עם `GeminiTextToSpeech`, כמו שם.
- **`shared/src/test/kotlin/com/aigame/ServiceWiringTest.kt`**: שורות 24, 76, 85 — `ServiceWiring.build(nothing, createTempDirectory("wiring"), NoSpeakerRecognizer)`
  (3 ארגומנטים). שורות 73–81 — `` `without a detector - nothing listens for his name` `` בודקת `assertSame(NoWakeWordDetector, services.wakeWord)`.
  נשארת נכונה (ברירת המחדל לא משתנה). אפשר להוסיף בדיקה שגלאי שמועבר מגיע ל-`services.wakeWord`.
- **`shared/src/test/kotlin/com/aigame/TestDoubles.kt:156–164`** — `testApp(stateManager, memory, microphone, wakeWord = NoWakeWordDetector)` →
  `AppRepository(..., DEFAULT_WAKE, wakeWord)` — 12 ארגומנטים, כולל wakeWord. `FakeWakeWord` (שורה 171) — גלאי מזויף ששומע כשהבית הראשון הוא 7.
- `WakeWordProcessTest.kt:73` ו-`CalledByNameTest.kt:97` — `WakeWordProcess(backgroundScope, <states>, host, microphone, WakeWordRepository(FakeWakeWord()))`.
- ל-`androidApp` אין source set של בדיקות (`androidApp/src` = `main` בלבד). `./gradlew test` מריץ את `shared` ו-`desktopApp`.
- **אין בדיקה ש-`Main` / `MainActivity` מעבירים את `services.wakeWord` ל-`AppRepository`.** הפער מסעיף 0.1 לא נתפס היום באף בדיקה.

---

## 9. כללי CLAUDE.md שנוגעים בזה

- "רק `ServiceWiring` בונה שירותים. רק האפליקציות קוראות לו: מעבירות הגדרות, תיקייה וטביעת קול של הפלטפורמה, ומחברות
  את מה שחוזר ל-`AppRepository`" (שורה 52) — הגלאי הוא עוד דבר "של הפלטפורמה" שמועבר. כדאי להוסיף "והגלאי של השם" לנוסח.
- "מה שקיים רק בפלטפורמה אחת: interface ב-`shared`, המימוש באפליקציה" — המימושים: `desktopApp/.../speech/` ו-`androidApp/.../speech/`.
- `shared` אסור בו: `android.`, `javax.sound` וכו'. sherpa (`com.k2fsa`) לא נכנס ל-`shared` — יש לו ארטיפקט נפרד לכל פלטפורמה
  (`sherpa-onnx-jvm` מול AAR), בדיוק המקרה של "ספרייה עם גרסה נפרדת לכל פלטפורמה לא נכנסת ל-shared".
- "## AppRepository ו-Main" (שורות 98–106): Main/MainActivity בונים `AppStateManager`, השירותים (`ServiceWiring`), `AppRepository`
  והתהליכים, ומפעילים אותם (`start`) לפני שהמסך עולה, ואז את שלושת ה-ViewModels. ביציאה: `stop` לתהליכים, `close`
  ל-ViewModels, ואחר כך `close` ל-`AppRepository`. שורות 100–101 מונות את השירותים ש-`AppRepository` מקבל: "(שמיעה, קול,
  טביעת קול, מיקרופון, אחסון, קבצים, ואם יש מוח)" — **הגלאי של השם חסר ברשימה**.
- שורה 23 (טבלת השכבות, `process/`): "`WakeWordProcess` ... עוד לא מופעל: `Main` / `MainActivity` לא מריצים אותו,
  והגלאי היחיד הוא `NoWakeWordDetector`" — למחוק/לעדכן.
- שורה 28 (`speech/`): "טביעת הקול, sherpa (בכל אפליקציה)" — להוסיף את הגלאי.
- שורות 10–11 (טבלת המודולים): "מיקרופון / רמקול / טביעת קול של מחשב/אנדרואיד" — להוסיף "גלאי השם".

---

## 10. מסמכים שמתארים "לא אמיתי" — מה יצטרך עדכון

- **README.md**
  - שורה 85: "`Main` מפעיל אותם לפני שהחלון נפתח, ועוצר אותם ביציאה — חוץ מ-`WakeWordProcess`, שעוד לא מופעל."
  - שורה 99 (טבלת Repository): `WakeWordRepository` — "עכשיו תמיד `NoWakeWordDetector` — לא שומע כלום".
  - שורה 109 (טבלת Process): `WakeWordProcess` — "**עוד לא מופעל:** `Main` / `MainActivity` לא מריצים אותו...".
  - שורות 171–176, "## מה עוד לא אמיתי": השורה "הקריאה בשם | הכל ב-`shared` ונבדק, אבל `WakeWordProcess` לא מופעל, והגלאי
    היחיד הוא `NoWakeWordDetector` — לא שומע כלום | גלאי מקומי (sherpa) בכל אפליקציה, ו-`Main` / `MainActivity` מפעילים את התהליך".
    אחרי השלב — "כיול הספים בחדר אמיתי" עדיין נשאר (המסמך: "לא בשלב הזה ... כיול הספים בחדר אמיתי").
  - שורות 43–44 (אנדרואיד): "טביעת קול — המודל מ-`models/` מועתק..." — להוסיף את מודל הגלאי.
  - שורה 221 (מבנה): "WakeWordProcess (עוד לא מופעל)"; שורה 227: "NoWakeWordDetector (בלי גלאי)"; שורות 239 / 246:
    `speech/  SherpaSpeakerRecognizer` / `AndroidSpeakerRecognizer` — להוסיף את המימושים החדשים.
  - שורה 16: "`.env`, `data/`, `logs/` ו-`models/`" — חסרות הוראות הורדה ל-`models/` (ראו סעיף 6).
- **מסמך העיצוב** `docs/superpowers/specs/2026-12-18-wake-word-process-design.md`:
  - "## הגלאי", שורה 206: "בזכות ברירת המחדל `Main` ו-`MainActivity` לא משתנים בשלב הזה; כשיגיע sherpa — הן יעבירו אותו."
  - "## בשלב הזה" (שורות 247–261): "**`WakeWordProcess` עוד לא מופעל** ב-`Main` / `MainActivity`, והגלאי תמיד `NoWakeWordDetector`..."
    ו-"**לא בשלב הזה:** sherpa במחשב ובטאבלט, קובצי המודל ורשימת ההגיות, ההפעלה של התהליך, כיול הספים בחדר אמיתי."
    — זה בדיוק השלב הבא: sherpa בשתי האפליקציות + קובצי המודל + **רשימת ההגיות** (קובץ מילות המפתח של "ג'ימיקלוד") + ההפעלה.
    הכיול נשאר בחוץ.
- **הערות בקוד:** `WakeWordProcess.kt:158–159`, `WakeWordDetector.kt:8–9`, `AiWiring.kt:12–19`, `MainActivity.kt:50–58`,
  `Main.kt:59` (רשימת השירותים בהערה), `androidApp/build.gradle.kts:8–9`.

---

## 11. השינויים המדויקים (סקיצה — לא בוצעו)

### `desktopApp/src/main/kotlin/com/aigame/AiWiring.kt`
```kotlin
fun build(): AppServices {
    val dataDir = Path.of(Env.get("PARTY_DATA_DIR", "data")).toAbsolutePath()
    val recognizer = speakerRecognizer(Path.of(Env.get("VOICEPRINT_MODEL", "models/wespeaker_en_voxceleb_resnet34_LM.onnx")))
    val wakeWord = wakeWordDetector(Path.of(Env.get("WAKE_WORD_MODEL", "models/<kws-dir>")))
    return ServiceWiring.build({ Env.get(it) }, dataDir, recognizer, wakeWord)
}

/** יש מודל והספרייה נטענת — שומעים את השם. אחרת בלעדיו, והמסיבה ממשיכה. */
private fun wakeWordDetector(dir: Path): WakeWordDetector {
    if (!Files.isDirectory(dir)) { log.warn("אין מודל לגלאי השם ב-{} — לא מקשיבים לשם", dir.toAbsolutePath()); return NoWakeWordDetector }
    return try { SherpaWakeWordDetector(dir) }
    catch (e: UnsatisfiedLinkError) { log.error(...); NoWakeWordDetector }
    catch (e: Exception) { log.error(...); NoWakeWordDetector }
}
```
### `desktopApp/src/main/kotlin/com/aigame/Main.kt`
- import `com.aigame.process.WakeWordProcess`.
- שורות 63–66: להוסיף `services.wakeWord` אחרי `services.wakeSchedule`.
- שורות 72–78: להכניס `WakeWordProcess(processScope, stateManager, app.host, app.microphone, app.wakeWord),` בין `WakeUpProcess` ל-`RoomProcess`.
- שורות 86–95: בלי שינוי.

### `androidApp/src/main/kotlin/com/aigame/android/MainActivity.kt`
- imports: `com.aigame.process.WakeWordProcess`, `com.aigame.speech.<AndroidWakeWordDetector>`, `com.aigame.speech.NoWakeWordDetector`, `com.aigame.speech.WakeWordDetector`.
- שורה 83: `ServiceWiring.build(AndroidSettings.settings(), filesDir.toPath(), speakerRecognizer(), wakeWordDetector())`.
- שורות 85–88: להוסיף `services.wakeWord` אחרי `services.wakeSchedule`.
- שורות 91–97: להכניס `WakeWordProcess(processScope, stateManager, app.host, app.microphone, app.wakeWord),` בין `WakeUpProcess` ל-`RoomProcess`.
- פונקציה חדשה ליד `speakerRecognizer()` (162–178), עם `BuildConfig.WAKE_WORD_MODEL` ו-`assets.list("")?.contains(dir)`.
- `onDestroy` (135–143): בלי שינוי.

### `androidApp/build.gradle.kts`
- `val wakeWordModel = "<kws-dir>"` ליד שורה 33; `buildConfigField("String", "WAKE_WORD_MODEL", javaString(wakeWordModel))` ליד שורה 50.
- משימת העתקה לתיקייה (סעיף 7) + `addGeneratedSourceDirectory` נוסף בתוך `onVariants` (שורות 101–105).
- להרחיב את הערת הראש (8–9).

### קבצים חדשים
- `desktopApp/src/main/kotlin/com/aigame/speech/SherpaWakeWordDetector.kt` — `class SherpaWakeWordDetector(dir: Path) : WakeWordDetector`.
- `androidApp/src/main/kotlin/com/aigame/speech/AndroidWakeWordDetector.kt` — `class AndroidWakeWordDetector(assets: AssetManager, dir: String) : WakeWordDetector`.
- קובץ מילות המפתח של "ג'ימיקלוד" (מיקום — החלטה פתוחה, סעיף 12).

---

## 12. עובדות נוספות לבונה (נבדקו ב-javap מול ה-jars במטמון של Gradle, v1.13.8)

- **`sherpa-onnx-jvm-v1.13.8.jar`:** `KeywordSpotter(KeywordSpotterConfig)`, `createStream()`, `createStream(String keywords)`,
  `decode(OnlineStream)`, `reset(OnlineStream)`, `isReady(OnlineStream)`, `getResult(OnlineStream): KeywordSpotterResult`,
  `release()`. `KeywordSpotterConfig.builder()`: `setFeatureConfig`, `setOnlineModelConfig`, `setMaxActivePaths(int)`,
  `setKeywordsFile(String)`, `setKeywordsScore(float)`, `setKeywordsThreshold(float)`, `setNumTrailingBlanks(int)`.
  `OnlineStream`: `acceptWaveform(float[], int)`, `inputFinished()`, `release()`, `close()`.
- **ה-AAR:** `KeywordSpotter(AssetManager?, KeywordSpotterConfig)` (ל-AssetManager יש ברירת מחדל), אותן פונקציות;
  `KeywordSpotterConfig(featConfig, modelConfig, maxActivePaths, keywordsFile, keywordsScore, keywordsThreshold, numTrailingBlanks)` עם ברירות מחדל.
- הספרייה המקומית במחשב: `sherpa-onnx/native/linux-x64/libsherpa-onnx-jni.so` + `libonnxruntime.so` — אותה ספרייה של טביעת הקול.
- **אין ב-`shared/audio/` פונקציה שהופכת PCM גולמי ל-`FloatArray`:** `pcmSamples(wav)` (`Wav.kt:15`) מצפה ל-WAV עם header,
  ו-`pcmRms(buf, n)` (`Pcm.kt:18`) מחזיר רק RMS. הגלאי מקבל קטע גולמי של 16 ביט LE, ולכן צריך המרה (`/ 32768f`). המקום
  הנכון לפי CLAUDE.md הוא `audio/` ב-`shared` (Kotlin טהור), כדי ששני הגלאים ישתמשו בה.
- `hears` נקרא ממקום אחד בלבד בכל פעם (`listenForName` רץ ברצף, תחת ה-lock של `WakeWordRepository`), ולכן stream אחד בגלאי מספיק.

## 13. החלטות פתוחות (לא שלי להכריע)

1. איזה מודל KWS: `zh-en-3M-2025-12-20` (פונמות ARPAbet + `en.phone`) או `gigaspeech-3.3M-2024-01-01` (BPE) — ואיזו
   גרסה (int8, chunk-16 או chunk-8).
2. איפה יושבת רשימת ההגיות של "ג'ימיקלוד": ב-`models/` (מחוץ ל-git, ליד המודל), או ב-`shared/src/main/resources/`
   (ב-git, ליד שאר הדוגמאות לסוכן, ונמסרת ל-`createStream(String)`). לא בדקתי אם sherpa דורש `keywordsFile` לא ריק כש-
   מילות המפתח נמסרות ל-`createStream(String)`.
3. `WAKE_WORD_MODEL` כהגדרה ב-`.env` / `.env.example` במחשב (ל-`VOICEPRINT_MODEL` אין שורה שם היום).
4. האם להוסיף `isWakeWordConfigured` ל-`EnvironmentState`, כדי שהמסך יראה שאין גלאי. זה נוגע ב-`PartyViewModel`, ואולי ב-`view/` בשני העותקים.
5. האם לרשום ביומן שבלי Claude או בלי Gemini הגלאי לא יקבל קול (סעיף 3, "מאיפה בא הקול").

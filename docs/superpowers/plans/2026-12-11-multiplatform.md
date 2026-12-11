# מעבר ל-Kotlin Multiplatform — תוכנית

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** הפרויקט עובר לשלושה מודולים: `shared` (Multiplatform, למחשב ולאנדרואיד), `services` (JVM) ו-`desktopApp`. המשחק במחשב מתנהג בדיוק כמו היום, ופלטפורמת האנדרואיד מתקמפלת.

**Architecture:** כל מה שלא תלוי בפלטפורמה עובר ל-`shared/commonMain`. זה כולל את ה-states, הרפוזיטורים, התהליכים, ה-ViewModel והמסך. מה שתלוי בספריות JVM בלבד עובר ל-`services`: הסוכן, Gemini והקבצים. `commonMain` מדבר עם `services` רק דרך interfaces, ו-`desktopApp` הוא המקום היחיד שמחבר ביניהם. זה מעבר בבת אחת, כמו שהמשתמש בחר: משימה 3 מזיזה את כל הקוד, והבנייה ירוקה שוב רק בסופה.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.12.1, Gradle 9.7.1, Android Gradle Plugin (הגרסה לפי המסמכים, ראו Global Constraints), kotlinx-coroutines 1.11.0, kotlinx-serialization 1.11.0, kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-11-multiplatform-design.md`

## Global Constraints

- **אנדרואיד:** `minSdk = 30` (אנדרואיד 11). `compileSdk` הוא פלטפורמה שמותקנת ב-`~/Android/Sdk`: 36, 36.1 או 37.0.
- **שואלים לפני:**
  - `sdkmanager`.
  - שינוי בגרסת Gradle (9.7.1).
  - שדרוג Compose Multiplatform מ-1.12.1.
- **plugin האנדרואיד:** את הבחירה בין `com.android.kotlin.multiplatform.library` לבין `com.android.library` עם `androidTarget()` עושים לפי Context7 (`/jetbrains/kotlin-multiplatform-dev-docs`) לגרסאות שבשימוש. ההחלטה נרשמת ביומן ההתקדמות.
- **`commonMain` נקי:** אין בו `java.`, `javax.` או `org.slf4j`. משימה 3 בודקת את זה עם `grep`.
- **`shared` לא תלוי ב-`services`,** גם לא בבדיקות.
- **שמות החבילות נשארים** `com.aigame.*`. מזיזים קבצים עם `git mv`, כדי שההיסטוריה של כל קובץ תישמר.
- **התנהגות במחשב:** אותם טקסטים, זמנים, קבצים בתיקייה `data/`, לוגים ב-`logs/ai-game.log`, ו-`.env` בשורש הפרויקט.
- **בדיקות:** אף בדיקה קיימת לא נמחקת. בדיקה שבדקה קובץ על הדיסק בודקת עכשיו את ה-store המזויף, ומתועדת בהערה.
- **סגנון:** ההערות בעברית, ושמות הבדיקות באנגלית בתוך backticks. כללי `CLAUDE.md` חלים.
- **הרצת הבדיקות:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`. נקודת המוצא: 89 עוברות.

## Review Focus

1. **`data/`, `logs/` ו-`.env` נקראים מהתיקייה הלא נכונה.** משימת ה-`run` של `:desktopApp` רצה כברירת מחדל מתוך `desktopApp/`. אז המשחק מתחיל בלי זיכרון ובלי מפתחות, ואין שום שגיאה שתסביר למה. התיקון: `workingDir = rootProject.projectDir`. הבדיקה: משימה 4, ביומן צריכות להופיע השורות "נטענו … הגדרות מ-.env" ו-"הזיכרון נטען: 9 שחקנים".
2. **קריאת WAV ב-Kotlin טהור נכשלת על קובץ עם chunk נוסף,** למשל `LIST`, שחלק מהכלים כותבים. אז ההקלטה לא מתומללת. הבדיקה: משימה 2, `a wav with an extra chunk is read`.
3. **הקריאה החדשה מחזירה מספרים אחרים מ-`javax.sound`,** ואז טביעות הקול ובדיקת הרוויה משתנות בשקט. הבדיקה: משימה 2, `reads the same samples as javax sound`.
4. **ביטול נבלע במיפוי השגיאות של המוח,** ואז `stop()` לא עוצר תור שכבר רץ. הבדיקה: משימה 3, `stop in the middle of a turn - nothing more is said` נשארת ועוברת, ונוספת `cancellation is not turned into a brain error`.
5. **שעה מוצגת באזור זמן אחר.** `clockText` צריך את אזור הזמן המקומי, כמו `ZoneId.systemDefault()` היום. הבדיקה: משימה 2, `clock text is local time`.

---

## מפת הקבצים

הנתיבים יחסיים ל-`com/aigame/`.

| היום (`src/main/kotlin/…`) | לאן | שינוי |
|---|---|---|
| `objects/*` | `shared/src/commonMain/kotlin/…/objects/` | `System.currentTimeMillis` הופך ל-`nowMillis()` (ב-`ConversationLine` וב-`PartyClock`) |
| `state/*` | `shared/commonMain/…/state/` | — |
| `orchestrator/HostTurn.kt`: רק `HostInput` ו-`HostOutput` | `shared/commonMain/…/brain/HostTurn.kt` | החבילה הופכת ל-`com.aigame.brain`. `HostOutputBuilder` נשאר ב-`services` |
| חדש | `shared/commonMain/…/brain/Brain.kt` | `Brain`, `AgentMemory`, `BrainError`, `BrainException` |
| `speech/SpeechToText.kt`, `TextToSpeech.kt`, `SpeakerRecognizer.kt` | `shared/commonMain/…/speech/` | — |
| `speech/Saturation.kt`, `VoicePitch.kt` | `shared/commonMain/…/audio/` | עוברים ל-`pcmSamples` המשותף |
| `view/devices/Pcm.kt` | `shared/commonMain/…/audio/` | — |
| חדש | `shared/commonMain/…/audio/Wav.kt` | `pcmSamples` ו-`wavOf` ב-Kotlin טהור |
| חדש | `shared/commonMain/…/platform/` | `Log`, `nowMillis`, `clockText`, `oneDecimal`, `formatLog` |
| `view/devices/Microphone.kt`, `Speaker.kt`: ה-interfaces | `shared/commonMain/…/view/devices/` | — |
| `view/devices/Microphone.kt`, `Speaker.kt`: המימושים של JavaSound | `shared/desktopMain/…/view/devices/` | — |
| `speech/SherpaSpeakerRecognizer.kt` | `shared/desktopMain/…/speech/` | `pcmSamples` מוסר ממנו (עבר ל-`audio`) |
| `repository/*` | `shared/commonMain/…/repository/` | ראו משימה 3 |
| `process/*` | `shared/commonMain/…/process/` | `HostAgentContext` הופך ל-`AgentMemory`. `java.time` הופך ל-`clockText` |
| `viewmodel/*` | `shared/commonMain/…/viewmodel/` | `DateTimeFormatter` הופך ל-`clockText` |
| `view/*` (בלי `devices`) | `shared/commonMain/…/view/` | — |
| `orchestrator/*` (בלי `HostInput` ו-`HostOutput`) | `services/src/main/kotlin/…/orchestrator/` | `HostOrchestratorContext : AgentMemory`. חדש: `OrchestratorBrain` |
| `speech/GeminiApi.kt`, `GeminiSpeechToText.kt`, `GeminiTextToSpeech.kt` | `services/…/speech/` | ב-`GeminiTextToSpeech`, `javax.sound` מוחלף ב-`wavOf` |
| `storage/*` | `services/…/storage/` | `MemoryStorage : MemoryStore`, `VoiceprintStorage : VoiceprintStore`. חדש: `FolderDataFiles : DataFiles` |
| `src/main/resources/style-examples.json`, `task-examples.json` | `services/src/main/resources/` | — |
| `Env.kt`, `Main.kt` | `desktopApp/src/main/kotlin/…/` | חדש: `AiWiring.kt`, עם `buildLlms` ו-`speakerRecognizer` שיצאו מ-`AgentRepository` ומ-`AppRepository` |
| `src/main/resources/logback.xml` | `desktopApp/src/main/resources/` | — |

**בדיקות:**

| היום (`src/test/kotlin/…`) | לאן |
|---|---|
| `AppEventsTest`, `AppProcessTest`, `WakeUpProcessTest`, `MicrophoneRepositoryTest`, `RecordingProcessTest`, `VoiceprintRepositoryTest`, `MemoryRepositoryTest`, `SpeechToTextRepositoryTest`, `SaturationTest`, `VoicePitchTest`, `PartyViewModelTest`, `FaceSnapshots` | `shared/src/desktopTest/` |
| `TestDoubles.kt`: `FakeRecognizer`, `recording`, `voiceLike` | `shared/src/desktopTest/…/TestDoubles.kt`. נוספים לו `InMemoryMemoryStore`, `InMemoryVoiceprintStore` ו-`InMemoryDataFiles` |
| `HostOrchestratorTest`, `ExamplesStorageTest`, `MemoryStorageTest`, `GeminiQuotaTest`, `GeminiSpeechToTextTest`, `GeminiTextToSpeechTest` | `services/src/test/` |
| `TestDoubles.kt`: `ScriptedLlm`, `FakeContext` | `services/src/testFixtures/` (plugin `java-test-fixtures`). ככה גם `desktopApp` משתמש בהם |
| `HostProcessTest`, `LiveHostCheck`, `LiveSpeechCheck`, `LiveVoiceprintCheck`, `TestDoubles.kt`: `TestParty` | `desktopApp/src/test/` |
| `src/test/resources/logback-test.xml` | לכל אחד משלושת מקומות הבדיקות |

---

### Task 1: נקודת התחלה נקייה

**Files:** אין קבצים חדשים.

- [ ] **Step 1: לשאול את המשתמש** אם לשמור ב-commit את השינויים שעוד פתוחים: שם המארח ב-`style-examples.json`, ושלושת מסמכי ה-`docs/superpowers/` (שני העיצובים והתוכנית הזו).
- [ ] **Step 2: אחרי אישור, ליצור commit ולפתוח ענף**

```bash
git add -A src docs && git commit -m "Read the host's name from style-examples.json; add the multiplatform design and plan"
git checkout -b refactor/multiplatform
```

- [ ] **Step 3: לוודא שהכל ירוק**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`
Expected: 89 עוברות

---

### Task 2: שלד Gradle, והכלים המשותפים

הקוד הישן ב-`src/` נשאר במקום ונבנה כמו היום. זה שלד בלבד, ולידו ה-primitives שהקוד המשותף יצטרך.

**Files:**
- Modify: `settings.gradle.kts`: `include(":shared", ":services", ":desktopApp")`.
- Modify: `build.gradle.kts` בשורש: מוסיף את ה-plugins של Kotlin Multiplatform ושל אנדרואיד עם `apply false`.
- Create: `shared/build.gradle.kts`:
  - `kotlin { jvm("desktop"); <android target> }`.
  - ב-`commonMain`: coroutines, serialization, Compose Multiplatform, ו-`lifecycle-viewmodel-compose` (אותן קואורדינטות של JetBrains כמו היום).
  - ב-`desktopMain`: `compose.desktop.currentOs`, `slf4j-api`, ו-sherpa-onnx (jvm ו-native linux).
  - `jvmTarget` 21 לפלטפורמת המחשב.
- Create: `services/build.gradle.kts`, `desktopApp/build.gradle.kts`: שלד ריק.
- Create: `shared/src/commonMain/kotlin/com/aigame/platform/Platform.kt`, `Log.kt`; `…/audio/Wav.kt`
- Create: `shared/src/desktopMain/kotlin/com/aigame/platform/Platform.desktop.kt`
- Create: `shared/src/androidMain/kotlin/com/aigame/platform/Platform.android.kt`
- Create: `shared/src/desktopTest/kotlin/com/aigame/PlatformTest.kt`, `WavTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  // com.aigame.platform
  expect fun nowMillis(): Long
  expect fun clockText(epochMillis: Long, seconds: Boolean = true): String   // שעה מקומית: "HH:mm:ss", או "HH:mm" כש-seconds = false
  fun oneDecimal(value: Double): String                                        // כמו "%.1f".format(value)
  fun formatLog(message: String, args: Array<out Any?>): Pair<String, Throwable?>   // כל {} מוחלף בארגומנט. Throwable אחרון שלא קיבל {} מוחזר לחוד
  expect class Log(name: String) {
      fun info(message: String, vararg args: Any?)
      fun warn(message: String, vararg args: Any?)
      fun error(message: String, vararg args: Any?)
  }
  // desktop: עוטף org.slf4j.Logger ומעביר message ו-args כמו שהם. android: formatLog, ואז android.util.Log

  // com.aigame.audio
  fun pcmSamples(wav: ByteArray): Pair<FloatArray, Int>   // דגימות בטווח [-1,1], וקצב הדגימה. PCM 16 ביט. בסטריאו — הערוץ הראשון. מדלג על chunks לא מוכרים
  fun wavOf(pcm16: ByteArray, sampleRate: Int, channels: Int = 1): ByteArray   // עוטף PCM בכותרת RIFF/WAVE
  ```

- [ ] **Step 1: לכתוב בדיקות נכשלות**

```kotlin
// PlatformTest
@Test fun `one decimal - like the old format`() { assertEquals("2.0", oneDecimal(2.04)); assertEquals("3.1", oneDecimal(3.06)); assertEquals("5.0", oneDecimal(5.0)) }
@Test fun `clock text is local time`() {
    val at = 1_765_000_000_000L
    assertEquals(DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(at)), clockText(at))
    assertEquals(DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(at)), clockText(at, seconds = false))
}
@Test fun `log arguments fill the braces - a trailing exception is kept apart`() {
    val e = IllegalStateException("x")
    assertEquals("a 1 b 2" to null, formatLog("a {} b {}", arrayOf(1, 2)))
    assertEquals("נכשל: z" to e, formatLog("נכשל: {}", arrayOf("z", e)))
}
// WavTest — הקבצים לבדיקה נבנים עם javax.sound, בתוך הבדיקה
@Test fun `reads the same samples as javax sound`()     // WAV של 0.5 שניות בגל סינוס, 16kHz: הדגימות שווות למה ש-AudioSystem מפענח, בהפרש של עד 1e-4, וגם הקצב שווה
@Test fun `a wav with an extra chunk is read`()         // אותו WAV, עם chunk בשם LIST של 10 בתים לפני data: אותן דגימות
@Test fun `wavOf round trip`()                          // pcmSamples(wavOf(pcm, 24000)) מחזיר קצב 24000 ואת אותן דגימות
```

- [ ] **Step 2: להריץ ולראות שזה נכשל**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :shared:desktopTest`
Expected: שגיאת קומפילציה, `Unresolved reference` ל-`oneDecimal`, `clockText`, `formatLog` ו-`pcmSamples`.

- [ ] **Step 3: לכתוב את ה-primitives,** ואת שני ה-`actual`: במחשב ובאנדרואיד.

- [ ] **Step 4: להריץ ולראות שעובר**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :shared:desktopTest :shared:<משימת הקומפילציה של אנדרואיד> test`
Expected:
- 6 הבדיקות החדשות עוברות.
- הקומפילציה של אנדרואיד עוברת.
- 89 הבדיקות של הפרויקט הישן עוברות.

שם משימת הקומפילציה של אנדרואיד תלוי ב-plugin שנבחר. רואים אותו ב-`./gradlew :shared:tasks --all | grep -i android`, ורושמים ביומן.

- [ ] **Step 5: commit**

```bash
git add settings.gradle.kts build.gradle.kts shared services desktopApp
git commit -m "Add the multiplatform skeleton and the shared platform tools"
```

---

### Task 3: המעבר

כל הקוד עובר לפי מפת הקבצים. הבנייה ירוקה שוב רק בסוף המשימה.

**Files:** כל מה שבמפת הקבצים. בנוסף:
- Create: `shared/…/brain/Brain.kt`
- Create: `services/…/orchestrator/OrchestratorBrain.kt`
- Create: `services/…/storage/FolderDataFiles.kt`
- Create: `desktopApp/…/AiWiring.kt`
- Create: `shared/src/desktopTest/…/AgentRepositoryTest.kt`
- Create: `services/src/test/…/OrchestratorBrainTest.kt`
- Delete: `src/` (מה שנשאר אחרי ה-`git mv`)
- Modify: `build.gradle.kts` בשורש, שנשאר רק עם ה-plugins (`apply false`).

**Interfaces:**
- Consumes: `Log`, `nowMillis`, `clockText`, `oneDecimal`, `pcmSamples`, `wavOf` (משימה 2)
- Produces:
  ```kotlin
  // shared/commonMain — com.aigame.brain
  interface AgentMemory {
      val memory: HostMemoryState
      fun addPlayer(player: Player); fun addTask(task: Task)
      fun grantAbility(player: String, ability: Ability); fun useAbility(player: String, ability: Ability): Boolean
  }
  sealed interface BrainError { data object Refused : BrainError; data object Slow : BrainError; data class Failed(val message: String) : BrainError }
  class BrainException(val error: BrainError) : Exception()
  interface Brain {
      val isConfigured: Boolean
      suspend fun think(input: HostInput, memory: AgentMemory): HostOutput   // נכשל — BrainException. ביטול עובר הלאה כמו שהוא
      suspend fun profile(name: String, memory: AgentMemory)                 // אותו דבר
  }
  // shared/commonMain — stores
  interface MemoryStore { fun load(): HostMemoryState; fun savePlayers(players: Collection<Player>); fun saveClock(clock: PartyClock) }
  interface VoiceprintStore { fun load(): Map<String, List<Float>>; fun save(voiceprints: Map<String, List<Float>>) }
  interface DataFiles { fun exists(name: String): Boolean; fun read(name: String): ByteArray?; fun write(name: String, bytes: ByteArray) }   // name יחסי, למשל "fillers/0.wav"
  // shared/commonMain — הרפוזיטורים
  class AgentRepository(stateManager: AppStateManager, brain: Brain)   // think(input, memory) ו-profile(name, memory) עם אותם משפטי גיבוי כמו היום
  class MemoryRepository(stateManager: AppStateManager, store: MemoryStore, now: () -> Long = ::nowMillis)
  class VoiceprintRepository(stateManager: AppStateManager, recognizer: SpeakerRecognizer, store: VoiceprintStore)
  class FillerRepository(tts: TextToSpeech, files: DataFiles, random: Random = Random.Default)   // "fillers/$prefix$i.wav"
  class MicrophoneRepository(stateManager: AppStateManager, files: DataFiles)                   // "last-recording.wav"
  class AppRepository(appStateManager: AppStateManager, brain: Brain, stt: SpeechToText, tts: TextToSpeech,
                      recognizer: SpeakerRecognizer, memoryStore: MemoryStore, voiceprintStore: VoiceprintStore,
                      files: DataFiles, hostName: String)
  // services
  interface HostOrchestratorContext : AgentMemory { val llms: Llms; val examples: HostExamples }
  class OrchestratorBrain(llms: Llms, examples: HostExamples) : Brain
  // מיפוי: TimeoutCancellationException → Slow. LlmNonFatalException → Refused. LlmSendException → Failed(errorMessage)
  class FolderDataFiles(dir: Path) : DataFiles   // write יוצר את תיקיות האב
  // desktopApp
  class DesktopServices(val brain: Brain, val stt: SpeechToText, val tts: TextToSpeech, val recognizer: SpeakerRecognizer,
                        val memoryStore: MemoryStore, val voiceprintStore: VoiceprintStore, val files: DataFiles, val hostName: String)
  object AiWiring { fun build(): DesktopServices }   // מה-.env, בדיוק כמו היום: Llms ו-OrchestratorBrain, Gemini או NoX, sherpa או NoSpeakerRecognizer,
                                                      // stores ו-files ב-PARTY_DATA_DIR (ברירת מחדל data/), hostName מ-ExamplesStorage
  // Main: val app = AppRepository(stateManager, s.brain, s.stt, s.tts, s.recognizer, s.memoryStore, s.voiceprintStore, s.files, s.hostName)
  ```
- `AgentRepository` נשאר במקום שבו המשפטים קבועים: `NO_BRAIN`, `BROKEN_BRAIN`, `SLOW_BRAIN`, `REFUSED`. הוא מעדכן את `brainError`: מנקה אותו אחרי הצלחה, ושם את ההודעה כשהשגיאה היא `Failed`.
- `HostProcess` מממש את `AgentMemory` (במקום `HostAgentContext`) וקורא ל-`agent.think(input, memory)`.
- `isBrainConfigured`, `isSpeechRecognitionConfigured` ו-`isVoiceprintConfigured` מתעדכנים ב-init של `AppRepository`, מה-interfaces שהוא קיבל.

- [ ] **Step 1: לכתוב בדיקות נכשלות חדשות**

```kotlin
// AgentRepositoryTest (shared/desktopTest), עם FakeBrain בתוך הקובץ
@Test fun `no brain - says so, without calling it`()
@Test fun `the brain failed - a fixed line, and the error on the screen`()   // Failed("boom"): המשפט מכיל "המוח שלי נתקע", ו-brainError == "boom"
@Test fun `a slow or refused brain - its own line, no error on the screen`()
@Test fun `success clears the old error`()
// OrchestratorBrainTest (services/test)
@Test fun `a send failure becomes Failed with its message`()   // ScriptedLlm שזורק LlmSendException
@Test fun `cancellation is not turned into a brain error`()    // think בתוך job שמבוטל: נזרק CancellationException ולא BrainException
```

- [ ] **Step 2: להזיז את הקבצים** עם `git mv`, לפי מפת הקבצים, כולל הבדיקות וה-resources. מפצלים את `TestDoubles.kt`, את `HostTurn.kt` ואת שני קובצי ה-devices.
- [ ] **Step 3: `brain/`:** `Brain.kt` חדש. `AgentRepository` עובר ל-`Brain`, ו-`HostProcess` עובר ל-`AgentMemory`. ב-`services`: `OrchestratorBrain`, ו-`HostOrchestratorContext : AgentMemory`.
- [ ] **Step 4: stores ו-files:** ה-interfaces ב-common. ב-`services`, `MemoryStorage` ו-`VoiceprintStorage` מממשים אותם. `FolderDataFiles` חדש. `FillerRepository` ו-`MicrophoneRepository` עוברים ל-`DataFiles`.
- [ ] **Step 5: להחליף את מה שעובד רק ב-JVM ב-common:**
  - `LoggerFactory.getLogger("X")` הופך ל-`Log("X")`.
  - `System.currentTimeMillis` הופך ל-`nowMillis`.
  - `java.time` הופך ל-`clockText`.
  - `"%.1f".format` הופך ל-`oneDecimal`.
  - `javax.sound` הופך ל-`pcmSamples` ול-`wavOf`.
- [ ] **Step 6: `AppRepository`** מקבל את השירותים ב-constructor. `AiWiring` ו-`Main` ב-`desktopApp`.
  - ב-`desktopApp/build.gradle.kts`: `compose.desktop.application`, עם `mainClass = "com.aigame.MainKt"`, אותו `jvmArgs`, ו-`workingDir = rootProject.projectDir` למשימת ה-`run`.
  - `TestParty` נבנה מחדש מעל `AppRepository` ו-`HostProcess`, עם `OrchestratorBrain(Llms(claude = llm), HostExamples())`.
- [ ] **Step 7: הבדיקות שבדקו קבצים עוברות ל-stores ול-`DataFiles` המזויפים:**
  - ב-`WakeUpProcessTest`: "המועד בקובץ" הופך ל-"המועד ב-store".
  - ב-`MemoryRepositoryTest`.
  - ב-`VoiceprintRepositoryTest`.
  - ב-`RecordingProcessTest`: "ההקלטה נשמרה" הופך לבדיקה ש-`write("last-recording.wav")` נקרא. בבדיקה "הקלטה שנכשלת", `DataFiles` מזויף זורק ב-`write`.
- [ ] **Step 8: למחוק את מה שנשאר ב-`src/`,** ולצמצם את `build.gradle.kts` בשורש ל-plugins בלבד.
- [ ] **Step 9: לבנות ולהריץ הכל**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test :shared:<משימת הקומפילציה של אנדרואיד>`
Expected:
- כל הבדיקות עוברות. הסכום הוא 89 + 6 (משימה 2) + 6 (כאן) = 101.
- כל שם של בדיקה שהייתה לפני המעבר עדיין קיים.

Run: `grep -rn "import java\.\|import javax\.\|org.slf4j" shared/src/commonMain`
Expected: אין תוצאות

- [ ] **Step 10: commit**

```bash
git add -A && git commit -m "Move to Kotlin Multiplatform: shared, services and desktopApp"
```

---

### Task 4: תיעוד, והרצה אמיתית

**Files:**
- Modify: `CLAUDE.md`:
  - טבלת השכבות מוסיפה עמודה של מודול.
  - "מי רשאי לקרוא למי": `commonMain` לא מכיר את `services`. `desktopApp` הוא המקום היחיד שבונה שירותים.
  - פרק חדש, "Multiplatform": מה מותר ב-common, ואיפה יושבים ה-`expect/actual`.
- Modify: `README.md`:
  - "הרצה": `./gradlew :desktopApp:run`.
  - "הארכיטקטורה" ו"מבנה": המודולים.
  - הדוגמאות נמצאות עכשיו ב-`services/src/main/resources/`.

- [ ] **Step 1: לעדכן את `CLAUDE.md` ואת ה-README**
- [ ] **Step 2: הרצה אמיתית, יחד עם המשתמש**

Run: `WAKE_MIN_MINUTES=1 WAKE_MAX_MINUTES=1 JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :desktopApp:run`

Expected:
- ב-`logs/ai-game.log` מופיעות השורות "נטענו … הגדרות מ-.env" ו-"הזיכרון נטען: 9 שחקנים". זה ה-Review Focus 1.
- המשתמש מוודא חמישה דברים:
  1. להחזיק רווח ולדבר: הוא עונה.
  2. ללחוץ F1 ולהקליד: הוא עונה.
  3. הוא קם לבד אחרי דקה של שקט.
  4. איתחול של טביעת קול עובד.
  5. סגירה עוברת בלי חריגה.
- [ ] **Step 3: commit**

```bash
git add CLAUDE.md README.md && git commit -m "Document the multiplatform layout"
```

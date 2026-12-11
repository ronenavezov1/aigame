# סידור הקוד לפי כללי הארכיטקטורה — תוכנית

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** להביא את הקוד למצב שבו הוא עומד בכל הכללים שב-`CLAUDE.md`, בלי לשנות שום דבר שהשחקנים רואים או שומעים.

**Architecture:** ל-StateManager יהיו שני צדדים, אחד לקריאה (`AppStates`) ואחד לכתיבה (`AppStateManager`), והאירועים יעברו למחלקה משלהם (`AppEvents`). כל מה שרץ ברקע יעבור לתיקייה חדשה, `process/`: מחלקת בסיס `AppProcess` עם `start()`/`stop()`, ומעליה `WakeUpProcess`, `RecordingProcess` ו-`HostProcess`. הרפוזיטורים יהיו פסיביים: בלי scope, ובלי לקרוא אחד לשני. `Main` בונה את התהליכים ומפעיל אותם.

**Tech Stack:** Kotlin 2.4.21, kotlinx-coroutines 1.11.0, Compose Desktop, kotlin.test + kotlinx-coroutines-test.

**Spec:** `CLAUDE.md` (כללי הארכיטקטורה, אושרו ב-2026-12-11).

## Global Constraints

- **קצב:** משימה אחת בכל פעם. בסוף כל משימה עוצרים, מסבירים למשתמש בעברית מה השתנה, ומחכים לאישור לפני המשימה הבאה.
- **ההתנהגות לא משתנה:** כל 73 הבדיקות הקיימות ממשיכות לעבור. מותר להעביר בדיקה לקובץ אחר או לשנות את השם שלה, אבל לא לוותר עליה.
- **אין תלויות חדשות** ב-`build.gradle.kts`.
- **הרצת הבדיקות:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`. אם `:jar` נכשל עם `Entry logback.xml is a duplicate`, זה קובץ ישן שנשאר ב-`build/classes`. מריצים `./gradlew clean test`.
- **סגנון:** כל ההערות בקוד בעברית, באותו סגנון כמו היום (כותרת `// ====` בראש הקובץ). שמות הבדיקות באנגלית בתוך backticks, כמו היום.
- **מדיניות לכל אירוע:** כל `MutableSharedFlow` חדש מקבל בהערה את ההחלטה: replay, באפר, ומה קורה כשהבאפר מלא, ולמה (כלל מ-`CLAUDE.md`).
- **commit:** רק אחרי שהמשתמש אישר את המשימה.

## Review Focus

1. **אירוע שנשלח לפני שהתהליך התחיל להאזין הולך לאיבוד.** `start()` צריך להירשם לאירועים לפני שהוא חוזר. כך `Main` יכול להפעיל אותו ולשלוח מיד. הבדיקה: משימה 2 (`AppProcessTest`). בנוסף, בדיקות המארח הקיימות כבר קוראות ל-`hear` מיד אחרי ש-`TestParty` נבנה, ולכן הן ייכשלו אם ההרשמה תאחר.
2. **אם הטיפול בהקלטה אחת זורק חריגה, הלולאה של `RecordingProcess` מתה, `isUnderstanding` נשאר `true` והכפתור ננעל עד סוף הערב.** הבדיקה: משימה 3 (`a recording that fails does not lock the button`).
3. **שתי הקלטות ברצף לא אמורות ללכת לאיבוד**, כי באפר ההקלטות לא זורק כל עוד הוא לא מלא. הבדיקה: משימה 3 (`two recordings back to back - both are handled`).
4. **סגירה באמצע תור של המארח:** `stop()` צריך לבטל את מה שרץ, ו-`CancellationException` לא אמורה להיבלע ב-`catch (e: Exception)`. הבדיקה: משימה 5 (`stop in the middle of a turn - nothing more is said`).
5. **אחרי `stop()` השעון המעורר לא מצלצל יותר.** הבדיקה: משימה 2 (`after stop - the clock does not ring`).

---

## מבנה הקבצים בסוף

```
state/
  AppStates.kt            חדש — interface לקריאה: ה-StateFlows ו-events
  AppEvents.kt            חדש — AppEventFlows (קריאה) ו-AppEvents (כתיבה)
  AppStateManager.kt      מממש AppStates. בלי האירועים
process/                  חדש
  AppProcess.kt           מחלקת בסיס: start() / stop()
  WakeUpProcess.kt        היה repository/WakeUpRepository.kt
  RecordingProcess.kt     עיבוד ההקלטה: מי דיבר, מה אמר, ושליחת האירוע
  HostProcess.kt          הלולאה של המארח: אירוע → מוח → קול. ער / ישן
repository/
  SpeechToTextRepository.kt   חדש — הקלטה → טקסט
  MicrophoneRepository.kt     דק: הכפתור, ושליחת "יש הקלטה"
  HostRepository.kt           דק: hear, wakeNow, speechFinished
  AgentRepository.kt          מקבל את ה-context מבחוץ, ולא מכיר את MemoryRepository
  AppRepository.kt            מקבל את AppStateManager מ-Main. בלי scope
Main.kt                   בונה AppStateManager, AppRepository והתהליכים. מפעיל ועוצר
```

---

### Task 1: שני צדדים ל-StateManager, והאירועים במחלקה משלהם

**Files:**
- Create: `src/main/kotlin/com/aigame/state/AppStates.kt`
- Create: `src/main/kotlin/com/aigame/state/AppEvents.kt`
- Create: `src/test/kotlin/com/aigame/AppEventsTest.kt`
- Modify: `src/main/kotlin/com/aigame/state/AppStateManager.kt`
- Modify (שינוי בשם הקריאה בלבד): `repository/HostRepository.kt`, `repository/WakeUpRepository.kt`, `repository/MicrophoneRepository.kt`, `repository/AppRepository.kt`, `viewmodel/PartyViewModel.kt`, ובבדיקות: `HostRepositoryTest.kt`, `MicrophoneRepositoryTest.kt`, `WakeUpRepositoryTest.kt`, `LiveHostCheck.kt`

**Interfaces:**
- Produces:
  ```kotlin
  interface AppStates {
      val hostMemoryState: StateFlow<HostMemoryState>
      val hostState: StateFlow<HostState>
      val microphoneState: StateFlow<MicrophoneState>
      val voiceprintState: StateFlow<VoiceprintState>
      val environmentState: StateFlow<EnvironmentState>
      val events: AppEventFlows
  }
  interface AppEventFlows { val hostEvents: SharedFlow<HostEvent> }
  class AppEvents : AppEventFlows { fun addHostEvent(event: HostEvent) }
  class AppStateManager : AppStates { override val events: AppEvents /* + כל ה-updateX של היום */ }
  // AppRepository: val states: AppStates   (במקום val appStateManager הציבורי)
  ```
- המדיניות של `hostEvents` עוברת כמו שהיא, עם ההערות: replay 0, באפר 50, `DROP_OLDEST`.

- [ ] **Step 1: לכתוב בדיקות נכשלות ב-`AppEventsTest`**

```kotlin
@Test fun `an event reaches whoever listens`() = runTest {
    val events = AppEvents(); val got = mutableListOf<HostEvent>()
    backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { events.hostEvents.collect { got += it } }
    events.addHostEvent(HostEvent.WakeUp); runCurrent()
    assertEquals(listOf<HostEvent>(HostEvent.WakeUp), got)
}
@Test fun `an event with no listener is lost - that is why processes start first`() = runTest {
    val events = AppEvents()
    events.addHostEvent(HostEvent.WakeUp)
    val got = mutableListOf<HostEvent>()
    backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { events.hostEvents.collect { got += it } }
    runCurrent()
    assertTrue(got.isEmpty())
}
```

- [ ] **Step 2: להריץ ולראות שזה נכשל**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test --tests '*AppEventsTest*'`
Expected: שגיאת קומפילציה, `Unresolved reference: AppEvents`

- [ ] **Step 3: לכתוב את `AppStates`, `AppEventFlows`, `AppEvents`, ולהעביר את `AppStateManager` לממש את `AppStates`**

ב-`AppStateManager` יוצאים `_hostEventFlow`, `hostEventFlow` ו-`addHostEvent`, ונכנס `override val events = AppEvents()`. כל קריאה ל-`addHostEvent(x)` הופכת ל-`events.addHostEvent(x)`, וכל `hostEventFlow` הופך ל-`events.hostEvents`. ב-`AppRepository` הפרמטר `appStateManager` נהיה `private`, ונוסף `val states: AppStates get() = appStateManager`. ב-`PartyViewModel` הקריאה `appRepository.appStateManager` הופכת ל-`appRepository.states`.

- [ ] **Step 4: להריץ את כל הבדיקות**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`
Expected: 75 בדיקות עוברות (73 + 2)

- [ ] **Step 5: לעדכן את `CLAUDE.md`, לעצור, להסביר למשתמש, ולבצע commit רק אחרי אישור**

מ"עדיין לא לפי הכללים" נמחקות השורות של `AppStateManager` ושל `PartyViewModel`.

```bash
git add -A src CLAUDE.md && git commit -m "state: read-only AppStates and a separate AppEvents class"
```

---

### Task 2: `AppProcess`, ו-`WakeUpProcess` במקום `WakeUpRepository`

**Files:**
- Create: `src/main/kotlin/com/aigame/process/AppProcess.kt`
- Create: `src/main/kotlin/com/aigame/process/WakeUpProcess.kt` (התוכן של `WakeUpRepository.kt`, כולל `WakeSchedule`)
- Delete: `src/main/kotlin/com/aigame/repository/WakeUpRepository.kt`
- Create: `src/test/kotlin/com/aigame/AppProcessTest.kt`
- Rename: `WakeUpRepositoryTest.kt` → `WakeUpProcessTest.kt`
- Modify: `repository/AppRepository.kt`, `Main.kt`, `HostRepositoryTest.kt` (הבדיקה הראשונה), `CLAUDE.md`

**Interfaces:**
- Consumes: `AppStateManager.events.addHostEvent` (משימה 1)
- Produces:
  ```kotlin
  abstract class AppProcess(scope: CoroutineScope) {
      fun start()   // מריץ את onStart בתוך Job בן של scope. כשהיא חוזרת — מי שנרשם ב-UNDISPATCHED כבר מאזין. start שני בלי stop → IllegalStateException
      fun stop()    // מבטל כל מה שהתהליך הפעיל. ה-scope עצמו נשאר חי. stop בלי start — לא עושה כלום
      protected abstract fun CoroutineScope.onStart()   // כאן מפעילים את הלולאות. מי שמאזין לאירועים — CoroutineStart.UNDISPATCHED
  }
  class WakeUpProcess(scope: CoroutineScope, stateManager: AppStateManager, memory: MemoryRepository,
                      schedule: WakeSchedule, random: Random = Random.Default) : AppProcess(scope)
  data class WakeSchedule(val minMs: Long, val maxMs: Long) { companion object { fun fromEnv(): WakeSchedule } }
  // fromEnv: WAKE_MIN_MINUTES (ברירת מחדל 5), WAKE_MAX_MINUTES (ברירת מחדל 10, לפחות כמו המינימום) — מה שיש היום ב-AppRepository
  // class AppRepository(appStateManager: AppStateManager)   — בונה הכל ב-init (בגוף המחלקה), בלי create. לא בונה AppStateManager ולא את השעון
  ```

- [ ] **Step 1: לכתוב בדיקות נכשלות ב-`AppProcessTest`**

תהליך לדוגמה בתוך קובץ הבדיקה: מאזין עם `UNDISPATCHED` ל-`MutableSharedFlow<Int>(extraBufferCapacity = 1)` וסופר כמה ערכים קיבל.
- `start - it already listens when start returns`: `start()`, ומיד `tryEmit(1)` ו-`runCurrent()` → הספירה 1
- `stop - stops listening, and the scope lives on`: `start()`, `stop()`, `tryEmit(1)`, `runCurrent()` → הספירה 0, ו-`backgroundScope.isActive`
- `start twice - fails`: `assertFailsWith<IllegalStateException> { start(); start() }`

ב-`WakeUpProcessTest` (אחרי שינוי השם מ-`WakeUpRepositoryTest`) מוסיפים בדיקה:
- `after stop - the clock does not ring`: `clockOfOneMinute()`, `stop()`, `advanceTimeBy(120_000)` → `rang.isEmpty()`

- [ ] **Step 2: להריץ ולראות שזה נכשל**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test --tests '*AppProcessTest*' --tests '*WakeUpProcessTest*'`
Expected: שגיאת קומפילציה, `Unresolved reference: AppProcess`

- [ ] **Step 3: לכתוב את `AppProcess` ולהעביר את השעון ל-`WakeUpProcess`**

`ringOnSchedule()` עובר כמו שהוא, ו-`onStart` מפעיל אותו. `AppRepository` מקבל את `appStateManager` ב-constructor ובונה הכל בגוף המחלקה, בלי `create`. הוא מפסיק לבנות את השעון ולקרוא ל-Env בשבילו. ב-`Main` בונים את `AppStateManager`, אחר כך את `AppRepository(stateManager)`, ואחר כך `scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)` ואת `WakeUpProcess(scope, stateManager, app.memory, WakeSchedule.fromEnv())`. קוראים ל-`start()` לפני `application { }`. ה-shutdown hook קורא ל-`wakeUp.stop()` ואחר כך ל-`app.close()`. שורת הלוג "מוכן. מתעורר לבד אחרי…" עוברת ל-`Main`.

- [ ] **Step 4: להריץ את כל הבדיקות**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`
Expected: 79 בדיקות עוברות (75 + 3 + 1)

- [ ] **Step 5: לעדכן את `CLAUDE.md`, לעצור, להסביר, ולבצע commit אחרי אישור**

ב-`CLAUDE.md`, בפרק "AppRepository ו-Main", השורה של `AppRepository` משתנה לזו: "מקבל את `AppStateManager` מ-`Main`. ב-init בונה את הרפוזיטורים וטוען אותם מהדיסק (`load()`), ואחרי זה לא קורא לאף אחד מהם." `Main` בונה את `AppStateManager`, כי הוא צריך את צד הכתיבה בשביל התהליכים. מ"עדיין לא לפי הכללים" נמחקת השורה של `WakeUpRepository`.

```bash
git add -A src CLAUDE.md && git commit -m "process: AppProcess base, WakeUpProcess started by Main"
```

---

### Task 3: ההקלטה עוברת ל-`RecordingProcess`

**Files:**
- Create: `src/main/kotlin/com/aigame/repository/SpeechToTextRepository.kt`
- Create: `src/main/kotlin/com/aigame/process/RecordingProcess.kt`
- Modify: `state/AppEvents.kt`, `repository/MicrophoneRepository.kt`, `repository/AppRepository.kt`, `Main.kt`, `CLAUDE.md`
- Create: `src/test/kotlin/com/aigame/RecordingProcessTest.kt`
- Modify: `src/test/kotlin/com/aigame/MicrophoneRepositoryTest.kt`

**Interfaces:**
- Consumes: `AppProcess` (משימה 2), `AppEvents` (משימה 1)
- Produces:
  ```kotlin
  // AppEventFlows / AppEvents:
  val recordings: SharedFlow<ByteArray>      // replay 0, באפר 10, DROP_OLDEST — הכפתור נעול בזמן עיבוד, אז בפועל מחכה לכל היותר אחת
  fun addRecording(wav: ByteArray)

  class SpeechToTextRepository(stateManager: AppStates, stt: SpeechToText) {
      val isConfigured: Boolean
      suspend fun transcribe(wav: ByteArray): String?   // לא מוגדר → null. רמזים: שמות מי שנוכח + HOST_NAME. חריגה (לא ביטול) → לוג ו-null
  }
  class MicrophoneRepository(stateManager: AppStateManager, dataDir: Path) {
      fun startListening(); fun microphoneUnavailable()          // כמו היום
      fun stopListening(recording: ByteArray?)   // isListening=false, isUnderstanding = recording != null, ואם יש הקלטה — events.addRecording
      fun inspect(wav: ByteArray)                // שומר last-recording.wav, ובודק רוויה → EnvironmentState
      fun finishedUnderstanding()                // isUnderstanding = false
  }
  class RecordingProcess(scope: CoroutineScope, stateManager: AppStateManager, microphone: MicrophoneRepository,
                         speech: SpeechToTextRepository, voiceprints: VoiceprintRepository) : AppProcess(scope)
  // AppRepository חושף: val speech: SpeechToTextRepository
  ```
- התנהגות `RecordingProcess`, הקלטה אחרי הקלטה: `microphone.inspect`, ואז אחד מהשניים:
  - אם יש `enrolling`, קוראים ל-`voiceprints.enroll`.
  - אחרת קוראים ל-`identify` ול-`transcribe`, כותבים את שורת הלוג של היום, ושולחים `Heard` או `Misheard`.

  חריגה בהקלטה אחת נרשמת בלוג, והלולאה ממשיכה. `finishedUnderstanding()` נקרא תמיד, בתוך `finally`. הפונקציה `describe(wav)` עוברת ל-`RecordingProcess.kt` כפונקציה פרטית.

- [ ] **Step 1: לכתוב בדיקות נכשלות**

ב-`MicrophoneRepositoryTest` (נכתב מחדש):
- `releasing the button with a recording - sends it on, and shows thinking`: `startListening()`, ואז `stopListening(byteArrayOf(1,2,3))` → אירוע אחד ב-`events.recordings`, `isUnderstanding == true`, `isListening == false`
- `a press too short for a sentence - nothing is sent`: `stopListening(null)` → אין אירוע, `isUnderstanding == false`
- `screen without a microphone - shown as missing` (עוברת כמו שהיא)

ב-`RecordingProcessTest`: ארבע הבדיקות שהיו ב-`MicrophoneRepositoryTest` עוברות לכאן כמו שהן (misheard, heard + speaker, enrollment, saturation), כשהתהליך מופעל עם `backgroundScope`. מוסיפים:
- `after a recording is handled - the button is free again`: → `isUnderstanding == false`
- `a recording that fails does not lock the button`: `dataDir` הוא קובץ ולא תיקייה, ולכן `inspect` זורק. שתי הקלטות, כל אחת עם `startListening()` ו-`stopListening(...)` ואחריהן `runCurrent()` → אחרי כל אחת `isUnderstanding == false`. ההקלטה השנייה מוכיחה שהלולאה עדיין חיה: אם היא מתה, אף אחד לא מחזיר את הדגל ל-false.
- `two recordings back to back - both are handled`: פעמיים `startListening()` ו-`stopListening(...)`, בלי `runCurrent` ביניהן (בלי `startListening`, ה-`stopListening` השני לא עושה כלום) → שני `Misheard`

- [ ] **Step 2: להריץ ולראות שזה נכשל**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test --tests '*RecordingProcessTest*' --tests '*MicrophoneRepositoryTest*'`
Expected: שגיאת קומפילציה, `Unresolved reference: RecordingProcess`

- [ ] **Step 3: לפצל את `MicrophoneRepository` ל-`MicrophoneRepository` + `SpeechToTextRepository` + `RecordingProcess`**

ב-`AppRepository` בונים `SpeechToTextRepository(appStateManager, stt)` ו-`MicrophoneRepository(appStateManager, dataDir)`, בלי scope ובלי voiceprints. ב-`Main` בונים `RecordingProcess`, מפעילים אותו לפני `WakeUpProcess`, וב-shutdown hook עוצרים אותו.

- [ ] **Step 4: להריץ את כל הבדיקות**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`
Expected: 84 בדיקות עוברות (79 − 5 שהיו במיקרופון + 3 במיקרופון + 7 בתהליך)

- [ ] **Step 5: לעדכן את `CLAUDE.md`, לעצור, להסביר, ולבצע commit אחרי אישור**

מ"עדיין לא לפי הכללים" נמחקת השורה של `MicrophoneRepository`.

```bash
git add -A src CLAUDE.md && git commit -m "process: RecordingProcess handles recordings; microphone repository is passive"
```

---

### Task 4: `AgentRepository` מפסיק לקרוא ל-`MemoryRepository`

**Files:**
- Modify: `repository/AgentRepository.kt`, `repository/HostRepository.kt`, `repository/AppRepository.kt`, `CLAUDE.md`
- Modify (חיווט בלבד): `src/test/kotlin/com/aigame/TestDoubles.kt` (`TestParty`), `src/test/kotlin/com/aigame/LiveHostCheck.kt`

**Interfaces:**
- Produces:
  ```kotlin
  class AgentRepository(stateManager: AppStateManager, val llms: Llms = buildLlms(), val examples: HostExamples = ExamplesStorage.load()) {
      val isConfigured: Boolean
      suspend fun think(input: HostInput, context: HostOrchestratorContext): HostOutput   // אותו טיפול בשגיאות כמו היום
      suspend fun profile(name: String, context: HostOrchestratorContext)
  }
  // ב-HostRepository.kt, פרטי. במשימה 5 הוא עובר ל-HostProcess.kt:
  private class HostAgentContext(states: AppStates, agent: AgentRepository, memory: MemoryRepository) : HostOrchestratorContext
  // llms ו-examples מגיעים מ-agent. memory = states.hostMemoryState.value (תמיד העדכני). addPlayer, addTask, grantAbility, useAbility → MemoryRepository
  ```

- [ ] **Step 1: לוודא שהבדיקות הקיימות מכסות את מה שזז**

אין בדיקה חדשה. המשימה מזיזה קוד בלבד, והבדיקות הקיימות של המארח כבר בודקות כל פעולה של ה-context, כולל השמירה לדיסק:
- `guest introduces herself` בודקת את `addPlayer`.
- `a task reaches every player` בודקת את `addTask`.
- `a prize stays with the player` בודקת את `grantAbility` ואת `useAbility`.
- `after an identified player talks` בודקת את `profile`.

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test --tests '*HostRepositoryTest*'`
Expected: PASS (נקודת המוצא)

- [ ] **Step 2: להעביר את ה-context מ-`AgentRepository` ל-`HostAgentContext` שבתוך `HostRepository.kt`**

`HostRepository` בונה context אחד בבנייה ומעביר אותו ל-`think` ול-`profile`. ב-`AppRepository`, ב-`TestParty` וב-`LiveHostCheck` הבנייה הופכת ל-`AgentRepository(appStateManager, ...)`, בלי `memoryRepository`.

- [ ] **Step 3: להריץ את כל הבדיקות**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`
Expected: 84 בדיקות עוברות

- [ ] **Step 4: לעדכן את `CLAUDE.md`, לעצור, להסביר, ולבצע commit אחרי אישור**

מ"עדיין לא לפי הכללים" נמחקת השורה של `AgentRepository`.

```bash
git add -A src CLAUDE.md && git commit -m "agent: AgentRepository takes the orchestrator context instead of building it"
```

---

### Task 5: `HostProcess`, ו-`HostRepository` נהיה דק

**Files:**
- Create: `src/main/kotlin/com/aigame/process/HostProcess.kt` (הלולאות של `HostRepository`, יחד עם `HostAgentContext`)
- Modify: `repository/HostRepository.kt`, `repository/AppRepository.kt`, `Main.kt`, `CLAUDE.md`
- Rename: `HostRepositoryTest.kt` → `HostProcessTest.kt`
- Modify: `src/test/kotlin/com/aigame/TestDoubles.kt` (`TestParty`), `src/test/kotlin/com/aigame/LiveHostCheck.kt`

**Interfaces:**
- Consumes: `AppProcess` (משימה 2), `AgentRepository.think/profile(…, context)` (משימה 4)
- Produces:
  ```kotlin
  class HostRepository(stateManager: AppStateManager) {
      fun hear(text: String); fun wakeNow(); fun speechFinished()     // כמו היום
  }
  class HostProcess(scope: CoroutineScope, stateManager: AppStateManager, host: HostRepository, agent: AgentRepository,
                    memory: MemoryRepository, voice: VoiceRepository, fillers: FillerRepository,
                    random: Random = Random.Default) : AppProcess(scope)
  // onStart: הלולאה של האירועים (UNDISPATCHED), ער/ישן, ו-fillers.prepare()
  // profile רץ ברקע בתוך התהליך, כך ש-stop() מבטל גם אותו, והוא לא מעכב את התשובה
  // AppRepository: בלי scope. חושף את agent, voice ו-fillers בשביל Main. close() לא עושה כלום (אין מה לסגור), עם הערה שאומרת את זה
  // TestParty: val host: HostRepository, val process: HostProcess (כבר אחרי start)
  ```

- [ ] **Step 1: לכתוב בדיקות נכשלות ב-`HostProcessTest`**

אחרי שינוי השם, כל הבדיקות הקיימות נשארות. רובן קוראות ל-`hear` מיד אחרי ש-`TestParty` נבנה, ולכן הן כבר בודקות שההרשמה קורית בתוך `start()`. מוסיפים שתיים:
- `after stop - heard events are not handled`: `party.process.stop()`, ואז `hear` ו-`advanceUntilIdle()` → `llm.seen.isEmpty()`
- `stop in the middle of a turn - nothing more is said`: בתוך הבדיקה מחלקה קטנה שמממשת `LlmClient`, וה-`sendMessage` שלה עושה `delay(10_000)` לפני שהיא עונה. את `ScriptedLlm` אי אפשר להשהות, כי התסריט שלו לא `suspend`. `hear`, ואז `advanceTimeBy(1_000)`, `stop()`, `advanceUntilIdle()` → `spoken.isEmpty()`

- [ ] **Step 2: להריץ ולראות שזה נכשל**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test --tests '*HostProcessTest*'`
Expected: שגיאת קומפילציה, `Unresolved reference: HostProcess`

- [ ] **Step 3: להעביר את הלולאות ל-`HostProcess`, ולהשאיר ב-`HostRepository` רק את שלוש הפקודות**

ב-`Main` סדר ההפעלה הוא `HostProcess`, אחריו `RecordingProcess`, ואחריו `WakeUpProcess`. ה-shutdown hook עוצר בסדר הפוך ורק אחר כך קורא ל-`app.close()`. `AppRepository` מפסיק להפעיל את `fillers.prepare()`, וה-scope שלו נמחק.

- [ ] **Step 4: להריץ את כל הבדיקות**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`
Expected: 86 בדיקות עוברות (84 + 2)

- [ ] **Step 5: לעדכן את `CLAUDE.md`, לעצור, להסביר, ולבצע commit אחרי אישור**

מ"עדיין לא לפי הכללים" נמחקות השורות של `HostRepository` ושל `AppRepository`.

```bash
git add -A src CLAUDE.md && git commit -m "process: HostProcess runs the host; HostRepository only takes commands"
```

---

### Task 6: סיום — README, ניקוי `CLAUDE.md`, והרצה אמיתית

**Files:**
- Modify: `README.md` (פרק "הארכיטקטורה" ופרק "שמירה בין הפעלות"), `CLAUDE.md`

- [ ] **Step 1: לעדכן את פרק הארכיטקטורה ב-README**

מעדכנים את הציור ואת שתי הטבלאות לשמות של היום: `AppStates`/`AppEvents`, `process/` עם שלושת התהליכים, הרפוזיטורים הדקים, `HostMemoryState` במקום `PartyState`, ו-`MemoryStorage` במקום `PartyStorage`. מוסיפים הפניה ל-`CLAUDE.md` בשביל הכללים.

- [ ] **Step 2: למחוק מ-`CLAUDE.md` את הפרק "עדיין לא לפי הכללים"**

בשלב הזה הרשימה כבר ריקה. מוודאים את זה:

Run: `grep -rn "CoroutineScope\|launch" src/main/kotlin/com/aigame/repository/`
Expected: אין תוצאות

- [ ] **Step 3: להריץ את כל הבדיקות**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`
Expected: 86 בדיקות עוברות

- [ ] **Step 4: הרצה אמיתית, יחד עם המשתמש**

Run: `WAKE_MIN_MINUTES=1 WAKE_MAX_MINUTES=1 JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew run`
בודקים ארבעה דברים:
- להחזיק רווח ולדבר → הוא עונה.
- F1 ולהקליד → הוא עונה.
- אחרי דקה של שקט הוא קם לבד.
- סגירת החלון עוברת בלי חריגה ביומן.

- [ ] **Step 5: לעצור, להסביר, ולבצע commit אחרי אישור**

```bash
git add README.md CLAUDE.md && git commit -m "docs: README architecture matches the new layers"
```

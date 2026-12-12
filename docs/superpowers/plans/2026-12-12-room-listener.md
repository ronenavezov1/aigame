# הסוכן שמאזין לחדר — תוכנית

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** המארח מקשיב לחדר כל הזמן. כל כמה דקות סוכן עובר על מה שנשמע: שומר רגעים, מעדכן שחקנים, ולפעמים מעיר
את המארח שיגיב.

**Architecture:**
- **המיקרופון** עובר מהמסך ל-`MicrophoneRepository`, שיודע מי מקליט: הכפתור או החדר.
- **`RoomProcess`** מריץ שלוש לולאות: מקליט חתיכות של דקה, מתמלל חתיכות שיש בהן דיבור, וכל כמה דקות בונה
  `RoomOrchestrator` חדש ומריץ אותו.
- **הכלי `wake_host`** שולח `HostEvent.RoomNoticed`, ו-`HostProcess` מגיב.

**Tech Stack:** Kotlin 2.4.21, kotlinx-coroutines (+test), kotlinx-serialization, aiagent-lib, Compose (שתי האפליקציות).

**Spec:** `docs/superpowers/specs/2026-12-12-room-listener-design.md`

## Global Constraints

- **הרצת הבדיקות:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :shared:cleanTest :desktopApp:cleanTest test :androidApp:assembleDebug`.
  נקודת המוצא: 140 עוברות.
- **ענף:** `feature/room-listener`, מ-`refactor/host-orchestrator`.
- **אין commit בלי אישור מפורש של המשתמש.** גם לא בענף. גם לא התקנה בטאבלט.
- **הכללים של `CLAUDE.md`:** רק רפוזיטורי כותב states ואירועים; תהליך קורא `AppStates` וקורא לרפוזיטורים, ומותר לו
  לבנות ולהריץ orchestrator; `shared` בלי קוד פלטפורמה; `diff -r` על שתי תיקיות ה-`view/` ריק.
- **ערכים מהעיצוב, בדיוק:**
  - חתיכה: 60 שניות. ניסיון חוזר כשאין מיקרופון: 30 שניות.
  - סינון: מסגרות של 50ms, RMS מעל 0.01, לפחות 20 מסגרות (שנייה).
  - סבב הסוכן: `"סבב הקשבה כל דקות"`, ברירת מחדל 5, לפחות 1. המתג: `"הקשבה לחדר"`, ברירת מחדל `true`.
  - הערה מהחדר: לכל היותר פעם ב-15 דקות, ופעם אחת בסבב.
  - הסוכן המאזין: Claude, `ModelTier.FAST`, timeout 60 שניות.
  - הכלים: `save_moment(what)`, `update_player(name, background, character)`, `wake_host(what)`.
  - שורה בשיחה כשהמארח מגיב: `"שמעתי בחדר: {what}"`.
- **תמלול החדר:** אותו `SpeechToTextRepository` כמו הכפתור. אין הגדרה חדשה ב-`.env`.

## Review Focus

1. **לוחצים על הכפתור באמצע חתיכה של החדר.** החתיכה מגיעה לחדר, והכפתור מקליט. הבדיקה: משימה 1,
   `the button cuts a room chunk - and the chunk still reaches the room`.
2. **המארח מדבר.** לא מקליטים את החדר, כדי שהוא לא ישמע את עצמו. הבדיקה: משימה 5, `he does not record while he speaks`.
3. **מכבים את המתג כשיש חתיכה באמצע, חתיכות בתור, וטקסט שנשמע.** שום דבר מזה לא יוצא מהמכשיר. הבדיקה: משימה 5,
   `switch off - nothing more leaves the device`.
4. **אין מיקרופון או אין הרשאה.** הכפתור מראה "אין מיקרופון", והחדר מנסה שוב כל 30 שניות בלי ליפול. הבדיקות: משימה 1,
   `no microphone - says so`; משימה 5, `no microphone - tries again after 30 seconds`.
5. **`party.json` ישן, בלי השדות החדשים.** נטען כמו שהוא, עם ברירות המחדל. הבדיקה: משימה 2,
   `an old party.json without the room settings still loads`.

---

### Task 1: המיקרופון עובר ל-`MicrophoneRepository`

**Files:**
- Modify: `shared/.../state/MicrophoneState.kt`, `state/AppEvents.kt`, `repository/MicrophoneRepository.kt`,
  `repository/AppRepository.kt`, `viewmodel/PartyViewModel.kt`
- Modify (שני העותקים, זהים): `view/PartyScreen.kt`, ובכל מקום אחר ב-`view/` שמקבל `microphone` או `micLevel` מקומי
- Modify: `desktopApp/.../Main.kt`, `androidApp/.../MainActivity.kt` — המכשיר הולך ל-`AppRepository`, לא למסך
- Test: `shared/src/test/.../MicrophoneRepositoryTest.kt` (חדש), `PartyViewModelTest.kt`, `TestDoubles.kt` (`FakeMicrophone`, `testApp`)

**Interfaces — Produces:**
- `MicrophoneState(isListening: Boolean, isUnderstanding: Boolean, isRecordingRoom: Boolean = false, level: Float = 0f)`
- `AppEventFlows.roomRecordings: SharedFlow<ByteArray>`; `AppEvents.addRoomRecording(wav)` — `extraBufferCapacity = 5`,
  `DROP_OLDEST`, והערה למה מותר לאבד.
- `MicrophoneRepository(stateManager: AppStateManager, files: DataFiles, microphone: Microphone)`:
  - `startListening()` — אידמפוטנטי. אם החדר מקליט: עוצר ושולח את החתיכה ל-`roomRecordings`. אחר כך מתחיל לכפתור,
    עם `level` ב-state. לא הצליח: `isMicrophoneAvailable = false`, `isListening` נשאר `false`.
  - `stopListening(keep: Boolean)` — עוצר. `keep` ויש WAV: `isUnderstanding = true` ו-`events.recordings`. `level = 0`.
  - `startRoomChunk(): Boolean` — רק כשאף אחד לא מקליט. בלי `level`.
  - `endRoomChunk()` — עוצר ושולח ל-`roomRecordings` (אם יש WAV). `discardRoomChunk()` — עוצר וזורק.
  - `inspect` ו-`finishedUnderstanding` — בלי שינוי. `microphoneUnavailable()` נמחק.
  - "מי מקליט" נבדק ומשתנה בתוך `synchronized`: קוראים לרפוזיטורי גם מה-ViewModel וגם מ-`RoomProcess`.
- `AppRepository(...)` מקבל `microphone: Microphone`. `testApp(stateManager, memory, microphone = FakeMicrophone())`.
- `PartyEvent`: `TalkPressed`, `TalkReleased` (data object), `TalkCancelled`, `SpeechFinished`. `MicrophoneUnavailable` נמחק.
- `PartyUi.micLevel: Float` — מ-`MicrophoneState.level`.

- [ ] **Step 1: `FakeMicrophone` ב-`TestDoubles.kt`**

`class FakeMicrophone(var available: Boolean = true, var next: () -> ByteArray? = { recording(1) }) : Microphone` —
סופר `starts` / `stops`, שומר את ה-`onLevel` האחרון (`fun level(v: Float)` קורא לו), ו-`stop()` מחזיר את `next()`.

- [ ] **Step 2: הבדיקות, ב-`MicrophoneRepositoryTest.kt`**

אירועים נאספים ב-`backgroundScope.launch(start = UNDISPATCHED)` לפני שהם נשלחים.

```kotlin
@Test fun `the button records through the repository - and the recording goes on`()
// startListening → mic.starts == 1, isListening; stopListening(keep = true) → recordings קיבל WAV, isListening false, isUnderstanding true
@Test fun `cancel throws the recording away`()
// stopListening(keep = false) → אין recording, isUnderstanding false
@Test fun `no microphone - says so`()
// mic.available = false → startListening → isMicrophoneAvailable false, isListening false
@Test fun `the button cuts a room chunk - and the chunk still reaches the room`()
// startRoomChunk() == true → startListening → roomRecordings קיבל חתיכה, isRecordingRoom false, isListening true, mic.starts == 2
@Test fun `the room cannot start while the button records`()
// startListening → startRoomChunk() == false
@Test fun `the level shows only while the button records`()
// כפתור: mic.level(0.5f) → state.level == 0.5f; stopListening → 0f; חדר: mic.level(0.7f) → 0f
@Test fun `a discarded room chunk goes nowhere`()
// startRoomChunk → discardRoomChunk → אין roomRecordings, isRecordingRoom false
```

ב-`PartyViewModelTest`: `the microphone level comes from the state` — `updateMicrophone { level = 0.4f }` → `ui.micLevel == 0.4f`.

- [ ] **Step 3: להריץ ולראות שנכשל**

Run: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :shared:test --tests '*MicrophoneRepositoryTest*' --tests '*PartyViewModelTest*'`
Expected: קומפילציה נכשלת — `isRecordingRoom`, `startRoomChunk`, `roomRecordings`, `micLevel` לא קיימים.

- [ ] **Step 4: המימוש ב-`shared`** — לפי ה-Interfaces. `PartyViewModel`: `TalkPressed` → `startListening()`,
  `TalkReleased` → `stopListening(true)`, `TalkCancelled` → `stopListening(false)`.

- [ ] **Step 5: המסך, בשני העותקים**

`PartyScreen` כבר לא מקבל `microphone`. `press` / `release` שולחים `TalkPressed` / `TalkReleased`. האיתחול:
- `start` → `EnrollVoice(name)` ואז `TalkPressed`;
- `save` → `TalkReleased`;
- `retry` → `TalkPressed`;
- `cancel` → `TalkCancelled` ואז `CancelEnrollment`.

`micLevel` מגיע מ-`state.micLevel`. `Main` / `MainActivity` מעבירים את המכשיר ל-`AppRepository`. אחר כך
`diff -r desktopApp/src/main/kotlin/com/aigame/view androidApp/src/main/kotlin/com/aigame/view` — ריק.

- [ ] **Step 6: להריץ את כל הבדיקות**

Run: פקודת הבדיקות. Expected: 148 עוברות (140 + 7 + 1), `BUILD SUCCESSFUL`.

- [ ] **Step 7: בדיקה ביד, במחשב** — מבקשים מהמשתמש: הכפתור (רווח), הטבעת זזה, איתחול טביעת קול, ביטול.

- [ ] **Step 8: Commit — רק אחרי אישור המשתמש**

---

### Task 2: מה שנשמע, וההגדרות

**Files:**
- Create: `shared/.../objects/HeardLine.kt`, `state/RoomState.kt`, `repository/RoomRepository.kt`
- Modify: `state/AppStateManager.kt`, `state/AppStates.kt`, `objects/PartyClock.kt`, `repository/MemoryRepository.kt`, `repository/AppRepository.kt`
- Test: `RoomRepositoryTest.kt` (חדש), `MemoryRepositoryTest.kt`, `MemoryStorageTest.kt`

**Interfaces — Produces:**
- `data class HeardLine(val at: Long, val text: String)`; `data class RoomState(val heard: List<HeardLine> = emptyList())`
- `AppStates.roomState: StateFlow<RoomState>`; `AppStateManager.updateRoom(...)` — כמו שאר ה-states.
- `RoomRepository(stateManager: AppStateManager, now: () -> Long = System::currentTimeMillis)`:
  `addHeard(text)` (חותך רווחים; ריק — לא נרשם), `takeHeard(): List<HeardLine>` (מחזיר ומרוקן), `clearHeard()`.
- `PartyClock`: `@SerialName("הקשבה לחדר") val roomListening: Boolean = true`,
  `@SerialName("סבב הקשבה כל דקות") val roomPassMinutes: Int? = null`,
  `val roomPassMinutesOrDefault: Int` (`?: DEFAULT_ROOM_PASS_MINUTES`, שהוא 5).
- `MemoryRepository.setRoomListening(on: Boolean)`, `setRoomPassMinutes(minutes: Int)` (לפחות 1). שניהם שומרים את
  השעון. `newEvening` מעביר את שני השדות לשעון החדש, כמו את טווח ההתעוררות.
- `AppRepository.room: RoomRepository`.

- [ ] **Step 1: הבדיקות**

```kotlin
@Test fun `heard lines are stamped and taken once`()
// now = 1000; addHeard(" שלום "); addHeard("  ") → takeHeard() == [HeardLine(1000, "שלום")]; takeHeard() == []
@Test fun `clearHeard drops what was heard`()
@Test fun `room settings are saved, and a new evening keeps them`()          // MemoryRepositoryTest
// setRoomListening(false); setRoomPassMinutes(0) → clock.roomPassMinutes == 1; store.load() זהה; newEvening → נשמרו
@Test fun `an old party.json without the room settings still loads`()        // MemoryStorageTest
// party.json בלי השדות → roomListening == true, roomPassMinutesOrDefault == 5
```

- [ ] **Step 2: להריץ ולראות שנכשל** — `--tests '*RoomRepositoryTest*' --tests '*MemoryRepositoryTest*' --tests '*MemoryStorageTest*'`.
  Expected: קומפילציה נכשלת.
- [ ] **Step 3: המימוש** — לפי ה-Interfaces.
- [ ] **Step 4: להריץ את כל הבדיקות** — Expected: 152 עוברות.
- [ ] **Step 5: Commit — רק אחרי אישור המשתמש**

---

### Task 3: `RoomOrchestrator`

**Files:**
- Create: `shared/.../orchestrator/RoomOrchestrator.kt` (הסוכן, ה-prompt והכלים), `orchestrator/RoomOrchestratorContext.kt`
- Test: `RoomOrchestratorTest.kt` (חדש, עם `FakeRoomContext` בתוך הקובץ)

**Interfaces:**
- Consumes: `HeardLine` (משימה 2).
- Produces:
  ```kotlin
  interface RoomOrchestratorContext {
      val memory: HostMemoryState
      val llms: Llms
      fun addMoment(what: String)
      fun addPlayer(player: Player)
      fun minutesSinceHostWoke(): Long?   // null = עוד לא העיר הערב
      fun wakeHost(what: String)
  }
  class RoomOrchestrator(context: RoomOrchestratorContext) { suspend fun run(heard: List<HeardLine>) }
  const val ROOM_WAKE_COOLDOWN_MINUTES = 15
  ```
- `run`: בלי Claude (`llms.claude == null`) — חוזר בלי לעשות כלום. אחרת `AiAgent` עם `agentId = "room"`, `ModelTier.FAST`,
  `timeoutMs = 60_000`, והכלים כ-actions.
- הקלט: השעה; הנוכחים עם רקע, אופי ומשימות; הרגעים של הערב; השיחה של רבע השעה האחרונה; ומה שנשמע, `[HH:mm] טקסט`.
  ה-system prompt — לפי העיצוב, סעיף 5.
- `update_player`: כמו `update_profile` של מנתח השחקנים (ריק = בלי שינוי), רק לשחקן רשום שנוכח.
- `wake_host`: נדחה אם כבר הוער בסבב הזה, או אם `minutesSinceHostWoke() < 15` — והתשובה אומרת כמה דקות עברו.

- [ ] **Step 1: הבדיקות**

```kotlin
@Test fun `it sees what was heard with the time, tonight's moments and the players' tasks`()
// input מכיל "[21:40] אני לא שותה יותר", את הרגע הקיים, ו-"לשיר" (משימה של דנה)
@Test fun `save_moment goes to the moments`()              // context.moments == ["דנה נשבעה ..."]
@Test fun `update_player - only a registered player who is here`()
// "אורן" לא רשום → התשובה מכילה "אין שחקן", addPlayer לא נקרא; "דנה" נוכחת → addPlayer(Player("דנה", background = ..., character = ...))
@Test fun `wake_host wakes the host once a pass`()          // שתי קריאות באותו תור → wakeHost פעם אחת
@Test fun `wake_host too soon after the last time is refused`()
// minutesSinceHostWoke = 5 → wakeHost לא נקרא, התשובה מכילה "5"
@Test fun `no Claude - nothing happens`()
```

- [ ] **Step 2: להריץ ולראות שנכשל** — `--tests '*RoomOrchestratorTest*'`. Expected: קומפילציה נכשלת.
- [ ] **Step 3: המימוש.**
- [ ] **Step 4: להריץ את כל הבדיקות** — Expected: 158 עוברות.
- [ ] **Step 5: Commit — רק אחרי אישור המשתמש**

---

### Task 4: המארח מגיב ל-`RoomNoticed`

**Files:**
- Modify: `shared/.../objects/HostEvent.kt`, `orchestrator/HostTurn.kt`, `repository/HostRepository.kt`,
  `process/HostProcess.kt`, `orchestrator/HostOrchestrator.kt` (`prompt`)
- Test: `HostProcessTest.kt`, `HostOrchestratorTest.kt`

**Interfaces — Produces:**
- `HostEvent.RoomNoticed(what: String)`; `HostInput.RoomNoticed(what: String)`
- `HostRepository.roomNoticed(what)` → `events.addHostEvent(HostEvent.RoomNoticed(what))`
- `HostProcess.handle(RoomNoticed)`: `respond(HostInput.RoomNoticed(what), ConversationLine(AGENT, "שמעתי בחדר: $what"), background)`.
  בלי הגרלה, ובלי לבדוק מי נוכח.
- `prompt`: `"עכשיו: הקשבת לחדר ושמת לב ש: «$what». תגיב בקול — קצר, בסגנון שלך. אם מתבקש — אפשר משימה."`

- [ ] **Step 1: הבדיקות**

```kotlin
@Test fun `the room noticed something - he reacts, and the line says what he heard`()   // HostProcessTest
// host.roomNoticed("דנה נשבעה שהיא לא שותה") → spoken.single() == תשובת ה-LLM;
// conversation.first() == ConversationLine(AGENT, "שמעתי בחדר: דנה נשבעה שהיא לא שותה")
@Test fun `he reacts to the room even when nobody is marked here`()                      // HostProcessTest
@Test fun `a room wake-up tells him what was heard`()                                    // HostOrchestratorTest
// input מכיל "הקשבת לחדר ושמת לב ש: «דנה נשבעה שהיא לא שותה»"
```

- [ ] **Step 2: להריץ ולראות שנכשל.**
- [ ] **Step 3: המימוש.**
- [ ] **Step 4: להריץ את כל הבדיקות** — Expected: 161 עוברות.
- [ ] **Step 5: Commit — רק אחרי אישור המשתמש**

---

### Task 5: `RoomProcess`

**Files:**
- Create: `shared/.../audio/Loudness.kt`, `process/RoomProcess.kt`
- Modify: `desktopApp/.../Main.kt`, `androidApp/.../MainActivity.kt` — `RoomProcess` ברשימת התהליכים
- Test: `LoudnessTest.kt`, `RoomProcessTest.kt` (חדשים)

**Interfaces:**
- Consumes: `MicrophoneRepository` (משימה 1), `RoomRepository` ו-`PartyClock` (משימה 2), `RoomOrchestrator` (משימה 3),
  `HostRepository.roomNoticed` (משימה 4).
- Produces:
  - `fun loudFrames(wav: ByteArray, frameMs: Int = 50, threshold: Double = 0.01): Int` — כמה מסגרות עברו את הסף
    (`pcmSamples` כבר קיים).
  - `RoomProcess(scope, states: AppStates, microphone: MicrophoneRepository, speech: SpeechToTextRepository, room: RoomRepository,
    memory: MemoryRepository, host: HostRepository, llms: Llms, now: () -> Long = System::currentTimeMillis)`.
  - המימוש של `RoomOrchestratorContext` — מחלקה פרטית בקובץ, כמו `HostContext`. `wakeHost` רושם את `now()` במשתנה
    פנימי וקורא ל-`host.roomNoticed`.
- הלולאות — לפי העיצוב, סעיף 2. כל חתיכה נרשמת ביומן עם `loudFrames`, כדי לכוון את הסף.

- [ ] **Step 1: הבדיקות**

```kotlin
@Test fun `one second of speech in a silent minute is enough`()    // LoudnessTest
// 59 שניות שקט + voiceLike(200.0, seconds = 1.0, volume = 0.3) → loudFrames >= 20; דקה שקטה → 0
```

`RoomProcessTest` רץ על זמן מדומה. התשתית:
- `FakeMicrophone` מאחורי `MicrophoneRepository` אמיתי;
- `SpeechToText` מזויף שסופר קריאות ומחזיר טקסט;
- `ScriptedLlm`.

```kotlin
@Test fun `a silent minute is not transcribed`()                 // מתמלל 0 פעמים
@Test fun `a minute with speech is heard`()                      // roomState.heard מכיל את הטקסט
@Test fun `he does not record while he speaks`()                 // Phase.SPEAKING → mic.starts == 0; speechFinished → מתחיל
@Test fun `a pass runs the agent on what was heard, and empties it`()   // אחרי 5 דקות: ה-LLM ראה את הטקסט, heard ריק
@Test fun `nothing heard - no pass`()                            // אחרי 5 דקות: llm.seen ריק
@Test fun `switch off - nothing more leaves the device`()
// חתיכה באמצע נזרקת (discard), חתיכה בתור לא מתומללת, heard מתרוקן, וסבב לא רץ
@Test fun `no microphone - tries again after 30 seconds`()       // available = false → starts == 1; +30s → 2
@Test fun `the host is woken from the room at most once in 15 minutes`()
// שני סבבים, 5 דקות זה מזה, שבשניהם ה-LLM קורא ל-wake_host → hostEvents קיבל RoomNoticed פעם אחת
```

- [ ] **Step 2: להריץ ולראות שנכשל.**
- [ ] **Step 3: המימוש.** ואז `RoomProcess` נכנס ל-`Main` ול-`MainActivity`, אחרי `HostProcess`.
- [ ] **Step 4: להריץ את כל הבדיקות** — Expected: 170 עוברות.
- [ ] **Step 5: בדיקת מוטציה** — מוחקים זמנית את הבדיקה של `Phase.SPEAKING` ב-`RoomProcess`.
  Expected: `he does not record while he speaks` נכשלת. מחזירים.
- [ ] **Step 6: Commit — רק אחרי אישור המשתמש**

---

### Task 6: מסך "ערב", האוזן, והתיעוד

**Files:**
- Modify: `shared/.../viewmodel/EveningViewModel.kt`, `viewmodel/PartyViewModel.kt`
- Modify (שני העותקים, זהים): `view/EveningPanel.kt`, `view/PartyScreen.kt` (ה-👂 ליד הפרצוף)
- Modify: `README.md` (טבלת התהליכים, `party.json`, הרפוזיטורים), `CLAUDE.md` (אם נוסף מושג שצריך כלל)
- Test: `EveningViewModelTest.kt`, `PartyViewModelTest.kt`

**Interfaces — Produces:**
- `EveningUi.roomListening: Boolean`, `EveningUi.roomPassMinutes: Int`
- `EveningEvent.SetRoomListening(on: Boolean)` → `memory.setRoomListening`; `EveningEvent.SetRoomPassMinutes(minutes: Int)` → `memory.setRoomPassMinutes`
- `PartyUi.roomListening: Boolean` — מ-`hostMemoryState.clock.roomListening` (נכנס ל-`combine` של `PartyViewModel`).

- [ ] **Step 1: הבדיקות**

```kotlin
@Test fun `the evening shows the room settings`()           // ברירת מחדל: true, 5
@Test fun `the room switch and minutes go to the memory`()  // SetRoomListening(false), SetRoomPassMinutes(7) → בשעון
@Test fun `the ear shows while the room switch is on`()      // PartyViewModelTest
```

- [ ] **Step 2: להריץ ולראות שנכשל.**
- [ ] **Step 3: המימוש** — ה-ViewModels. אחר כך `EveningPanel`:
  - "הקשבה לחדר" עם `Switch`;
  - "הסוכן עובר על מה שנשמע כל [ ] דקות [שמור]" — כמו `WakeRange`. "שמור" לא לחיץ כשהשדה לא מספר.

  ה-👂 ב-`PartyScreen`. אחר כך `diff -r` על שתי תיקיות ה-`view/` — ריק.
- [ ] **Step 4: להריץ את כל הבדיקות** — Expected: 173 עוברות.
- [ ] **Step 5: התיעוד.**
- [ ] **Step 6: בדיקה ביד** — מבקשים מהמשתמש: במחשב, וכשהוא מאשר התקנה, גם בטאבלט.
  - המתג וה-👂 מופיעים ונעלמים יחד.
  - שינוי הדקות נשמר אחרי הפעלה מחדש.
  - ביומן: חתיכות, `loudFrames`, תמלול, וסבב.
- [ ] **Step 7: Commit — רק אחרי אישור המשתמש**

---

## בסוף

סוקר נפרד עובר על כל הענף. מה שהוא מוצא ומתוקן — עם בדיקה שנכשלה קודם. איחוד ל-`main` — רק אחרי אישור המשתמש.

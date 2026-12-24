# קוראים לו בשם — תוכנית עבודה

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** לבנות ב-`shared` את כל מה שצריך כדי שגלאי מקומי ישמע "ג'ימיקלוד", המארח יגיד משפט מוכן, יקשיב לתשובה לפי הדיבור, ויענה — בלי להפעיל את התהליך ובלי גלאי אמיתי.

**Architecture:** `WakeWordProcess` (אוזניים) מקבל קטעי קול מ-`MicrophoneRepository` דרך אירוע, מזהה את השם ומקשיב לתשובה. `HostProcess` (פה) אומר את המשפטים ועונה. הם מדברים רק דרך `HostState.call` (שלושה שלבים, לכל שלב בעלים) ואירועים. ההקלטה של ההקשבה יוצאת באירוע משלה, כך שתמיד ידוע מי הקליט.

**Tech Stack:** Kotlin/JVM, kotlinx.coroutines (StateFlow/SharedFlow, `runTest` על זמן מדומה), kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-18-wake-word-process-design.md`

## Global Constraints

- הכללים ב-`CLAUDE.md` מחייבים: רפוזיטורי פסיבי (בלי scope, בלי launch, בלי לולאות); תהליך מקבל רק `AppStates` וכותב רק דרך פונקציות של רפוזיטורי; לכל state ולכל אירוע — פונקציה אחת עם שם; לכל אירוע — הערה על מדיניות הבאפר ולמה.
- `shared` בלי קוד פלטפורמה. באפליקציות משתנים רק `JavaSoundMicrophone` ו-`AndroidMicrophone`. `Main`, ‏`MainActivity` ו-`view/` לא משתנים.
- `WakeWordProcess` לא מופעל ב-`Main` / `MainActivity`. הגלאי תמיד `NoWakeWordDetector`.
- משפטים מוכנים: "כשקוראים לו" → `מה אתה רוצה??`; "כשקוראים לו והוא ער" → `מה?`; "כשלא ענו לו" → `טוב, לא משנה.` (גם המשפטים הקבועים בקוד לקבוצה ריקה).
- הזמנים והספים — במקום אחד, `objects/CallTiming.kt` (משימה 4).
- **אין קומיט בלי אישור מפורש של המשתמש**, גם על ענף. העבודה על ענף `feature/called-by-name` (משימה 0). את ה-push עושה המשתמש.
  - מי שמממש משימה (גם subagent) לא מריץ `git commit` בעצמו. בסוף כל משימה: דיווח קצר בעברית — הקבצים, ומספרי הבדיקות מה-XML — ומחכים להחלטה של המשתמש לפני המשימה הבאה.
  - מוסיפים לקומיט רק לפי נתיבים מפורשים. אף פעם לא `git add -A` ולא `git add .`: בתיקייה יש קבצים שלא שייכים לעבודה (`?dry`, ‏`top-k`, ‏`dist` ועוד).
  - סוקר שבודק משימה — בודק `git diff` מול הקומיט האחרון (או מול תחילת המשימה, אם עוד לא היה קומיט).
- כל הודעה למשתמש — בעברית.
- פקודת הבדיקות: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :shared:test --rerun` (בדיקה אחת: `--tests 'com.aigame.<Class>'`). במשימות שנוגעות באפליקציות גם `:desktopApp:test --rerun :androidApp:assembleDebug`. את המספרים קוראים מקובצי ה-XML ב-`shared/build/test-results/test/`.

## Review Focus

1. **חדר רועש:** רעש קבוע ב-RMS 0.2 — דיבור ב-0.3 לא נחשב "התחילו", ב-0.6 כן (בדיקות במשימות 10 ו-12).
2. **טקסט מהפאנל בזמן שהוא עוד אומר "מה?"** (`CALLED`) — תשובה אחת, בלי "טוב, לא משנה", ובסוף המיקרופון לא מקליט (בדיקה במשימה 14).
3. **שני "ג'ימיקלוד" ברצף** — השני בזמן הקריאה הראשונה: קריאה אחת, משפט אחד (בדיקה במשימה 11).
4. **עצירת התהליך באמצע הקשבה** — המיקרופון נסגר, לא נשאר פתוח (בדיקה במשימה 13).
5. **אורח שמחזיק את הכפתור כשהמשפט נגמר ואז מבטל** — הקריאה נגמרת בשקט, בלי "טוב, לא משנה" (בדיקה במשימה 13).

---

### Task 0: ענף, ומה שכבר פתוח בתיקייה

- [ ] **Step 1:** `git switch -c feature/called-by-name`.
- [ ] **Step 2:** בתיקייה כבר יש שינויים שלא נכנסו לקומיט: שתי הערות ב-`AppRepository.kt` וב-`PartyViewModel.kt` (שאריות מהקומיט של השם הקבוע), מסמך העיצוב, והתוכנית הזו. משימות 8 ו-9 נוגעות באותם קבצים. **שואלים את המשתמש** (בעברית) אם לעשות להם קומיט נפרד קודם, ומחכים לתשובה.
- [ ] **Step 3: Run** את פקודת הבדיקות המלאה — Expected: הכל עובר (shared 217, desktopApp 4), זו נקודת ההתחלה.

### Task 1: המיקרופון מעביר קטעי קול, לא עוצמה

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/devices/Microphone.kt`
- Modify: `shared/src/main/kotlin/com/aigame/repository/MicrophoneRepository.kt`
- Modify: `desktopApp/src/main/kotlin/com/aigame/devices/JavaSoundMicrophone.kt`
- Modify: `androidApp/src/main/kotlin/com/aigame/devices/AndroidMicrophone.kt`
- Modify: `shared/src/test/kotlin/com/aigame/TestDoubles.kt`
- Test: `shared/src/test/kotlin/com/aigame/MicrophoneRepositoryTest.kt`

**Interfaces:**
- Produces: `Microphone.start(onAudio: (ByteArray) -> Unit): Boolean` — נקרא כ-20 פעם בשנייה, מתהליכון המיקרופון, עם עותק של בדיוק n הבתים שנקראו.
- Produces: `FakeMicrophone.audio(pcm: ByteArray)`; `FakeMicrophone.level(v: Float)` — קטע של 50ms (800 דגימות) בדגימה קבועה `round(v / 4 * 32768)`.
- Produces: `fun pcmOf(rms: Double, ms: Int = 50): ByteArray` ב-`TestDoubles.kt` — קטע בדגימה קבועה `round(rms * 32768)`.

- [ ] **Step 1: הבדיקה הקיימת "the level shows only while the button records" נשארת כמו שהיא. מוסיפים:**

```kotlin
@Test
fun `the level is computed from the audio`() {
    microphone.startListening()
    mic.audio(pcmOf(rms = 0.125))
    assertEquals(0.5f, state.level)
}
```

- [ ] **Step 2: Run** `--tests 'com.aigame.MicrophoneRepositoryTest'` — Expected: לא מתקמפל (`audio`, `pcmOf` לא קיימים).
- [ ] **Step 3:** `Microphone.start(onAudio)`. ב-`MicrophoneRepository` — פונקציה פרטית `onAudio(pcm)` שמחשבת `pcmLevel(pcm, pcm.size)` וכותבת ל-state רק כש-`owner == BUTTON`. ה-callback לא לוקח את ה-lock. ב-`JavaSoundMicrophone` וב-`AndroidMicrophone`: `onAudio(chunk.copyOf(n))` במקום `onLevel(pcmLevel(chunk, n))`. ‏`FakeMicrophone`: שומר את `onAudio`, ומוסיף את `audio` ואת `level` לפי ה-Interfaces.
- [ ] **Step 4: Run** `:shared:test --rerun :desktopApp:test --rerun :androidApp:assembleDebug` — Expected: הכל עובר, כולל הבדיקה הישנה (4096 → בדיוק 0.5).
- [ ] **Step 5: Commit** — רק אחרי אישור: `git commit -m "The microphone passes the audio pieces; the level is computed in shared"`

### Task 2: קטעי הקול יוצאים כאירוע, עם זמן ומספר הקלטה

**Files:**
- Create: `shared/src/main/kotlin/com/aigame/objects/MicAudio.kt`
- Modify: `shared/src/main/kotlin/com/aigame/state/AppEvents.kt`
- Modify: `shared/src/main/kotlin/com/aigame/repository/MicrophoneRepository.kt`
- Test: `shared/src/test/kotlin/com/aigame/MicrophoneRepositoryTest.kt`

**Interfaces:**
- Produces: `class MicAudio(val pcm: ByteArray, val at: Long, val take: Int, val forAnswer: Boolean)` (לא data class — מערך).
- Produces: `AppEventFlows.micAudio: SharedFlow<MicAudio>`; `AppEvents.addMicAudio(audio: MicAudio)` — `extraBufferCapacity = 100` (5 שניות), `DROP_OLDEST`, עם הערה: משמש רק לזיהוי, ההקלטה עצמה שלמה במכשיר; לעכב את תהליכון המיקרופון היה מאבד קול לכולם.
- Produces: `MicrophoneRepository(stateManager, files, microphone, now: () -> Long = System::currentTimeMillis)`. `take` — `@Volatile`, עולה באחד בכל `startRoomChunk` (ובמשימה 3 גם בכל `startAnswer`), נקבע בתוך ה-lock לפני `microphone.start`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test
fun `room pieces go out with when they were recorded and a number per chunk`() = runTest {
    val pieces = collectedAudio()
    var clock = 1_000L
    val microphone = MicrophoneRepository(appStateManager, InMemoryDataFiles(), mic, now = { clock })

    microphone.startRoomChunk(); mic.audio(pcmOf(0.1)); microphone.endRoomChunk()
    clock = 2_000L
    microphone.startRoomChunk(); mic.audio(pcmOf(0.1))
    runCurrent()

    assertEquals(listOf(1_000L, 2_000L), pieces.map { it.at })
    assertEquals(2, pieces.map { it.take }.distinct().size)
    assertTrue(pieces.none { it.forAnswer })
}

@Test
fun `no pieces go out while the button records`() = runTest {
    val pieces = collectedAudio()
    microphone.startListening(); mic.audio(pcmOf(0.1)); runCurrent()
    assertTrue(pieces.isEmpty())
}
```

(`collectedAudio()` — כמו `collected`, על `events.micAudio`.)

- [ ] **Step 2: Run** `--tests 'com.aigame.MicrophoneRepositoryTest'` — Expected: לא מתקמפל.
- [ ] **Step 3:** ב-`onAudio`: קוראים את `owner` ואת `take` (volatile, בלי lock). `owner == ROOM` → `addMicAudio(MicAudio(pcm, now(), take, forAnswer = false))`.
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"Room audio pieces go out as an event"`

### Task 3: בעלים שלישי במיקרופון — ההקשבה לתשובה

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/state/MicrophoneState.kt`
- Modify: `shared/src/main/kotlin/com/aigame/state/AppEvents.kt`
- Modify: `shared/src/main/kotlin/com/aigame/repository/MicrophoneRepository.kt`
- Test: `shared/src/test/kotlin/com/aigame/MicrophoneRepositoryTest.kt`

**Interfaces:**
- Produces: `MicrophoneState.isAnswering: Boolean = false`.
- Produces: `AppEventFlows.answerRecordings: SharedFlow<ByteArray>`; `AppEvents.addAnswerRecording(wav)` — כמו `recordings`: 10, `DROP_OLDEST`, עם הערה (קריאה אחת בכל פעם — בפועל מחכה לכל היותר אחת).
- Produces (ב-`MicrophoneRepository.kt`): `sealed interface AnswerStart { data class Opened(val take: Int); data object Button; data object NoMic }`, `enum class AnswerEnd { SENT, NOTHING, NOT_MINE }`.
- Produces: `fun startAnswer(): AnswerStart`, `fun endAnswer(keep: Boolean): AnswerEnd` — שתיהן ב-`synchronized(lock)`.

התנהגות:
- `startAnswer`: הכפתור מוחזק → `Button`, בלי לגעת במכשיר. חתיכה של החדר פתוחה → נקטעת כמו בכפתור (`endRoomChunkLocked`, והיא מגיעה לחדר). אחרת: `owner = ANSWER`, ‏`take++`, `microphone.start(::onAudio)`, ו-`isMicrophoneAvailable`. הצליח → `isAnswering = true`, `Opened(take)`. לא הצליח → `owner = NONE`, ‏`NoMic`.
- `endAnswer(keep)`: הבעלים לא `ANSWER` → `NOT_MINE`. אחרת: `owner = NONE`, ‏`stop()` בתוך try, וב-finally — `isAnswering = false`, ‏`level = 0` (חריגה מ-`stop()` לא משאירה את `isAnswering` דולק). אחר כך `isUnderstanding = (נשלח)`. יש הקלטה ו-keep → `addAnswerRecording`, ‏`SENT`. אחרת `NOTHING`.
- `startListening` כשהבעלים `ANSWER`: `voiceprintState.enrolling == null` → `owner = BUTTON` בלי לעצור את המכשיר, ‏`isAnswering = false`, ‏`isListening = true`. באיתחול → `microphone.stop()` (נזרק), `isAnswering = false`, ואז מתחילים מחדש כמו לחיצה רגילה.
- `onAudio`: העוצמה נכתבת גם כש-`owner == ANSWER`; קטע יוצא גם אז, עם `forAnswer = true`.

- [ ] **Step 1: Write the failing tests** (כולם ב-`MicrophoneRepositoryTest`):

```kotlin
@Test fun `listening for an answer - pieces for the answer, and the recording goes to answerRecordings`()
    // startAnswer() is Opened; mic.audio(...) → one piece with forAnswer = true; state.isAnswering
    // endAnswer(keep = true) == SENT; answerRecordings got it; recordings empty; state.isUnderstanding
@Test fun `the button takes over the answer - the same recording, sent as the button's`()
    // startAnswer(); startListening() → mic.starts == 1, isListening, !isAnswering
    // endAnswer(true) == NOT_MINE; stopListening(true) → recordings has it, answerRecordings empty
@Test fun `voice enrollment takes over the answer - a fresh recording`()
    // voiceprintState.enrolling set; startAnswer(); startListening() → mic.stops == 1, mic.starts == 2
@Test fun `the button held - Button, nothing opened`()
    // startListening(); startAnswer() == AnswerStart.Button; mic.starts == 1
@Test fun `answering cuts a room chunk - and the chunk still goes to the room`()
    // startRoomChunk(); startAnswer() is Opened; roomRecordings got the chunk; !isRecordingRoom
@Test fun `no microphone - NoMic`()
    // mic.available = false → startAnswer() == NoMic; !isAnswering
@Test fun `ending without keeping, or too short - NOTHING`()
    // startAnswer(); endAnswer(false) == NOTHING; startAnswer() again; mic.next = { null } → endAnswer(true) == NOTHING
    // nothing sent; !isUnderstanding
@Test fun `the device fails while stopping - not left answering`()
    // startAnswer(); mic.next = { error("נפל") } → endAnswer(true) throws; !isAnswering
@Test fun `the level shows while answering`()
    // startAnswer(); mic.level(0.5f) → state.level == 0.5f
```

- [ ] **Step 2: Run** — Expected: לא מתקמפל.
- [ ] **Step 3:** מממשים לפי "התנהגות".
- [ ] **Step 4: Run** `--tests 'com.aigame.MicrophoneRepositoryTest'` — Expected: PASS, וגם הבדיקות הישנות.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"The microphone has a third owner: listening for an answer"`

### Task 4: מצב הקריאה ב-`HostState`, והפונקציות ב-`HostRepository`

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/state/HostState.kt`
- Modify: `shared/src/main/kotlin/com/aigame/objects/HostEvent.kt`
- Modify: `shared/src/main/kotlin/com/aigame/repository/HostRepository.kt`
- Modify: `shared/src/main/kotlin/com/aigame/process/HostProcess.kt` (ענף זמני בלבד)
- Create: `shared/src/main/kotlin/com/aigame/objects/CallTiming.kt`
- Create: `shared/src/test/kotlin/com/aigame/HostRepositoryTest.kt`

**Interfaces:**
- Produces: `enum class CallStage { CALLED, LISTENING, ANSWERING }`; `data class Call(val at: Long, val stage: CallStage)`; `HostState.call: Call? = null`; `HostState.spokeUntil: Long? = null`.
- Produces: `HostEvent.Called(val at: Long)`, `HostEvent.NobodyAnswered(val at: Long)` (data classes).
- Produces: `HostRepository(stateManager, now: () -> Long = System::currentTimeMillis)` עם:
  `called(at: Long)`, `listenForAnswer(at: Long)`, `nobodyAnswered(at: Long)`, `heardAnswer(text: String?, speaker: SpeakerGuess?)`, `answering(at: Long)`, `callEnded(at: Long)`.
  כל המעברים של `call` — בתוך `synchronized(lock)` אחד: בודקים את המצב, מעדכנים, ושולחים את האירוע באותה פונקציה.
- Produces: `object CallTiming` עם `NAME_ECHO_MS = 1_000`, ‏`ANSWER_ECHO_MS = 250`, ‏`START_WITHIN_MS = 5_000`, ‏`MAX_ANSWER_MS = 15_000`, ‏`AFTER_UNDERSTANDING_MS = 2_000`, ‏`SAFETY_NET_MS = 120_000`, ‏`SPEECH_START_MS = 200`, ‏`SPEECH_END_MS = 1_000`, ‏`START_RATIO = 2.5`, ‏`END_RATIO = 1.5`, ‏`NOISE_WINDOW_MS = 10_000`, ‏`NOISE_PERCENTILE = 0.2`, ‏`DEFAULT_NOISE = 0.01`, ‏`MIN_NOISE = 0.005`. הערה בראש הקובץ: יכוילו בחדר אמיתי.
- Changes: `speechFinished()` — כשעובר מ-`SPEAKING`, גם `spokeUntil = now()`. ‏`fallAsleep()` — מרדים רק אם `phase == AWAKE && call == null`, בתוך העדכון.

- [ ] **Step 1: Write the failing tests** (`HostRepositoryTest`, עם `now = { clock }` ואוסף של `hostEvents`):

```kotlin
@Test fun `a call starts and the event goes out`()
    // called(5) → call == Call(5, CALLED); events == [Called(5)]
@Test fun `a call while another is open - nothing`()
    // called(5); called(9) → call.at == 5; events == [Called(5)]
@Test fun `listening starts only for this call, and only from CALLED`()
    // listenForAnswer(9) → still CALLED; listenForAnswer(5) → LISTENING
@Test fun `nobody answered - listening becomes answering, and the event goes out`()
    // in LISTENING: nobodyAnswered(5) → ANSWERING; events ends with NobodyAnswered(5)
    // in CALLED: nobodyAnswered(5) → nothing changes, no event
@Test fun `the answer heard hands-free - text is Heard, nothing is nobody answered`()
    // in LISTENING: heardAnswer("משימה", null) → Heard("משימה"); heardAnswer("  ", null) → ANSWERING + NobodyAnswered(5)
@Test fun `an answer with no listening call - dropped`()
    // no call: heardAnswer("משימה", null) → no event
@Test fun `answering moves only this call, and only from LISTENING`()
    // CALLED: answering(5) → still CALLED; LISTENING: answering(9) → still LISTENING; answering(5) → ANSWERING
@Test fun `the call ends only by its own time`()
    // callEnded(9) → still open; callEnded(5) → call == null
@Test fun `he remembers when he finished speaking`()
    // clock = 777; speak(...); speechFinished() → spokeUntil == 777
@Test fun `he does not fall asleep during a call`()
    // awake(); called(5); fallAsleep() → AWAKE; callEnded(5); fallAsleep() → SLEEPING
```

- [ ] **Step 2: Run** `--tests 'com.aigame.HostRepositoryTest'` — Expected: לא מתקמפל.
- [ ] **Step 3:** מממשים לפי ה-Interfaces. `heardAnswer` בלי קריאה ב-`LISTENING` — `log.info` וכלום. ה-`when (event)` ב-`HostProcess.handle` חייב לכסות את כל האירועים: ענף זמני `is HostEvent.Called -> host.callEnded(event.at)` ו-`is HostEvent.NobodyAnswered -> host.callEnded(event.at)`, עם `log.info("עוד לא מטופל")`. משימה 7 מחליפה אותו.
- [ ] **Step 4: Run** `:shared:test --rerun` — Expected: הכל עובר.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"A call has a state with three stages"`

### Task 5: `RecordingProcess` מקבל גם את ההקלטה של ההקשבה

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/process/RecordingProcess.kt`
- Test: `shared/src/test/kotlin/com/aigame/RecordingProcessTest.kt`

**Interfaces:**
- Consumes: `events.answerRecordings` (משימה 3), `HostRepository.heardAnswer` (משימה 4).
- Produces: שני הזרמים לתור אחד, הקלטה אחת אחרי השנייה, לפי הסדר שבו הגיעו. הקלטה של ההקשבה: לא הולכת לאיתחול לעולם, מזהים דובר כרגיל, ויוצאת ב-`heardAnswer(text, speaker)`. ‏`finishedUnderstanding` ב-finally — כמו היום.
- **לא `merge`:** הוא נרשם לזרמים רק אחרי שה-dispatcher רץ (`produce` + `launch` בפנים), וכל הקלטה שנשלחת מיד אחרי `start()` הולכת לאיבוד — גם הבדיקות הקיימות היו נכשלות. גם לא `buffer` / `produceIn`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `an answer recording reaches the host as the answer - never as enrollment`()
    // a shared `host` field (one HostRepository for the test and the process); memory.addPlayer(Player("דנה"))
    // host.called(1); host.listenForAnswer(1); enrolling set to "דנה"
    // startAnswer(); endAnswer(true) with stt "משימה" → events ends with Heard("משימה"); דנה has no voiceprint
@Test fun `an answer nobody understood - nobody answered`()
    // NoSpeechToText; call in LISTENING → NobodyAnswered(1); !isUnderstanding
@Test fun `a button recording and an answer recording - one after the other, in order`()
    // stt that suspends until released; stopListening(true) then endAnswer(true) right after start(), no runCurrent between
    // the second transcription starts only after the first ended; both reach the host, in order
```

- [ ] **Step 2: Run** `--tests 'com.aigame.RecordingProcessTest'` — Expected: FAIL (אף אחד לא מאזין ל-`answerRecordings`).
- [ ] **Step 3:** `Channel<Pair<ByteArray, Boolean>>(Channel.UNLIMITED)`. שני `launch(start = CoroutineStart.UNDISPATCHED)` — אחד על `recordings` (`trySend(it to false)`), אחד על `answerRecordings` (`trySend(it to true)`). ולולאה אחת `for ((wav, forAnswer) in queue) handle(wav, forAnswer)`.
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"The answer recording goes to the host as the answer"`

### Task 6: שלוש קבוצות חדשות של משפטים מוכנים

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/objects/HostExamples.kt`
- Modify: `shared/src/main/kotlin/com/aigame/storage/ExamplesStorage.kt`
- Modify: `shared/src/main/resources/filler-examples.json`
- Modify: `shared/src/main/kotlin/com/aigame/repository/FillerRepository.kt`
- Test: `shared/src/test/kotlin/com/aigame/FillerRepositoryTest.kt`, `shared/src/test/kotlin/com/aigame/ExamplesStorageTest.kt`

**Interfaces:**
- Produces: ב-`FillerExamples`: `@SerialName("כשקוראים לו") val called`, `@SerialName("כשקוראים לו והוא ער") val calledAwake`, `@SerialName("כשלא ענו לו") val nobodyAnswered` — `List<String> = emptyList()`. ‏`ExamplesStorage` מסנן מהן שורות ריקות, כמו מהאחרות.
- Produces: `class ReadyLine(val text: String, val audio: ByteArray?)`; `FillerRepository.whenCalled(awake: Boolean): ReadyLine`; `FillerRepository.nobodyAnswered(): ReadyLine` — משפט מוקלט אם יש. אם לא — משפט מהקבוצה, בלי אודיו. קבוצה ריקה — המשפט הקבוע (Global Constraints), בלי אודיו.
- Changes: `prepare()` מקליט קודם את `called`, ‏`calledAwake`, ‏`nobodyAnswered`, ורק אחריהן את `thinking` ו-`misheard`.
- ב-`filler-examples.json`: `"כשקוראים לו": ["מה אתה רוצה??"]`, ‏`"כשקוראים לו והוא ער": ["מה?"]`, ‏`"כשלא ענו לו": ["טוב, לא משנה."]`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `the call lines are recorded first`()
    // FillerExamples(thinking = ["רגע."], called = ["מה אתה רוצה??"], nobodyAnswered = ["טוב, לא משנה."]) → prepare()
    // tts.asked.map { it.first } == ["מה אתה רוצה??", "טוב, לא משנה.", "רגע."]
@Test fun `a call line not recorded yet comes without audio`()
    // no prepare(): whenCalled(awake = false).text == "מה אתה רוצה??", audio == null
@Test fun `an empty group - the fixed line`()
    // FillerExamples() → whenCalled(true).text == "מה?"; nobodyAnswered().text == "טוב, לא משנה."
@Test fun `a recorded call line comes with its audio`()
    // prepare() → whenCalled(false).audio?.decodeToString() == "מה אתה רוצה??"
```

ב-`ExamplesStorageTest` ‏`the filler lines you wrote load`: מוסיפים `assertTrue(fillers.called.isNotEmpty())`, ואותו דבר ל-`calledAwake` ול-`nobodyAnswered`.

- [ ] **Step 2: Run** `--tests 'com.aigame.FillerRepositoryTest' --tests 'com.aigame.ExamplesStorageTest'` — Expected: לא מתקמפל.
- [ ] **Step 3:** מממשים. קובצי הקלטה: `kind` = `called`, ‏`called-awake`, ‏`nobody`.
- [ ] **Step 4: Run** — Expected: PASS. גם `the lines and the voice come from the examples` הישנה (בלי קבוצות קריאה — אותו סדר).
- [ ] **Step 5: Commit** — רק אחרי אישור: `"Ready lines for a call by name"`

### Task 7: `HostProcess` עונה לקריאה

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/process/HostProcess.kt`
- Modify: `shared/src/main/kotlin/com/aigame/repository/MemoryRepository.kt`
- Modify: `shared/src/test/kotlin/com/aigame/TestParty.kt`
- Create: `shared/src/test/kotlin/com/aigame/HostProcessCallTest.kt`

**Interfaces:**
- Consumes: משימות 4 ו-6.
- Produces: `MemoryRepository.addHostLine(line: ConversationLine)` — שורה אחת של המארח בשיחה.
- Changes: ב-`TestParty`, `HostRepository(appStateManager, now = { test.testScheduler.currentTime })`, ו-`val stageWhileSpeaking = mutableListOf<CallStage?>()` — ה"מסך" רושם `state.call?.stage` בכל SPEAKING שהוא רואה, לפני `speechFinished()`.
- Changes ב-`HostProcess`:
  - `Called(at)`: נזרק (`log.info`) אם הקריאה כבר לא (`at`, `CALLED`), ‏`at < spokeUntil + CallTiming.NAME_ECHO_MS`, המתג כבוי (`clock.roomListening`), ‏`isListening`, ‏`isUnderstanding`, או `enrolling != null`. אחרת: `forgetOldConversation`. ישן → `host.awake()`. ‏`line = fillers.whenCalled(awake = !wasAsleep)`. ‏`addConversation(USER: HOST_NAME, AGENT: line.text)`. ‏`say(HostOutput(line.text), recorded = line.audio)`. ‏`listenForAnswer(at)`. ב-finally: הקריאה עדיין (`at`, `CALLED`) → `callEnded(at)`.
  - `Heard` כשהקריאה ב-`LISTENING`: `answering(at)`, ‏`respond(..., filler = false)`, וב-finally `callEnded(at)`. ל-`respond` מוסיפים `filler: Boolean = true`.
  - `Misheard` ב-`LISTENING`: `answering(at)`, ה-Misheard של היום, וב-finally `callEnded(at)`.
  - `NobodyAnswered(at)`, והקריאה (`at`, `ANSWERING`): `line = fillers.nobodyAnswered()`, ‏`addHostLine(AGENT: line.text)`, ‏`say`, וב-finally `callEnded(at)`. אחרת — נזרק.
  - `WakeUp` / `RoomNoticed` כש-`call != null` — נזרקים, עם `log.info`.
  - `wakeAndSleep`: המפתח של ה-combine — data class פרטית עם `phase`, ‏`isListening`, ‏`isUnderstanding`, ‏`isAnswering`, ‏`call`. נרדם רק כש-`!isListening && !isUnderstanding && !isAnswering && call == null && phase == AWAKE`.

- [ ] **Step 1: Write the failing tests** (`HostProcessCallTest`, עם `TestParty` והמתג פועל):

```kotlin
@Test fun `called while asleep - he wakes, says the called line, and listens after it`()
    // host.called(t) → spoken == ["מה אתה רוצה??"]; call.stage == LISTENING
    // conversation ends with [user: "ג'ימיקלוד", סוכן: "מה אתה רוצה??"]
@Test fun `called while awake - the awake line`()
@Test fun `the call listens only after he finished the line`()
    // party.stageWhileSpeaking == [CALLED] (and it is not empty)
@Test fun `the answer - no filler, and the call ends after he answered`()
    // fillers with thinking = ["רגע."] recorded; in LISTENING: host.heardAnswer("תן לי משימה", null)
    // spoken == ["מה אתה רוצה??", <answer>]; while thinking call.stage == ANSWERING; afterwards call == null
@Test fun `a button press outside a call still gets a filler`()
@Test fun `nobody answered - the nobody line, in the conversation, then awake 6 seconds and asleep`()
@Test fun `not understood from the button during a call - what, I did not understand`()
    // in LISTENING: addHostEvent(Misheard) → last spoken == "מה? לא הבנתי."; call == null
@Test fun `a call heard before he finished speaking - dropped, nothing said, the call cleared`()
    // he speaks (spokeUntil = T); host.called(T + 500) → spoken unchanged; call == null
@Test fun `a call with the room switch off - dropped`()
@Test fun `a call while the button is held - dropped`()
@Test fun `a wake-up or a room wake during a call - dropped`()
    // a present player first (Player("רוני")), so a wake-up would reach the brain
    // in LISTENING: wakeNow(), roomNoticed("כוסית") → llm not called; spoken unchanged
@Test fun `the Called handling throws - the call is cleared, and the next call works`()
    // fillers over a DataFiles whose read() throws once → host.called(t) → call == null; host.called(t2) → the line is said
@Test fun `during a call he does not fall asleep`()
    // in LISTENING for 30 s → AWAKE; callEnded → SLEEPING after 6 s
```

- [ ] **Step 2: Run** `--tests 'com.aigame.HostProcessCallTest'` — Expected: FAIL (אין טיפול ב-`Called`).
- [ ] **Step 3:** מממשים לפי "Changes".
- [ ] **Step 4: Run** `:shared:test --rerun` — Expected: הכל עובר, כולל `HostProcessTest` הישן.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"The host answers a call by name"`

### Task 8: מי שמחכה לקריאה — השעון, החדר והפרצוף

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/process/WakeUpProcess.kt`
- Modify: `shared/src/main/kotlin/com/aigame/process/RoomProcess.kt`
- Modify: `shared/src/main/kotlin/com/aigame/viewmodel/PartyViewModel.kt`
- Test: `WakeUpProcessTest.kt`, `RoomProcessTest.kt`, `PartyViewModelTest.kt`

**Interfaces:**
- Changes: `WakeUpProcess` — `first { it.phase == SLEEPING && it.call == null }`.
- Changes: `RoomContext.hostIsFree` — וגם `call == null`. ‏`RoomContext.afterCall` (`@Volatile`) — לולאה חמישית ב-`RoomProcess`, ‏`followCalls()`: `call != null` → true; `call == null && phase == SLEEPING` → false. ‏`keepMissedWake` לא שומר כש-`afterCall`.
- Changes: `RoomProcess.record` — תנאי ההמתנה גם `!mic.isAnswering && (call == null || call.stage == ANSWERING)`.
- Changes: `toPartyUi` — `mic.isListening || mic.isAnswering` → `FaceMode.LISTENING`.
- Changes: ההערה בראש `RoomProcess` — "חמש לולאות", עם `followCalls`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// WakeUpProcessTest
@Test fun `when the time comes during a call he waits for it to end and for sleep`()
// RoomProcessTest
@Test fun `during a call the room agent finds him busy - and the wake is not kept`()
@Test fun `after a call, until he falls asleep, a refused wake is not kept`()
@Test fun `no room chunk opens while he says the line or listens`()
    // call in CALLED → advanceTimeBy(1_000) → !isRecordingRoom; same in LISTENING
@Test fun `while the answer microphone is still open the loop waits - it does not spin`()
    // host.called(1); listenForAnswer(1); microphone.startAnswer(); host.answering(1)
    // advanceTimeBy(1_000) returns (a spinning loop would hang runTest); !isRecordingRoom
    // endAnswer(false) → a chunk opens
@Test fun `a room chunk opens while he answers a call - and is cut when he speaks`()
// PartyViewModelTest
@Test fun `listening for an answer shows the listening face`()
```

- [ ] **Step 2: Run** את שלוש המחלקות — Expected: FAIL.
- [ ] **Step 3:** מממשים לפי ה-Interfaces.
- [ ] **Step 4: Run** `:shared:test --rerun` — Expected: הכל עובר.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"The clock, the room and the face wait for a call"`

### Task 9: הגלאי, הרפוזיטורי שלו, והחיבור

**Files:**
- Create: `shared/src/main/kotlin/com/aigame/speech/WakeWordDetector.kt`
- Create: `shared/src/main/kotlin/com/aigame/repository/WakeWordRepository.kt`
- Modify: `shared/src/main/kotlin/com/aigame/ServiceWiring.kt`, `shared/src/main/kotlin/com/aigame/repository/AppRepository.kt`
- Test: Create `shared/src/test/kotlin/com/aigame/WakeWordRepositoryTest.kt`; Modify `ServiceWiringTest.kt`

**Interfaces:**
- Produces: `interface WakeWordDetector { val isConfigured: Boolean; fun hears(pcm: ByteArray): Boolean; fun reset(); fun close() }`; `object NoWakeWordDetector` (לא מוגדר, תמיד false).
- Produces: `class WakeWordRepository(detector: WakeWordDetector)` עם `isConfigured`, ‏`hears(pcm): Boolean`, ‏`reset()` ו-`close()`, תחת lock אחד. אחרי `close` — `hears` מחזיר false ו-`reset` לא עושה כלום. חריגה מהגלאי — `log.error` פעם אחת, ו-false.
- Produces: `ServiceWiring.build(settings, dataDir, recognizer, wakeWord: WakeWordDetector = NoWakeWordDetector)`; `AppServices.wakeWord: WakeWordDetector` (פרמטר אחרון, עם ברירת מחדל). ‏`AppRepository(..., wakeWord: WakeWordDetector = NoWakeWordDetector)` → `val wakeWord = WakeWordRepository(wakeWord)`, ו-`close()` סוגר אותו.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `after close - not heard, and the detector is not asked`()
@Test fun `a detector that throws - not heard, and the next piece is heard`()
@Test fun `closing the app closes the detector`()   // testApp(..., wakeWord = fake); close() → fake.closed
// ServiceWiringTest
@Test fun `without a detector - nothing listens for his name`()   // build(...).wakeWord === NoWakeWordDetector
```

- [ ] **Step 2: Run** — Expected: לא מתקמפל.
- [ ] **Step 3:** מממשים. ‏`testApp` ב-`TestDoubles` מקבל `wakeWord: WakeWordDetector = NoWakeWordDetector`.
- [ ] **Step 4: Run** `:shared:test --rerun :desktopApp:test --rerun :androidApp:assembleDebug` — Expected: הכל עובר. `Main` ו-`MainActivity` לא השתנו.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"The wake-word detector interface, its repository and the wiring"`

### Task 10: רמת הרעש וזיהוי הדיבור — Kotlin טהור

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/audio/Pcm.kt`
- Create: `shared/src/main/kotlin/com/aigame/audio/NoiseFloor.kt`, `shared/src/main/kotlin/com/aigame/audio/SpeechEdges.kt`
- Test: `PcmTest.kt`; Create `NoiseFloorTest.kt`, `SpeechEdgesTest.kt`

**Interfaces:**
- Produces: `fun pcmRms(buf: ByteArray, n: Int = buf.size): Double` — RMS אמיתי, 0..1. ‏`pcmLevel` עובר להשתמש בה.
- Produces: `class NoiseFloor` — `@Synchronized add(rms: Double)` ו-`@Synchronized level(): Double`. האחוזון `NOISE_PERCENTILE` של הקטעים מ-`NOISE_WINDOW_MS` האחרונים (200 קטעים). לפני שנמדד משהו — `DEFAULT_NOISE`. לא פחות מ-`MIN_NOISE`.
- Produces: `enum class Edge { STARTED, ENDED }`; `class SpeechEdges { fun feed(rms: Double, noise: Double, pieceMs: Int = 50): Edge? }` — `STARTED` אחרי `SPEECH_START_MS` רצופים מעל `noise * START_RATIO`. אחרי זה `ENDED`, אחרי `SPEECH_END_MS` רצופים מתחת ל-`noise * END_RATIO`. ערך שבין שני הספים מאפס את ספירת השקט, ולא נחשב שקט. כל קצה יוצא פעם אחת.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `rms of a constant sample`()   // pcmRms(pcmOf(0.125)) ≈ 0.125
@Test fun `a short laugh does not raise the noise`()   // 200×0.01, 10×0.5 → level < 0.02
@Test fun `before anything is heard - the default noise`()
@Test fun `a silent room - not below the minimum`()   // 200×0.0 → MIN_NOISE
@Test fun `speech starts after 200 ms above the noise`()   // 3×0.1 → null, 4th → STARTED (noise 0.01)
@Test fun `in a loud room only speech above the noise counts`()   // noise 0.2: 0.3 → never STARTED; 0.6 → STARTED
@Test fun `a dip mid-sentence does not end it`()   // after STARTED: 0.02 (between 0.015 and 0.025) for 2 s → no ENDED
@Test fun `it ends after a second near the noise`()   // after STARTED: 20×0.01 → ENDED at the 20th
```

- [ ] **Step 2: Run** — Expected: לא מתקמפל.
- [ ] **Step 3:** מממשים.
- [ ] **Step 4: Run** — Expected: PASS, וגם `PcmTest` הישן.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"Noise level and speech edges"`

### Task 11: `WakeWordProcess` — הרעש, השם, ורשת הביטחון

**Files:**
- Create: `shared/src/main/kotlin/com/aigame/process/WakeWordProcess.kt`
- Modify: `shared/src/test/kotlin/com/aigame/TestDoubles.kt`
- Create: `shared/src/test/kotlin/com/aigame/WakeWordProcessTest.kt`

**Interfaces:**
- Consumes: משימות 2–4, 9, 10.
- Produces: `class WakeWordProcess(scope: CoroutineScope, states: AppStates, host: HostRepository, microphone: MicrophoneRepository, wakeWord: WakeWordRepository) : AppProcess(scope)`. גלאי לא מוגדר → `onStart` רושם ביומן ולא מפעיל כלום.
- Produces (בדיקות): `class FakeWakeWord : WakeWordDetector` ב-`TestDoubles.kt` — שומע כשהבית הראשון בקטע הוא 7; סופר `resets` ו-`asked`; דגל `closed`; `throwOnce`. (אם משימה 9 כבר כתבה כזה — משתמשים בו.) ‏`fun TestScope.sound(mic: FakeMicrophone, rms: Double, ms: Int)` — קטע של 50ms כל 50ms בזמן המדומה (`mic.audio(pcmOf(rms))`, ‏`advanceTimeBy(50)`).
- כל לולאה שמאזינה ל-`micAudio` — `launch(start = CoroutineStart.UNDISPATCHED)` (קטע בלי מאזין הולך לאיבוד). כל לולאה תופסת חריגה לכל פריט; `CancellationException` עוברת הלאה.
  - **רעש:** קטעים בלי `forAnswer` → `noise.add(pcmRms)`. קטע עם `at >= call.at` כשיש קריאה — לא נספר.
  - **שם:** קטעים בלי `forAnswer`. ‏`take` השתנה → `reset()`. כל קטע עובר ל-`hears` (שהגלאי יקבל רצף). שמע → אם השערים פתוחים: `host.called(at)`. בכל מקרה → `reset()`. השערים: `spokeUntil == null || at >= spokeUntil + NAME_ECHO_MS`; המתג פועל; לא `THINKING` / `SPEAKING`; לא `isListening` / `isUnderstanding`; ‏`enrolling == null`; ‏`call == null`.
  - **רשת ביטחון:** `hostState.map { it.call?.at }.distinctUntilChanged().collectLatest { at -> if (at != null) { delay(SAFETY_NET_MS); host.callEnded(at) } }`.
- הכרעה בתוכנית: למסמך העיצוב יש `now` מוזרק, אבל אף לולאה לא צריכה אותו — הזמנים מגיעים מ-`at` של הקטעים ומ-`delay`. לכן אין `now`.
- הבדיקות: `MicrophoneRepository` ו-`HostRepository` אמיתיים עם `now = { testScheduler.currentTime }`, התהליך על `backgroundScope`, והמתג פועל. מקדמים זמן עם `advanceTimeBy` / `runCurrent` — לא `advanceUntilIdle`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `without a detector - nothing listens`()
@Test fun `the name in a room piece - a call`()   // startRoomChunk(); mic.audio(name) → call == Call(t, CALLED)
@Test fun `not listening for the name - switch off, thinking, speaking, button held, understanding, enrolling`()
@Test fun `a name piece that arrives after the switch went off - not a call`()
    // mic.audio(name); switch off; runCurrent() → no call
@Test fun `a piece recorded right after he spoke - not a call, even when it arrives late`()
    // MicrophoneRepository with its own `micClock`: the piece is stamped inside the echo window after spokeUntil,
    // while the scheduler is already past it
@Test fun `a second name during a call - no second call`()          // Review Focus 3
@Test fun `a new chunk resets the detector`()                        // fake.resets grows when take changes
@Test fun `the noise level follows the room, and stops at the name`()
    // quiet pieces, then the name, then loud pieces in the same chunk → the noise level stays the quiet one
@Test fun `the safety net clears a call left in CALLED after 2 minutes`()
@Test fun `the safety net clears a call left in ANSWERING after 2 minutes`()
```

- [ ] **Step 2: Run** `--tests 'com.aigame.WakeWordProcessTest'` — Expected: לא מתקמפל.
- [ ] **Step 3:** מממשים את שלוש הלולאות. (את "קריאות" — במשימה 12; כאן `onStart` לא מפעיל אותה עדיין.)
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"WakeWordProcess hears his name"`

### Task 12: `WakeWordProcess` — ההקשבה לתשובה

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/process/WakeWordProcess.kt`
- Test: `shared/src/test/kotlin/com/aigame/WakeWordProcessTest.kt`

**Interfaces:**
- Produces: הלולאה הרביעית, **קריאות**: `hostState.mapNotNull { it.call?.takeIf { c -> c.stage == LISTENING }?.at }.distinctUntilChanged().collect { at -> runCall(at) }`.
- `runCall(at)` — ב-try/finally (ה-catch — במשימה 13). **במשימה הזו** מסלולי הכפתור (`Button`, ‏`isAnswering` ירד, ‏`NOT_MINE`) עוד לא ממומשים: יוצאים ל-finally. משימה 13 משלימה אותם.
  1. נרשמים לקטעי ההקשבה **לפני** `startAnswer`: `val pieces = Channel<MicAudio>(UNLIMITED)` ו-`val feed = launch(start = UNDISPATCHED) { micAudio.collect { if (it.forAnswer) pieces.trySend(it) } }`. אחרי `Opened(take)` — רק קטעים עם ה-`take` הזה.
  2. `startAnswer()`: ‏`NoMic` → `nobodyAnswered(at)`, יוצאים. ‏`Button` → ישר לשלב 5.
  3. מחכים, בבת אחת, לארבעה דברים (למשל `select`, או זרם אחד מ-`combine(hostState, microphoneState)` יחד עם הקטעים): קטע חדש; הקריאה כבר לא (`at`, `LISTENING`); ‏`isAnswering` ירד בלי שסגרנו; ושני השעונים.
     - קטע עם `at < spokeUntil + ANSWER_ECHO_MS` — לא נספר. אחרים → `edges.feed(pcmRms, noise.level())`.
     - **השעונים:** `START_WITHIN_MS` ו-`MAX_ANSWER_MS` נמדדים ב-`delay` / `withTimeout` מהרגע ש-`startAnswer` חזר. ‏`START_WITHIN_MS` מתבטל כשמגיע `STARTED`.
  4. ההחלטות:
     - הקריאה עזבה → `endAnswer(false)`, בלי "לא ענו", יוצאים.
     - `isAnswering` ירד (הכפתור לקח) → לשלב 5.
     - 5 שניות בלי `STARTED` → `endAnswer(false)`: ‏`NOTHING` → `nobodyAnswered(at)`; ‏`NOT_MINE` → לשלב 5.
     - `ENDED`, או 15 שניות → `endAnswer(true)`: ‏`SENT` → לשלב 5; ‏`NOTHING` → `nobodyAnswered(at)`; ‏`NOT_MINE` → לשלב 5.
  5. מחכים כל עוד `isListening` או `isUnderstanding`, ואז עוד `AFTER_UNDERSTANDING_MS` — או עד שהקריאה עוזבת את (`at`, `LISTENING`), מה שבא קודם.
  - **finally:** `feed.cancel()`; ‏`endAnswer(false)` (לא עושה כלום אם לא שלנו); הקריאה עדיין (`at`, `LISTENING`) → `callEnded(at)`. ‏`log.info` עם `firstPiece.at - spokeUntil`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `spoke then went quiet - the answer recording is sent`()
@Test fun `nobody spoke for 5 seconds - nobody answered`()
@Test fun `spoke without a pause - closed after 15 seconds`()
@Test fun `an instant short answer counts`()                         // 0.3 s loud from spokeUntil + 250 ms → SENT
@Test fun `the echo right after he spoke does not count`()          // loud only in the first 250 ms → nobody answered
@Test fun `in a loud room only speech above the noise counts`()     // Review Focus 1: noise 0.2; 0.3 → nobody answered; 0.6 → sent
@Test fun `spoke, but the recording was too short - nobody answered`()   // mic.next = { null } → NOTHING → NobodyAnswered
@Test fun `the call left listening - the microphone closes at once`()
    // loud pieces first (STARTED), then host.answering(at) → mic.stops grows; answerRecordings empty; no NobodyAnswered
@Test fun `no microphone - nobody answered`()
@Test fun `the room switch turned off mid-listening - the answer is still sent`()
```

- [ ] **Step 2: Run** — Expected: FAIL.
- [ ] **Step 3:** מממשים את `runCall` לפי ה-Interfaces.
- [ ] **Step 4: Run** `:shared:test --rerun` — Expected: הכל עובר.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"WakeWordProcess listens for the answer"`

### Task 13: `WakeWordProcess` — הכפתור, חריגות ועצירה

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/process/WakeWordProcess.kt`
- Test: `shared/src/test/kotlin/com/aigame/WakeWordProcessTest.kt`

**Interfaces:**
- Consumes: משימה 12. אין ממשקים חדשים: משלימים את מסלולי הכפתור ב-`runCall` ואת ה-catch.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `the button takes over - no nobody answered, even a moment before 5 seconds`()
    // startListening() at 4.95 s → no NobodyAnswered; after stopListening(true): recordings has it, answerRecordings empty
@Test fun `the button held when listening starts - its recording is the answer`()
    // startListening() before LISTENING; hold 8 s → no NobodyAnswered, still LISTENING
    // stopListening(true) → recordings has it; the call closes only after isUnderstanding drops, plus 2 s
@Test fun `the button held when listening starts, then cancelled - the call ends quietly`()   // Review Focus 5
@Test fun `the button recording came out too short - the call ends quietly`()   // mic.next = { null }
@Test fun `enrollment took the answer - the call ends quietly`()
@Test fun `understanding went up and down with no answer - the call ends quietly after 2 seconds`()
@Test fun `an exception inside a call - the call ends at once and the next call works`()
    // mic.next = { error("נפל") } on the first answer; the second call has a working mic
@Test fun `stopping the process mid-listening closes the microphone`()   // Review Focus 4: stop() → !isAnswering, mic.stops grows
```

- [ ] **Step 2: Run** `--tests 'com.aigame.WakeWordProcessTest'` — Expected: FAIL בבדיקות הכפתור ובבדיקת החריגה. `stopping the process mid-listening` עשויה לעבור כבר — ה-finally ממשימה 12 רץ גם בביטול, וזה בסדר.
- [ ] **Step 3:** מממשים את מסלולי הכפתור (שלבים 2, 4 ו-5 של `runCall` במשימה 12), ו-catch לכל קריאה: `log.error`, ו-`CancellationException` עוברת הלאה.
- [ ] **Step 4: Run** `:shared:test --rerun` — Expected: הכל עובר.
- [ ] **Step 5: Commit** — רק אחרי אישור: `"WakeWordProcess: the button, failures and stopping"`

### Task 14: מקצה לקצה

**Files:**
- Create: `shared/src/test/kotlin/com/aigame/CalledByNameTest.kt`

**Interfaces:**
- Consumes: הכל. `TestParty` (המארח, על ה-scope שלו), עם `FillerRepository` שבו `thinking = ["רגע."]` מוקלט (TTS שמחזיר `text.toByteArray()`, ואז `prepare()`), כמו ב-`HostProcessTest`. על אותו `party.appStateManager` ואותו `party.host`: ‏`MicrophoneRepository` עם `now = { testScheduler.currentTime }`; ‏`MemoryRepository(party.appStateManager, MemoryStorage(dir))` נוסף; ‏`RecordingProcess` עם STT מזויף; ‏`WakeWordProcess` עם `FakeWakeWord`. שני התהליכים על `backgroundScope`.
- בלי `RoomProcess` (יש לו לולאות אינסופיות עם `delay`): הבדיקה פותחת חתיכה של החדר בעצמה (`microphone.startRoomChunk()`), ושולחת בה את קטע השם. מקדמים זמן עם `advanceTimeBy` / `runCurrent`.

- [ ] **Step 1: Write the tests**

```kotlin
@Test fun `called by name - the line, the answer heard, and an answer without a filler`()
    // name piece → spoken[0] == "מה אתה רוצה??" → loud then quiet pieces → stt "תן לי משימה"
    // → spoken == ["מה אתה רוצה??", <answer>]; no "רגע."; call == null; conversation has the name, the line, the request
@Test fun `called by name and nobody answers - "טוב, לא משנה." then asleep`()
@Test fun `text typed while he still says the line - one answer`()   // Review Focus 2
    // host.called(t) and host.hear("תן לי משימה") before runCurrent → one answer; answerRecordings empty;
    // no "טוב, לא משנה."; !isAnswering at the end
@Test fun `text typed mid-listening - the microphone closes, one answer`()
    // loud pieces until STARTED, then host.hear(...) → mic.stops grows; answerRecordings empty; one answer
@Test fun `the button mid-listening - one recording, the answer, no filler`()
    // stt "תן לי משימה" → spoken == [line, answer]; no "רגע."; exactly one recording
@Test fun `the button pressed and released at once, not understood - what, I did not understand`()
    // startListening(); stopListening(true) with no runCurrent between; stt null
    // → last spoken == "מה? לא הבנתי."; never "טוב, לא משנה."
@Test fun `the room switch turned off mid-listening - the answer is spoken`()
```

- [ ] **Step 2: Run** `--tests 'com.aigame.CalledByNameTest'` — Expected: PASS, כי הכל כבר בנוי. בדיקה שנכשלת כאן היא באג חיבור בין המשימות: מתקנים אותו ב-TDD במשימה שאחראית עליו.
- [ ] **Step 3: Run** `:shared:test --rerun :desktopApp:test --rerun :androidApp:assembleDebug`, ‏`diff -r desktopApp/src/main/kotlin/com/aigame/view androidApp/src/main/kotlin/com/aigame/view` — Expected: הכל עובר, וה-diff ריק.
- [ ] **Step 4: Commit** — רק אחרי אישור: `"A call by name, end to end"`

### Task 15: תיעוד

**Files:**
- Modify: `CLAUDE.md` — בטבלת השכבות, בשורת `process/`: `WakeWordProcess`, ושהוא עוד לא מופעל.
- Modify: `README.md` — טבלת הרפוזיטורים (`WakeWordRepository`), טבלת התהליכים (`WakeWordProcess`, עוד לא מופעל), ועץ המודולים (`speech/WakeWordDetector`, ‏`audio/NoiseFloor`, ‏`audio/SpeechEdges`, ‏`objects/CallTiming`).
- Modify: ההערות בראש `MicrophoneRepository` (הבעלים השלישי, `micAudio`, ‏`answerRecordings`) ו-`HostRepository` (מצב הקריאה והפונקציות שלו).

- [ ] **Step 1:** מעדכנים.
- [ ] **Step 2: Run** `:shared:test --rerun` — Expected: הכל עובר.
- [ ] **Step 3: Commit** — רק אחרי אישור: `"Docs: WakeWordProcess and the call state"`

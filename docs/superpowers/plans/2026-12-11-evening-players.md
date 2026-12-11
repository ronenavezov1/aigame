# מסך "ערב" ומסך "שחקנים" — תוכנית

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** טביעת הקול נשמרת בתוך השחקן. אפשר למחוק שחקן ולהתחיל ערב חדש. שני הפאנלים הופכים ל"ערב" ול"שחקנים",
ולכל אחד ViewModel משלו.

**Architecture:**
1. **השמירה:** `Player.voiceprint` ב-`players.json`. ‏`voices.json` יוצא, עם העברה חד-פעמית.
2. **הרפוזיטורים:** ‏`MemoryRepository` מקבל `setVoiceprint`, ‏`deletePlayer` ו-`newEvening`. ‏`VoiceprintRepository` רק מחשב ומזהה.
3. **החיבור:** ‏`RecordingProcess` מעביר את הטביעה מ-`VoiceprintRepository` ל-`MemoryRepository`.
4. **ה-ViewModels:** ‏`UiState` ו-`UiEvent` מתחלקים לשלושה ViewModels.
5. **המסכים:** ‏`EveningPanel` ו-`PlayersPanel`, בשתי האפליקציות.

**Tech Stack:** Kotlin 2.4.21, kotlinx-serialization 1.11.0, kotlinx-coroutines 1.11.0, Compose.

**Spec:** `docs/superpowers/specs/2026-12-11-evening-players-design.md`

## Global Constraints

- **הרצת הבדיקות:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`. נקודת המוצא: 118 עוברות. מריצים מאפס.
- **רק רפוזיטורים כותבים,** ורק תהליך מחבר בין רפוזיטורים. ViewModel מחזיק רק את `AppRepository`.
- **השם בקובץ:** `"טביעת קול"`. ‏`null` פירושו שאין טביעה. ‏`voices.json` הישן משנה את שמו ל-`voices.json.old` ולא נמחק.
- **שני העותקים של `view/` זהים:** `diff -r` ריק.
- **שואלים את המשתמש לפני:** commit והתקנה על הטאבלט.

## Review Focus

1. **ההעברה מ-`voices.json` על הנתונים האמיתיים במחשב:** 6 טביעות, 9 שחקנים. אסור לאבד טביעה של שחקן קיים.
   ההגנה: בדיקה במשימה 1, וגיבוי של `data/` לפני ההרצה במשימה 4.
2. **ערב חדש באמצע תור של המארח.** המצב מתאפס בזמן שהמוח חושב. התשובה עוד תיכנס לשיחה, וזה בסדר, והשעון מגריל
   מחדש. הבדיקה: ביד, במשימה 4.
3. **מחיקת שחקן שבאמצע איתחול קול.** ההקלטה שתגיע אחר כך לא מוצאת שחקן, ו-`setVoiceprint` לא עושה כלום.
   הבדיקה: משימה 1.
4. **האישור:** לחיצה אחת על 🗑 או על "ערב חדש" לא מוחקת כלום. הבדיקה: ביד, במשימה 4.

---

### Task 1: טביעת הקול בתוך השחקן; מחיקה וערב חדש ברפוזיטורי

**Files:**
- Modify:
  - `objects/Player.kt` (`voiceprint`)
  - `state/VoiceprintState.kt` (יוצא `voiceprints`)
  - `storage/MemoryStorage.kt` (ההעברה)
  - `storage/Stores.kt` (יוצא `VoiceprintStore`)
  - `repository/MemoryRepository.kt`, `repository/VoiceprintRepository.kt`, `repository/AppRepository.kt` (יוצא `voiceprintStore`)
  - `process/RecordingProcess.kt` (מקבל `memory`)
  - `ServiceWiring.kt`, `Main.kt`, `MainActivity.kt`
  - `desktopApp/src/test/.../LiveVoiceprintCheck.kt`
  - `PartyViewModel.kt`: ‏`enrolled` מגיע מ-`player.voiceprint != null`
- Delete: `storage/VoiceprintStorage.kt`, ו-`InMemoryVoiceprintStore` מ-`TestDoubles.kt`
- Test: `MemoryStorageTest`, `MemoryRepositoryTest`, `VoiceprintRepositoryTest`, `RecordingProcessTest`

**Interfaces:**
- Produces:
  ```kotlin
  // Player
  @SerialName("טביעת קול") val voiceprint: List<Float>? = null
  // MemoryRepository
  fun setVoiceprint(name: String, vector: List<Float>)   // אין שחקן כזה — לא עושה כלום
  fun deletePlayer(name: String)
  fun newEvening()   // משימות/יכולות/הגרלות מתאפסות, present = false לכולם, clock = PartyClock(התחלה עכשיו, טווח נשאר), שיחה ריקה
  // VoiceprintRepository(stateManager, recognizer)
  data class Enrolled(val name: String, val vector: List<Float>)
  fun enroll(wav: ByteArray): Enrolled?   // מצליח — מנקה את enrolling; נכשל — problem, ו-null
  // RecordingProcess(scope, states, host, memory, microphone, speech, voiceprints)
  ```

- [ ] **Step 1: בדיקות נכשלות**

```kotlin
// MemoryStorageTest
@Test fun `a player's voiceprint is saved inside players json`()
// savePlayers(Player("דנה", voiceprint = listOf(1f, 2f))) → טעינה מחדש מחזירה את [1, 2]; ב-players.json יש "טביעת קול"
@Test fun `an old voices json moves into the players and is kept as voices json old`()
// players.json עם דנה ורוני; voices.json עם דנה ועם "זר" → אחרי load: לדנה יש טביעה, לרוני null, "זר" לא נוסף;
// voices.json לא קיים, voices.json.old קיים, ו-players.json שנשמר כבר מכיל את הטביעה של דנה

// MemoryRepositoryTest
@Test fun `a voiceprint is saved on its player`()
// addPlayer(דנה); setVoiceprint("דנה", [1,2]) → ב-state וב-store. setVoiceprint("אין כזה", …) → אין שינוי
@Test fun `deleting a player removes them and their voiceprint`()
// דנה עם טביעה + רוני; deletePlayer("דנה") → רק רוני, ב-state וב-store
@Test fun `a new evening keeps who they are and clears the evening`()
// דנה: רקע, אופי, פנייה, טביעה, משימות, יכולות, picks=3, present=true; clock עם wakeCount=4, nextWakeAt, טווח 2–5; שיחה
// → newEvening(): רקע/אופי/פנייה/טביעה נשארים; משימות/יכולות ריקות, picks=0, present=false;
//   clock: wakeCount=0, nextWakeAt=null, טווח 2–5; שיחה ריקה; הכל נשמר ב-store
```

‏`VoiceprintRepositoryTest` עובר לעבוד מול השחקנים:
- הטביעות של הבדיקות נכנסות כ-`Player.voiceprint` ב-`hostMemoryState`.
- `enroll` מחזיר `Enrolled`.
- הבדיקה `voiceprints survive a restart` נמחקת, כי הבדיקה החדשה של `players.json` מכסה אותה.

‏`RecordingProcessTest`: הבדיקה `during setup the recording becomes a voiceprint` בודקת עכשיו שלשחקן ב-`hostMemoryState`
יש `voiceprint`.

- [ ] **Step 2:** להריץ את הבדיקות. מצפים לשגיאת קומפילציה.
- [ ] **Step 3: המימוש,** לפי ה-Interfaces.
  - **ההעברה ב-`MemoryStorage.load()`:** קוראים את `voices.json` עם `FileStore`, ממזגים לפי שם, שומרים את `players.json`,
    ואז `Files.move` ל-`voices.json.old`.
  - **`identify`:** מסנן את מי שנוכח ויש לו טביעה.
- [ ] **Step 4:** להריץ את כל הבדיקות ואת `:androidApp:assembleDebug`. מצפים ל-122 בדיקות (118, ועוד 5 חדשות, פחות 1 שנמחקה).
- [ ] **Step 5:** commit: `Keep each player's voiceprint in players.json; delete a player; start a new evening`

---

### Task 2: שלושה ViewModels

**Files:**
- Modify:
  - `viewmodel/PartyViewModel.kt`: `PartyUi`, `PartyEvent`, `toPartyUi`.
  - `viewmodel/UiState.kt`: נמחק, והטיפוסים עוברים לקובץ של כל ViewModel.
- Create: `viewmodel/EveningViewModel.kt` (`EveningUi`, `EveningEvent`, `toEveningUi`), `viewmodel/PlayersViewModel.kt` (`PlayersUi`, `PlayerRow`, `PlayersEvent`, `toPlayersUi`)
- Test: `PartyViewModelTest`. חדשים: `EveningViewModelTest`, `PlayersViewModelTest`

**Interfaces:**
- Produces: הטבלה מהעיצוב ("שלושה ViewModels"). כל אחד הוא
  `class XViewModel(appRepository: AppRepository, scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default))`,
  עם `val state: StateFlow<XUi>`, `fun onEvent(event: XEvent)` ו-`fun close()`.

- [ ] **Step 1: בדיקות נכשלות. ההעברות מ-`PartyViewModelTest`:**
  - `during setup the panel knows if it is recording or processing` עוברת ל-`PlayersViewModelTest`.
  - שתי בדיקות טווח ההתעוררות עוברות ל-`EveningViewModelTest`.
  - בדיקת ההודעה נקראת עכשיו `without speech recognition - the notice points to the evening screen, not a key`,
    ומצפה ל-"ב'ערב'".

```kotlin
// EveningViewModelTest
@Test fun `the evening screen shows who is here, the log and the next wake`()
// toEveningUi: present = שמות הנוכחים בלבד; recent = 12 השורות האחרונות "מי: טקסט"; nextWake = clockText
@Test fun `a new evening from the screen clears the evening`()
// onEvent(NewEvening); runCurrent() → משימות ריקות ו-wakeCount=0 ב-state

// PlayersViewModelTest
@Test fun `the players screen shows who is here and who has a voiceprint`()
// toPlayersUi: שורה לכל שחקן, present, ו-enrolled = voiceprint != null
@Test fun `deleting from the screen removes the player`()
// onEvent(DeletePlayer("דנה")); runCurrent() → אין דנה ב-state
```

- [ ] **Step 2:** להריץ את הבדיקות. מצפים לשגיאת קומפילציה.
- [ ] **Step 3: המימוש.** `HostProcess.NO_EARS` מקבל אותו נוסח, "…אפשר להקליד ב'ערב'".
- [ ] **Step 4:** להריץ את כל הבדיקות. מצפים ל-126 (122 ועוד 4). שתי האפליקציות לא יתקמפלו עד משימה 3, ולכן
  מריצים רק את `:shared:test`.
- [ ] **Step 5:** commit, ביחד עם משימה 3. זו נקודת הקומפילציה הראשונה של כל הפרויקט.

---

### Task 3: המסכים בשתי האפליקציות

**Files:**
- **Move:** ב-`desktopApp`, ‏`view/DevPanel.kt` נקרא `view/EveningPanel.kt`, ו-`view/VoicePanel.kt` נקרא `view/PlayersPanel.kt`.
  אחרי השינויים, מעתיקים את כל `view/` ל-`androidApp`.
- **Modify:**
  - `view/PartyScreen.kt`: הכפתורים "🌙 ערב" ו-"👥 שחקנים", F1 ו-F2, ושלושה ViewModels.
  - `Main.kt`, `MainActivity.kt`: יוצרים שלושה ViewModels וסוגרים אותם.

**מה במסכים:**
- **`EveningPanel`:**
  - כל מה שהיה בפאנל הפיתוח, מ-`EveningUi`.
  - בתחתית, **"🌙 ערב חדש"**. לחיצה מחליפה אותו ב-"בטוח? כל המשימות וההגרלות יתאפסו [כן] [לא]". רק "כן" שולח `NewEvening`.
- **`PlayersPanel`:**
  - מה שהיה ב-`VoicePanel`, מ-`PlayersUi`.
  - בכל שורה 🗑. לחיצה מחליפה את השורה ב-"למחוק את דנה וטביעת הקול שלה? [כן] [לא]".

- [ ] **Step 1:** ההעברות והשינויים.
- [ ] **Step 2:** להריץ את כל הבדיקות ואת `:androidApp:assembleDebug`. מצפים ל-126 ולבנייה מוצלחת. ‏`diff -r` על שתי
  תיקיות `view/` ריק.
- [ ] **Step 3:** commit למשימות 2 ו-3: `Evening and players screens, each with its own view model`

---

### Task 4: הרצה, טאבלט ותיעוד

- [ ] **Step 1: לגבות את `data/`:** `mkdir -p data/backup-2026-12-11 && cp data/*.json data/backup-2026-12-11/`. הגיבוי בתוך `data/`, שנמצאת ב-`.gitignore`, ומאמתים את זה ב-`git check-ignore data/backup-2026-12-11`. תיקייה בשם `data.backup-…` הייתה נכנסת ל-git, כי הכלל `data/` לא תופס אותה.
- [ ] **Step 2: במחשב** (`:desktopApp:run`):
  - ב-`players.json` יש טביעות לאותם 6 שחקנים שהיו ב-`voices.json`, ו-`voices.json.old` קיים.
  - "👥 שחקנים": למחוק שחקן ניסיון. לחיצה אחת לא מוחקת, רק "כן".
  - "🌙 ערב": ערב חדש. השחקנים וטביעות הקול נשארים, כולם "לא הגיע", ו"התעוררות הבאה" חדשה.
  - איתחול קול לשחקן, ואחר כך זיהוי.
- [ ] **Step 3: לשאול את המשתמש, ואחרי אישור להתקין על הטאבלט.** אותן בדיקות.
- [ ] **Step 4:**
  - **`CLAUDE.md`:** הפרק ViewModel: שלושה ViewModels, וכל אחד מחזיק רק את `AppRepository`. בטבלת השכבות מתווסף
    `storage/`: טביעת הקול בתוך השחקן.
  - **`README.md`:**
    - טבלת המקשים: F1 / "🌙 ערב" ו-F2 / "👥 שחקנים".
    - עץ הקבצים.
    - בלי `voices.json`.
- [ ] **Step 5:** לבדוק שאין מפתחות בקבצים, ואז commit: `Document the evening and players screens`

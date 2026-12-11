# טווח ההתעוררות בפאנל הפיתוח — תוכנית

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** משנים את טווח ההתעוררות מתוך פאנל הפיתוח. הטווח נשמר ב-`party.json` ותופס מיד, במחשב ובטאבלט.

**Architecture:** שני שדות חדשים ב-`PartyClock`. הדרך בקוד:
1. `DevPanel` שולח `UiEvent.SetWakeRange`.
2. `PartyViewModel` מעביר אותו ל-`MemoryRepository.setWakeRange`, שמעדכן את ה-state ושומר.
3. `WakeUpProcess` מאזין לשינוי ומגריל מחדש את מועד ההתעוררות.

**Tech Stack:** Kotlin 2.4.21, kotlinx-coroutines 1.11.0, kotlinx-serialization 1.11.0, Compose.

**Spec:** `docs/superpowers/specs/2026-12-11-wake-range-design.md`

## Global Constraints

- **הרצת הבדיקות:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`. נקודת המוצא: 112 עוברות. מריצים מאפס.
- **ב-`party.json`:** השמות `"התעוררות מדקה"` / `"התעוררות עד דקה"`, בדקות. `null` פירושו שלא נשמר טווח.
- **הטווח:** לפחות 1 דקה, והמקסימום לא קטן מהמינימום.
- **ברירת המחדל לא משתנה:** אם לא נשמר טווח, הטווח מה-`.env`, ואם גם שם אין, 5–10.
- **שני עותקי `DevPanel` זהים:** `diff -r` על שתי תיקיות ה-`view/` לא מחזיר כלום.
- **שואלים את המשתמש לפני:** commit והתקנה על הטאבלט.

## Review Focus

1. **`party.json` ישן,** בלי השדות החדשים, נטען כמו קודם. ההגנה: ערכי ברירת מחדל `null`. הבדיקה: משימה 1.
2. **שינוי הטווח קורה באמצע המתנה ארוכה.** ההתעוררות צריכה לבוא מהטווח החדש, ולא ממה שהוגרל קודם. הבדיקה: משימה 1.
3. **"שמור" כששדה ריק או לא מספר.** הכפתור לא לחיץ, ושום דבר לא נשלח. הבדיקה: משימה 3, ביד.
4. **הטווח שנשמר בטאבלט שורד עדכון של האפליקציה.** הוא נמצא ב-`party.json` שב-`filesDir`, וזה לא משתנה בעדכון. הבדיקה: משימה 3.

---

### Task 1: הטווח השמור, הרפוזיטורי והשעון המעורר

**Files:**
- Modify: `shared/src/main/kotlin/com/aigame/objects/PartyClock.kt`, `shared/src/main/kotlin/com/aigame/repository/MemoryRepository.kt`, `shared/src/main/kotlin/com/aigame/process/WakeUpProcess.kt`
- Test: `shared/src/test/kotlin/com/aigame/MemoryRepositoryTest.kt`, `MemoryStorageTest.kt`, `WakeUpProcessTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  // PartyClock
  @SerialName("התעוררות מדקה") val wakeMinMinutes: Int? = null
  @SerialName("התעוררות עד דקה") val wakeMaxMinutes: Int? = null
  fun wakeSchedule(default: WakeSchedule): WakeSchedule   // שמור (בדקות → מילישניות) אם שניהם לא null, אחרת default
  // MemoryRepository
  fun setWakeRange(minMinutes: Int, maxMinutes: Int)      // min ≥ 1, max ≥ min; state + saveClock
  ```

- [ ] **Step 1: בדיקות נכשלות**

```kotlin
// MemoryRepositoryTest
@Test fun `a new wake range is saved, with at least one minute and max not below min`()
// setWakeRange(3, 7) → clock 3/7 ב-state וב-store.load(). setWakeRange(0, 0) → 1/1. setWakeRange(6, 2) → 6/6.

// MemoryStorageTest
@Test fun `an old party file without a wake range loads with none`()
// party.json בלי השדות → clock.wakeMinMinutes == null, ו-wakeSchedule(WakeSchedule(1, 2)) == WakeSchedule(1, 2)

// WakeUpProcessTest
@Test fun `a saved range is used instead of the default`()
// לפני start: updateHostMemory { clock = PartyClock(wakeMinMinutes = 3, wakeMaxMinutes = 3) }. ברירת המחדל דקה.
// advanceTimeBy(60_001): לא צלצל. advanceTimeBy(120_000): צלצל פעם אחת.
@Test fun `a new range re-draws the next wake right away`()
// clockOfOneMinute(). advanceTimeBy(30_000). memory.setWakeRange(3, 3). advanceTimeBy(31_000): לא צלצל, כלומר מה שהוגרל
// קודם בוטל. nextWakeAt - System.currentTimeMillis() בין 170_000 ל-180_000. advanceTimeBy(150_000): צלצל פעם אחת.
```

- [ ] **Step 2:** להריץ את הבדיקות. מצפים לשגיאת קומפילציה.
- [ ] **Step 3: המימוש.**
  - **`schedule()`** מגריל מתוך `clock.wakeSchedule(schedule)`, כלומר הטווח השמור אם יש.
  - **לולאה שנייה ב-`onStart`:** מאזינה לשינוי הטווח, ומגרילה מחדש בכל שינוי.

    ```kotlin
    stateManager.hostMemoryState.map { it.clock.wakeMinMinutes to it.clock.wakeMaxMinutes }
        .distinctUntilChanged().drop(1).collect { schedule() }
    ```

  - **הלולאה הראשית מחכה עד המועד, או עד שהמועד משתנה.** אם השתנה, היא מתחילה לחכות מחדש:

    ```kotlin
    val moved = withTimeoutOrNull(wait) { stateManager.hostMemoryState.first { it.clock.nextWakeAt != at } }
    if (moved != null) { at = moved.clock.nextWakeAt ?: schedule(); continue }
    ```

- [ ] **Step 4:** להריץ את כל הבדיקות. מצפים ל-116.
- [ ] **Step 5:** commit, אחרי אישור: `Save a wake range in party.json; the clock re-draws when it changes`

---

### Task 2: מהפאנל אל הרפוזיטורי

**Files:**
- Modify:
  - `shared/src/main/kotlin/com/aigame/repository/AppRepository.kt`: מוסיפים `val defaultWake: WakeSchedule` אחרי `hostName`.
  - `viewmodel/UiState.kt`: מוסיפים `wakeMinMinutes: Int`, `wakeMaxMinutes: Int`, ו-`UiEvent.SetWakeRange(minMinutes: Int, maxMinutes: Int)`.
  - `viewmodel/PartyViewModel.kt`: `toUi` מקבל `defaultWake`. ‏`SetWakeRange` עובר ל-`memory.setWakeRange`.
  - `desktopApp/.../Main.kt` ו-`androidApp/.../MainActivity.kt`: מעבירים `services.wakeSchedule` ל-`AppRepository`. ‏`WakeUpProcess` מקבל את `app.defaultWake`.
  - `view/DevPanel.kt`, בשני העותקים: השורה "מתעורר כל [ ] עד [ ] דקות [שמור]". השדות מתחילים מ-`state`, ומקבלים ספרות בלבד. "שמור" לחיץ רק כששני השדות מספרים.
  - כל מקום שבונה את `AppRepository`, כולל הבדיקות.
- Test: `shared/src/test/kotlin/com/aigame/PartyViewModelTest.kt`

- [ ] **Step 1: בדיקות נכשלות**

```kotlin
@Test fun `the panel shows the saved wake range, otherwise the default`()
// toUi(... clock בלי טווח ..., defaultWake = WakeSchedule(5 דק', 10 דק')) → 5/10. clock עם 2/4 → 2/4.
@Test fun `saving a wake range from the panel reaches the clock`()
// כמו בדיקת ה-ViewModel הקיימת: onEvent(SetWakeRange(2, 4)); runCurrent() → state.value 2/4, ו-clock ב-state 2/4.
```

- [ ] **Step 2:** להריץ את הבדיקות. מצפים לשגיאת קומפילציה.
- [ ] **Step 3:** המימוש לפי רשימת הקבצים.
- [ ] **Step 4:** להריץ את כל הבדיקות ואת `:androidApp:assembleDebug`. מצפים ל-118 בדיקות ולבנייה מוצלחת. ‏`diff -r` על שתי תיקיות ה-`view/` ריק.
- [ ] **Step 5:** commit, אחרי אישור: `Set the wake range from the dev panel`

---

### Task 3: הרצה, טאבלט ותיעוד

- [ ] **Step 1: במחשב** (`:desktopApp:run`):
  - F1, ובשדות מופיע 1 עד 5, כמו ב-`.env`.
  - משנים ל-2 עד 2 ושומרים. "התעוררות הבאה" זז לבעוד כשתי דקות.
  - אחרי הפעלה מחדש עדיין 2 עד 2.
  - בודקים ש-"שמור" לא לחיץ כששדה ריק.
- [ ] **Step 2: לשאול את המשתמש, ואחרי אישור להתקין על הטאבלט** (`:androidApp:installDebug`):
  - אותה בדיקה דרך "⌨ פיתוח".
  - אחרי שמירה, ב-`party.json` (‏`adb shell run-as com.aigame cat files/party.json`) מופיעים שני השדות.
- [ ] **Step 3:** ב-`README.md`, בטבלת המקשים: F1 / "⌨ פיתוח" כולל גם את טווח ההתעוררות.
- [ ] **Step 4:** לבדוק שאין מפתחות בקבצים, ואז commit, אחרי אישור: `Document the wake range in the dev panel`

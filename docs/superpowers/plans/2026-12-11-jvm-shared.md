# שלוש תיקיות — תוכנית

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** שלושה מודולים: `shared` (ספריית Kotlin/JVM בלי מסך ובלי פלטפורמה), `desktopApp` ו-`androidApp`, ולכל אפליקציה עותק משלה של המסך. המשחק מתנהג בדיוק כמו היום.

**Architecture:** ההעברה בארבעה שלבים. אחרי כל שלב הכל נבנה והבדיקות עוברות:
1. ה-ViewModel הופך למחלקה רגילה.
2. המסך והמכשירים עוברים לאפליקציות.
3. `shared` הופך ל-JVM: הלוג עובר ל-slf4j, והשעון עובר ל-`java.time`.
4. `services` נכנס ל-`shared`.

**Tech Stack:**
- Kotlin 2.4.21 (`kotlin("jvm")`).
- Compose Multiplatform 1.12.1 במחשב.
- Jetpack Compose באנדרואיד: ui/foundation 1.12.1 ו-material3 1.4.0, אותן גרסאות שרצות היום על הטאבלט.
- AGP 9.2.1, slf4j 2.0.20, OkHttp 4.12.0.

**Spec:** `docs/superpowers/specs/2026-12-11-jvm-shared-design.md`

## Global Constraints

- **הרצת הבדיקות:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`. נקודת המוצא: 112 עוברות. מריצים מאפס, עם `clean` למשימות הבדיקה ו-`--no-build-cache`.
- **בלי שינוי התנהגות:** אותם טקסטים, לוגים, קבצים, `applicationId` (`com.aigame`) ו-`filesDir`.
- **מה אסור ב-`shared` בסוף:** `androidx.`, `android.`, `javax.sound`, `java.awt` ו-`java.net.http`. ‏`grep -rnE "^import (androidx|android|javax\.sound|java\.awt|java\.net\.http)" shared/src/main` לא מחזיר כלום.
- **מפתחות:** אף ערך מה-`.env` לא נכנס לקובץ ב-git. בסוף כל משימה מחפשים את הערכים האמיתיים, כמו בתוכנית הקודמת.
- **שואלים את המשתמש לפני:** commit, התקנה על הטאבלט, ומחיקה מהטאבלט.
- **שמות החבילות נשארים** (`com.aigame.*`), חוץ משניים: `view.devices` נקראת `devices`, ו-`platform` נקראת `util`.
- **ההעברות נעשות עם `git mv`,** כדי שההיסטוריה של כל קובץ תישמר.
- **קצב:** משימה אחת בכל פעם. אחריה מסבירים ומחכים לאישור.

## Review Focus

1. **הטאבלט מאבד את הנתונים בעדכון.** ה-`applicationId` וה-`filesDir` לא משתנים, אז השחקנים וטביעות הקול צריכים להישאר. הבדיקה: משימה 6, צעד 3.
2. **API של Java שלא קיים באנדרואיד נכנס ל-`shared`** עם הקוד של `services`. האפליקציה תקרוס רק כשהקוד הזה ירוץ. הבדיקות: ה-`grep` מהאילוצים בסוף משימות 4 ו-5, וההרצה על הטאבלט במשימה 6.
3. **שני העותקים של המסך מתרחקים זה מזה.** תיקון שנכנס רק לעותק אחד הוא באג שקט. ההגנה: אחרי ההעתקה, `diff` בין העותקים מראה רק את ההבדלים שתועדו. הבדיקה: משימה 3, צעד 5.
4. **המסך לא מתעדכן,** כי ה-ViewModel עבר ל-scope משלו על `Dispatchers.Default`. הבדיקות: הבדיקה החדשה במשימה 2, וההרצות במשימה 6.
5. **הלוגים נעלמים** אחרי המעבר ל-slf4j. במחשב logback מדפיס, ובאנדרואיד `LogcatSlf4j`. הבדיקה: במשימה 6 רואים את השורה "מוכן" גם בטרמינל וגם ב-Logcat.

---

### Task 1: נקודת התחלה

- [ ] **Step 1:** לשאול את המשתמש, ואחרי אישור:

```bash
git checkout -b refactor/jvm-shared
git add docs/superpowers/specs/2026-12-11-jvm-shared-design.md docs/superpowers/plans/2026-12-11-jvm-shared.md
git commit -m "Add the JVM shared module design and plan"
```

- [ ] **Step 2:** להריץ את הבדיקות. מצפים ל-112.

---

### Task 2: ה-ViewModel כמחלקה רגילה

**Files:**
- Modify: `shared/src/commonMain/kotlin/com/aigame/viewmodel/PartyViewModel.kt`, `desktopApp/src/main/kotlin/com/aigame/Main.kt`, `androidApp/src/main/kotlin/com/aigame/android/MainActivity.kt`, `shared/build.gradle.kts` (בלי `lifecycle-viewmodel-compose`)
- Test: `shared/src/desktopTest/kotlin/com/aigame/PartyViewModelTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  class PartyViewModel(
      private val appRepository: AppRepository,
      private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
  ) {
      val state: StateFlow<UiState>      // כמו היום, stateIn(scope, Eagerly, ...)
      fun onEvent(event: UiEvent)        // כמו היום
      fun close()                        // scope.cancel()
  }
  ```

- [ ] **Step 1: בדיקה נכשלת**

```kotlin
@Test fun `the view model follows the states, and stops after close`()
// runTest. AppRepository עם AppStateManager שהבדיקה מחזיקה, מוח מזויף (isConfigured = false),
// NoSpeechToText, NoTextToSpeech, NoSpeakerRecognizer ו-InMemory*. scope = CoroutineScope(StandardTestDispatcher(testScheduler)).
// updateEnvironment { isMicrophoneAvailable = false }; runCurrent() → state.value.notice מכיל "אין מיקרופון".
// close(); updateEnvironment { isMicrophoneTooLoud = true }; runCurrent() → notice לא מכיל "חזק מדי".
```

- [ ] **Step 2:** להריץ את הבדיקה. מצפים לשגיאת קומפילציה, כי לבנאי אין `scope` ואין `close()`.
- [ ] **Step 3:** לממש את הממשק שלמעלה.
  - `Main`: ‏`val viewModel = PartyViewModel(app)` לפני `application {}`. ב-shutdown hook, אחרי התהליכים: `viewModel.close()`.
  - `MainActivity`: אותו דבר, ב-`onCreate` וב-`onDestroy`.
  - למחוק את `viewModel { }` ואת ה-imports של lifecycle.
- [ ] **Step 4:** להריץ את כל הבדיקות ואת `:androidApp:assembleDebug`. מצפים ל-113 בדיקות ולבנייה מוצלחת.
- [ ] **Step 5:** commit, אחרי אישור: `PartyViewModel is a plain class with its own scope`

---

### Task 3: המסך והמכשירים עוברים לאפליקציות

**Files:**
- Move (`git mv`) ל-`desktopApp/src/main/kotlin/com/aigame/`:
  - `shared/src/commonMain/.../view/` (5 קבצים).
  - `shared/src/desktopMain/.../view/devices/{Microphone,Speaker}.kt`, שעוברים ל-`devices/` (JavaSound).
  - `shared/src/desktopMain/.../speech/SherpaSpeakerRecognizer.kt`.
- Copy ל-`androidApp/src/main/kotlin/com/aigame/view/`: אותם 5 קבצים, מהגרסה שהועברה למחשב.
- Move ל-`androidApp/src/main/kotlin/com/aigame/`:
  - `shared/src/androidMain/.../view/devices/Android{Microphone,Speaker}.kt`, שעוברים ל-`devices/`.
  - `shared/src/androidMain/.../speech/AndroidSpeakerRecognizer.kt`.
- Move: `shared/src/commonMain/.../view/devices/{Microphone,Speaker}.kt` עוברים ל-`shared/src/commonMain/.../devices/`, עם package `com.aigame.devices`.
- Move: `shared/src/desktopTest/.../FaceSnapshots.kt` עובר ל-`desktopApp/src/test/kotlin/com/aigame/`.
- Modify: `audio/Pcm.kt`: ‏`pcmLevel` ו-`floatLevel` הופכות ל-public.
- Modify: `shared/build.gradle.kts`, `desktopApp/build.gradle.kts`, `androidApp/build.gradle.kts` (התלויות, לפי הטבלה)

**התלויות אחרי המשימה:**

| מודול | יוצא | נכנס |
|---|---|---|
| `shared` | Compose (runtime, foundation, ui, material3) והפלאגינים שלו; sherpa של המחשב ושל אנדרואיד | — |
| `desktopApp` | — | `org.jetbrains.compose.{runtime,foundation,ui}:…:1.12.1`, `org.jetbrains.compose.material3:material3:1.9.0`, `sherpa-onnx-jvm` ו-`sherpa-onnx-native-lib-linux-x64` (`runtimeOnly`), ‏slf4j-api |
| `androidApp` | — | `androidx.compose.{runtime,foundation,ui}:…:1.12.1`, `androidx.compose.material3:material3:1.4.0`, sherpa-onnx (AAR) |

- [ ] **Step 1:** לפני שכותבים את התלויות של `androidApp`, לבדוק ב-Context7 את הקואורדינטות של Jetpack Compose. הגרסאות הן אלה שרצות היום (`./gradlew :androidApp:dependencies` מראה ui 1.12.1 ו-material3 1.4.0).
- [ ] **Step 2:** ההעברות, השינוי של ה-packages וה-imports (`com.aigame.view.devices` הופך ל-`com.aigame.devices`), ושתי הפונקציות שהופכות ל-public.
- [ ] **Step 3:** התלויות לפי הטבלה. ב-`shared` נשארים רק `commonMain`, ‏`desktopMain` ו-`androidMain` עם `Platform.*.kt` בלבד, ו-`desktopTest`.
- [ ] **Step 4:** להריץ את כל הבדיקות ואת `:androidApp:assembleDebug`. מצפים ל-113 בדיקות, ולבנייה מוצלחת. מתוכן 23 ב-`desktopApp`: ‏`HostProcessTest` (19), שלוש בדיקות ה-Live, ו-`FaceSnapshots`.
- [ ] **Step 5: שני העותקים זהים.**

```bash
diff -r desktopApp/src/main/kotlin/com/aigame/view androidApp/src/main/kotlin/com/aigame/view
```

מצפים לפלט ריק: העותקים זהים לגמרי, כולל הטיפול במקשים (החלטה מהעיצוב). הבדל שיתווסף בעתיד יירשם בהערה בראש הקובץ, בשני העותקים.

- [ ] **Step 6:** commit, אחרי אישור: `Each app has its own screen and devices; shared has no UI`

---

### Task 4: `shared` הופך לספריית JVM

**Files:**
- Move: `shared/src/commonMain/kotlin` עובר ל-`shared/src/main/kotlin`. ‏`shared/src/desktopTest` עובר ל-`shared/src/test`, כולל `resources/logback-test.xml`.
- Delete:
  - `shared/src/desktopMain`, `shared/src/androidMain`.
  - `platform/Log.kt`, ו-`writeLog`, `formatLog` ו-`LogLevel` מתוך `platform/Platform.kt`.
- Move: מה שנשאר ב-`platform/Platform.kt` (`clockText`, `fixed`) עובר ל-`util/Time.kt`, עם package `com.aigame.util` ובלי `expect`, מעל `java.time`. ‏`nowMillis()` מוחלף ב-`System.currentTimeMillis()` בכל מקום שקורא לו.
- Modify: 13 הקבצים שמשתמשים ב-`Log` עוברים ל-`LoggerFactory.getLogger("…")`, עם אותו שם. אלה 10 ב-`shared` (`repository/`, `process/`), ‏`AndroidMicrophone`, ‏`AndroidSpeaker` ו-`MainActivity`. הקריאות `info` / `warn` / `error` נשארות כמו שהן.
- Modify: `PlatformTest.kt` נקרא `UtilTest.kt`, ומהבדיקה של `formatLog` נמחקת. היא בודקת קוד שכבר לא קיים.
- Modify: `shared/build.gradle.kts`, `build.gradle.kts` (שורש)

**`shared/build.gradle.kts` אחרי המשימה:**
- plugins: `kotlin("jvm")`, `kotlin("plugin.serialization")`.
- dependencies: `api` ל-coroutines-core 1.11.0 ול-serialization-json 1.11.0; ‏`implementation` ל-slf4j-api 2.0.20.
- test: `kotlin("test")`, coroutines-test 1.11.0, ו-logback-classic 1.6.3 בתור `testRuntimeOnly`.
- JVM 21, ‏`useJUnitPlatform()`, ו-optIn ל-`ExperimentalCoroutinesApi` בבדיקות.
- הכינוי `tasks.register("test")` נמחק, כי לספריית JVM כבר יש `test` משלה.

**השורש:** יוצאים `kotlin("multiplatform")` ו-`com.android.kotlin.multiplatform.library`.

- [ ] **Step 1:** ההעברות והמחיקות.
- [ ] **Step 2:** המעבר ל-slf4j ול-`util`.
- [ ] **Step 3:** קובצי ה-build.
- [ ] **Step 4:** להריץ את כל הבדיקות ואת `:androidApp:assembleDebug`. מצפים ל-112 בדיקות (113 פחות הבדיקה של `formatLog`) ולבנייה מוצלחת.
- [ ] **Step 5:** להריץ את ה-`grep` מהאילוצים על `shared/src/main`, ובנוסף `grep -rn "expect \|actual " shared/src`. מצפים לפלט ריק בשניהם.
- [ ] **Step 6:** commit, אחרי אישור: `shared is a plain Kotlin/JVM library; logs through slf4j`

---

### Task 5: `services` נכנס ל-`shared`

**Files:**
- Move: `services/src/main/kotlin/com/aigame/*` עובר ל-`shared/src/main/kotlin/com/aigame/`. החבילות שלו (`orchestrator`, `speech`, `storage`, ו-`ServiceWiring.kt`) מתמזגות עם מה שכבר שם, בלי התנגשות שמות.
- Move: `services/src/main/resources/*` עובר ל-`shared/src/main/resources/`.
- Move: `services/src/test/**` עובר ל-`shared/src/test/`. ‏`services/src/test/resources/logback-test.xml` זהה לזה של `shared`, ולכן נמחק.
- Move: `services/src/testFixtures/.../TestDoubles.kt` עובר ל-`shared/src/testFixtures/.../LlmDoubles.kt`. השם משתנה כדי שלא יתנגש עם `TestDoubles.kt` שב-`shared/src/test`.
- Move: `desktopApp/src/test/.../HostProcessTest.kt` עובר ל-`shared/src/test/`. מ-`desktopApp/src/test/.../TestDoubles.kt`, המחלקה `TestParty` עוברת ל-`shared/src/test/.../TestParty.kt`.
- Delete: `services/`.
- Modify: `settings.gradle.kts` (`include(":shared", ":desktopApp", ":androidApp")`), `shared/build.gradle.kts`, `desktopApp/build.gradle.kts`, `androidApp/build.gradle.kts`

**התלויות:**
- **`shared`:**
  - מוסיפים את הפלאגין `` `java-test-fixtures` ``.
  - `api("com.aiagent:llm-agent:0.1.0")`, ו-`implementation("com.squareup.okhttp3:okhttp:4.12.0")`.
  - `testFixturesApi` ל-llm-agent.
- **`desktopApp`:** יוצאים `project(":services")` ו-`testFixtures(project(":services"))`, ונכנס `testImplementation(testFixtures(project(":shared")))`.
- **`androidApp`:** יוצא `project(":services")`. ‏`configurations.all { exclude(group = "com.google.genai") }` נשאר.

- [ ] **Step 1:** ההעברות, ומחיקת `services/`.
- [ ] **Step 2:** קובצי ה-build ו-`settings.gradle.kts`.
- [ ] **Step 3:** להריץ את כל הבדיקות ואת `:androidApp:assembleDebug`. מצפים ל-112 בדיקות. ב-`desktopApp` נשארות ארבע: ‏`FaceSnapshots` ושלוש בדיקות ה-Live. בלי `LIVE_*` הן חוזרות מיד, ונספרות כעוברות.
- [ ] **Step 4:** להריץ שוב את ה-`grep` מהאילוצים. בנוסף, `ls` בשורש מראה רק `shared`, ‏`desktopApp` ו-`androidApp` כמודולים.
- [ ] **Step 5:** commit, אחרי אישור: `Merge services into shared: three modules`

---

### Task 6: תיעוד והרצה בשתי הפלטפורמות

- [ ] **Step 1: התיעוד.**
  - **`CLAUDE.md`:**
    - בטבלת המודולים שלוש שורות.
    - בטבלת השכבות, `view/` שייכת לאפליקציות, ו-`devices/` ו-`util/` שייכות ל-`shared`.
    - הפרק "Multiplatform" מוחלף ב"`shared` ואפליקציות". הוא אומר:
      - מה אסור ב-`shared` (הרשימה מהאילוצים).
      - שהמסך משוכפל, ושכל תיקון במסך נעשה בשני העותקים.
      - שה-ViewModel נבנה ונסגר ב-`Main` וב-`MainActivity`.
  - **`README.md`:** טבלת המודולים ועץ הקבצים.
- [ ] **Step 2: הרצה במחשב** (`:desktopApp:run`): בלוג מופיעים "נטענו … הגדרות" ו"מוכן", הפרצוף מופיע, ו-F1 פותח את פאנל הפיתוח.
- [ ] **Step 3: לשאול את המשתמש, ואחרי אישור להתקין על הטאבלט** עם `./gradlew :androidApp:installDebug`. ההתקנה היא על האפליקציה הקיימת, בלי למחוק אותה. בודקים יחד עם המשתמש:
  1. השחקנים וטביעות הקול מהבדיקה הקודמת עדיין שם.
  2. דיבור בלחיצה ארוכה, והוא עונה בקול.
  3. "⌨ פיתוח" ו-"⚙ הגדרות" עובדים.
  4. ב-Logcat מופיעה השורה "מוכן", ואין `FATAL` ואין `AndroidRuntime`.
- [ ] **Step 4:** לבדוק שאין מפתחות בקבצים, ואז commit, אחרי אישור: `Document the three-module layout`

# שלוש תיקיות: `shared` בלי מסך, ומסך לכל אפליקציה — עיצוב

נכתב ב-2026-12-11, אחרי שאפליקציית האנדרואיד עבדה על הטאבלט (`main` ב-`ca2df97`).

## למה

אחרי המעבר ל-Multiplatform, ואחרי האנדרואיד, יש בפרויקט יותר מדי תיקיות והסתעפויות, והמשתמש לא מצליח לעקוב:

- **ארבעה מודולים:** `shared`, `services`, `desktopApp`, `androidApp`.
- **בתוך `shared` עוד שלוש תיקיות קוד:** `commonMain`, `desktopMain` ו-`androidMain`. כלומר, ב"משותף" יש קוד של מחשב ושל אנדרואיד.
- **`services`** קיים רק בגלל כלל של קוטלין (פירוט ב"גישות"). מבחוץ לא ברור למה הוא שם.

המשתמש רוצה מבנה שאפשר להסביר במשפט: **תיקייה משותפת, ותיקייה לכל פלטפורמה.**

```
shared/      משותף: רץ בכל מקום, בלי שום אזכור של מחשב או אנדרואיד
desktopApp/  כל מה ששייך למחשב
androidApp/  כל מה ששייך לאנדרואיד
```

פלטפורמה חדשה פירושה תיקייה חדשה ליד שתי האפליקציות, בלי לגעת ב-`shared`.

## מטרות

- **שלושה מודולים בדיוק:** `shared`, `desktopApp` ו-`androidApp`. ‏`services` נעלם.
- **ב-`shared` אין קוד של פלטפורמה,** ואין תיקיות לפי פלטפורמה. אין בו Compose, אין `android.*` ואין `javax.sound`.
- **המשחק מתנהג בדיוק כמו היום** במחשב ובטאבלט: אותם טקסטים, קבצים ולוגים.
- **כל הבדיקות עוברות.** בדיקה של קוד שנמחק נמחקת איתו (ראו "בדיקה").

## לא בתוכנית

- **מסך משותף.** המסך משוכפל, פעם בכל אפליקציה. זו החלטה של המשתמש: "שיהיה שכפול קוד, אין ברירה".
- **אייפון או אייפד.** `shared` ירוץ רק על JVM, כלומר מחשבים ואנדרואיד. גם זו החלטה של המשתמש.
- **שינויים ב-`aiagent-lib`.** היא נשארת ספריית JVM כמו היום.
- **שינוי התנהגות של המשחק,** ושינוי של הנתונים: שמות קבצים, `filesDir`, `applicationId`.

## מה ייחשב כישלון, גם אם הכל עובד

- **הלוגיקה משוכפלת.** המשוכפל הוא המסך בלבד: הקבצים של `view/`. ה-ViewModel, `UiState` והתרגום ממצב למסך נכתבים פעם אחת, ב-`shared`.
- **`shared` תלוי ב-Compose או ב-lifecycle.** אלה ספריות עם גרסה נפרדת לכל פלטפורמה, ובדיוק זה הדבר שמפיל את דרך א' (ראו "גישות").
- **הטאבלט מאבד את הנתונים.** השחקנים וטביעות הקול שכבר שמורים בו צריכים להישאר אחרי העדכון.

## גישות

| גישה | מה היה יוצא | למה לא |
|---|---|---|
| להשאיר Multiplatform כמו היום | עובד | ארבעה מודולים, ותיקיות פלטפורמה בתוך `shared`: בדיוק מה שהמשתמש לא רוצה |
| **א.** ‏`shared` כספריית JVM, **כולל** המסך | שלוש תיקיות, בלי שכפול | **לא עובד.** בדקנו את המסך המקומפל: הוא פונה ל-`SkiaBackedPath_skikoKt` (ציור הקווים של הפרצוף) ול-`KeyEvent_desktopKt` (מקשים). שתיהן קיימות רק ב-Compose של המחשב, ובאנדרואיד יש במקומן `AndroidPath_androidKt` ו-`KeyEvent_androidKt`. הפרצוף מצויר מיד, אז האפליקציה הייתה קורסת בהפעלה |
| **ב.** להעביר את `services` לספריות Multiplatform | שלוש תיקיות, רץ בכל מקום | עבודה גדולה. ל-Anthropic אין SDK רשמי ל-Kotlin Multiplatform, אז היה צריך לכתוב לקוח ל-Claude ב-`aiagent-lib`, וזה נוגע גם ב-auto_cupid |
| **ד.** להשאיר מודול רביעי לקוד שתלוי ב-JVM | עובד, מעט עבודה | לא המבנה שהמשתמש ביקש |
| **נבחרה:** ‏`shared` כספריית JVM **בלי** המסך, ומסך לכל אפליקציה | שלוש תיקיות | 750 שורות מסך משוכפלות. זה המבנה המקובל באנדרואיד: ספריית Kotlin רגילה ללוגיקה. `services` כבר רץ ככה על הטאבלט היום, וזו ההוכחה שזה עובד |

**למה `services` לא יכול להיכנס ל-`shared` כמו שהוא היום:** קוטלין לא מאפשר קוד משותף ל-JVM ולאנדרואיד שמשתמש בספריות Java. כך כתוב בתיעוד הרשמי של Kotlin Multiplatform: "Kotlin doesn't currently support sharing a source set for JVM + Android targets". ספריית JVM רגילה לא כפופה לכלל הזה.

## מה הוחלט

### המבנה

```
shared/              kotlin("jvm"), JVM 21, בלי Compose ובלי lifecycle
  src/main/kotlin/com/aigame/
    state/ repository/ process/ brain/ audio/ objects/      כמו היום
    viewmodel/       PartyViewModel (מחלקה רגילה) · UiState · UiEvent · toUi
    devices/         Microphone · Speaker (interfaces) · MIN_RECORDING_BYTES
    speech/          ה-interfaces · GeminiApi · GeminiSpeechToText · GeminiTextToSpeech
    storage/         ה-interfaces · MemoryStorage · VoiceprintStorage · FolderDataFiles · ExamplesStorage · FileStore
    orchestrator/    OrchestratorBrain · HostOrchestrator · ... (מ-services)
    util/            clockText · fixed
    ServiceWiring.kt
  src/main/resources/  style-examples.json · task-examples.json
  src/test/            הבדיקות של shared ושל services
  src/testFixtures/    ScriptedLlm · FakeContext (גם לבדיקות של desktopApp)

desktopApp/          Compose למחשב
  src/main/kotlin/com/aigame/
    Main · AiWiring · Env
    view/            PartyScreen · FaceView · DevPanel · VoicePanel · SpeechPlayer
    devices/         JavaSoundMicrophone · JavaSoundSpeaker
    speech/          SherpaSpeakerRecognizer
  src/test/          FaceSnapshots · Live*Check

androidApp/          Jetpack Compose
  src/main/kotlin/com/aigame/android/
    MainActivity · AndroidSettings · LogcatSlf4j
  src/main/kotlin/com/aigame/
    view/            PartyScreen · FaceView · DevPanel · VoicePanel · SpeechPlayer
    devices/         AndroidMicrophone · AndroidSpeaker
    speech/          AndroidSpeakerRecognizer
```

- **השמות של החבילות נשארים** (`com.aigame.*`), כדי שההעברה תהיה העברה ולא כתיבה מחדש. אותה חבילה, למשל `com.aigame.view`, יכולה להופיע בשתי האפליקציות, כי הן אף פעם לא נבנות ביחד.
- **החבילה `view.devices` נקראת עכשיו `devices`.** אין יותר `view` ב-`shared`. *(החלטה שלי.)*
- **הבנייה:** ב-`settings.gradle.kts` יש `include(":shared", ":desktopApp", ":androidApp")`. מהשורש יוצאים `kotlin("multiplatform")` ו-`com.android.kotlin.multiplatform.library`.

### ה-ViewModel *(החלטה שלי)*

היום `PartyViewModel` יורש מ-`androidx.lifecycle.ViewModel` ומשתמש ב-`viewModelScope`. ל-lifecycle יש גרסה נפרדת לכל פלטפורמה, ולכן הוא לא יכול לשבת בספריית JVM. ה-ViewModel הופך למחלקה רגילה:

- **הבנאי:** `PartyViewModel(appRepository: AppRepository)`, כמו היום.
- **ה-scope:** ל-ViewModel יש scope משלו על `Dispatchers.Default`. ה-`Main` שייך לפלטפורמה, ולכן לא משתמשים בו.
- **ה-API:** `val state: StateFlow<UiState>` ו-`fun onEvent(event: UiEvent)` נשארים כמו היום, ונוסף `fun close()` שמבטל את ה-scope.
- **מי יוצר וסוגר אותו:** `Main` ו-`MainActivity`, אחרי `AppRepository` ולפני שהמסך עולה. ביציאה: קודם התהליכים, אחר כך `viewModel.close()`, ובסוף `app.close()`.
- **מה מתחלף:** `Main` ו-`MainActivity` יוצרים את ה-ViewModel היום עם `viewModel { PartyViewModel(app) }`, מ-lifecycle-viewmodel-compose. זה מתחלף ביצירה רגילה, והתלות ב-lifecycle-viewmodel-compose יוצאת מהפרויקט.

ב-`CLAUDE.md` הכלל "ה-ViewModel מחזיק רק את `AppRepository`" נשאר.

### לוג ושעון *(החלטה שלי)*

- **הלוג הוא slf4j בכל מקום,** כמו שכבר עובד היום ב-`services` וב-`aiagent-lib`. המחלקה `Log`, הפונקציות `writeLog` ו-`formatLog`, וכל ה-`expect` / `actual` נמחקים.
  - **במחשב:** logback, כמו היום.
  - **באנדרואיד:** `LogcatSlf4j`, שכבר קיים.
  - ההודעות לא משתנות. גם ה-`{}` עובד כמו היום, כי slf4j עצמו מפרק אותו.
- **השעון:**
  - `nowMillis()` מוחלף ב-`System.currentTimeMillis()`.
  - `clockText` ו-`fixed` עוברים לחבילה `util/`, כפונקציות רגילות ב-`java.time`.
  - התיקייה `platform/` נמחקת, כי אין יותר פלטפורמה ב-`shared`.

### מה ש-`shared` חושף לאפליקציות

- **`pcmLevel` ו-`floatLevel`** (ב-`audio/`) הופכות מ-`internal` ל-public. המיקרופון והרמקול נמצאים עכשיו באפליקציות, ומשתמשים בהן משם.
- **`wavOf` ו-`pcmSamples`** כבר public.

### המסך בשתי האפליקציות

- **מעתיקים את חמשת קבצי `view/` כמו שהם,** ואז מתאימים כל עותק לפלטפורמה שלו:
  - **במחשב:** המקשים (רווח, F1, F2, F11) נשארים, ו-`onToggleFullscreen` עובד.
  - **באנדרואיד:** אפשר למחוק את הטיפול במקשים, או להשאיר אותו למקלדת שמחוברת לטאבלט. *(החלטה שלי: משאירים. ככה העותק זהה ככל האפשר, ויש פחות מה לסנכרן.)*
- **הספריות:**
  - **`desktopApp`:** ‏Compose Multiplatform 1.12.1, ‏`compose.desktop.currentOs` ו-material3.
  - **`androidApp`:** ‏Jetpack Compose, בגרסאות ש-Compose Multiplatform 1.12.1 כבר מביא היום (`androidx.compose.ui:ui-android:1.12.1` וחבריה), כדי שהמסך ייראה אותו דבר. את ה-BOM המדויק בוחרים לפי Context7.

### התלויות

| מודול | תלויות |
|---|---|
| `shared` | coroutines-core, serialization-json, slf4j-api, OkHttp 4.12.0, `com.aiagent:llm-agent` |
| `desktopApp` | `shared`, Compose למחשב, coroutines-swing, logback, sherpa-onnx-jvm וגרסת Linux של הספרייה המקומית |
| `androidApp` | `shared`, Jetpack Compose, activity-compose, slf4j-api, sherpa-onnx (AAR) |

**מה ש-`shared` לא משתמש בו,** כי זה לא קיים באנדרואיד: `javax.sound`, `java.awt` ו-`java.net.http`.

### ה-SDK של אנדרואיד

כל עוד `androidApp` רשום ב-`settings.gradle.kts`, Gradle מגדיר אותו בכל בנייה, ולכן גם בנייה של המחשב צריכה את ה-SDK (`local.properties`). זה כמו היום. *(תיקון של מה שנאמר בשיחה: "בונוס — לא צריך את ה-SDK" נכון רק לבניית `shared` לבד.)*

## בדיקה

- **`./gradlew test`** מריץ את הבדיקות של `shared` ושל `desktopApp`.
- **נקודת המוצא: 112 בדיקות.**
  - הבדיקה של `formatLog` נמחקת עם הקוד שלה, אז מצפים ל-111.
  - שאר הבדיקות עוברות כמו שהן: ב-`shared/src/test`, או ב-`desktopApp/src/test` (`FaceSnapshots` ובדיקות ה-Live).
- **`./gradlew :androidApp:assembleDebug`** עובר.
- **הרצה במחשב:** הפרצוף, דיבור, F1, ההגדרות והתעוררות.
- **על הטאבלט, בהתקנה על האפליקציה הקיימת:**
  - השחקנים וטביעות הקול שנשמרו בבדיקה הקודמת עדיין שם.
  - דיבור, קול, "⌨ פיתוח" ו-"⚙ הגדרות" עובדים.
  - אין קריסות ב-Logcat.
- **בדיקה שאין פלטפורמה ב-`shared`:** ‏`grep` על `shared/` לא מוצא `androidx.compose`, `android.`, `javax.sound` או `java.awt`.

## מה נשאר לבונה

- **סדר ההעברה.** הצעה, כשאחרי כל שלב הכל נבנה והבדיקות עוברות:
  1. המסך עובר לשתי האפליקציות, וה-ViewModel הופך למחלקה רגילה.
  2. `shared` הופך ל-JVM.
  3. `services` נכנס ל-`shared`.
  4. התיעוד.
- **איחוד שלושת קבצי `TestDoubles`** (ב-`shared`, ב-`services/testFixtures` וב-`desktopApp`): מה נשאר ב-`src/test` ומה עובר ל-`src/testFixtures`.
- **`CLAUDE.md` ו-`README.md`:**
  - טבלת המודולים.
  - הפרק "Multiplatform" מוחלף בכללים של המבנה החדש: מה מותר ב-`shared`, ושהמסך משוכפל.
  - טבלת השכבות: `view/` שייכת לאפליקציות.

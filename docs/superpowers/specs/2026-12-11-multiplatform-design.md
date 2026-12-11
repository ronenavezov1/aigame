# מעבר ל-Kotlin Multiplatform — עיצוב

נכתב ב-2026-12-11.

## למה

המשחק צריך לרוץ גם במחשב וגם באנדרואיד (11 ומעלה), עם אותו מסך: הפרצוף, הכתובית והכפתור. את המסך ואת
הלוגיקה רוצים לכתוב פעם אחת. הפרויקט הזה מכין את הבסיס. את אפליקציית האנדרואיד עצמה נבנה בפרויקט הבא.

## מטרות

- **קוד משותף:** `commonMain` מחזיק את כל מה שלא תלוי בפלטפורמה:
  - `objects`, `state` ו-`viewmodel`.
  - הרפוזיטורים והתהליכים.
  - כלי האודיו.
  - המסך כולו.
- **בתום הפרויקט:**
  - המשחק במחשב עובד בדיוק כמו היום.
  - כל הבדיקות עוברות.
  - פלטפורמת האנדרואיד מתקמפלת, כך שהקומפיילר מאשר שהקוד המשותף באמת משותף.
- **הכללים:** הכללים של `CLAUDE.md` נשארים, ומתעדכנים לשכבות ולמודולים החדשים.

## לא בתוכנית

- **אפליקציית אנדרואיד שרצה:**
  - מיקרופון ורמקול לאנדרואיד.
  - sherpa לאנדרואיד.
  - ההגדרות והמפתחות באנדרואיד.
  - כפתור מגע.

  כל אלה בפרויקט הבא.
- **התאמת `services` לאנדרואיד** (לקוח HTTP במקום `java.net.http`, גרסת bytecode). זה בפרויקט הבא, כשאפשר
  לבדוק את זה על מכשיר.
- SQLite או כל שינוי באחסון. האחסון נשאר קבצי JSON.
- שינויים ב-`aiagent-lib`.
- iOS או web.

## מה ייחשב כישלון, גם אם הכל מתקמפל

- **שינוי התנהגות:** משהו במחשב מתנהג אחרת, למשל זמנים, טקסטים, שמירה או לוגים.
- **קוד משותף שתלוי בשקט ב-JVM:** למשל דרך פלטפורמה אחת בלבד, שבה הקומפיילר לא אוכף כלום.
- **שכפול:** אותו קוד מועתק ל-`desktopMain` ול-`androidMain`.

## גישות

| גישה | מה היא | החלטה |
|---|---|---|
| בלי Multiplatform: מודול JVM ומסך נפרד לכל פלטפורמה | פשוט לבנות | **נפסלה:** המשתמש רוצה אותו מסך, וזה היה אומר לכתוב כל שינוי במסך פעמיים |
| Multiplatform בהדרגה, חבילה אחרי חבילה | המשחק עובד אחרי כל צעד | הומלצה |
| **Multiplatform בבת אחת** | מבנה חדש, כל הקוד עובר, ומתקנים הכל ביחד | **נבחרה על ידי המשתמש** |

**למה צריך גם מודול JVM נפרד:**
- `commonMain` יכול להשתמש רק בספריות Multiplatform. זה נבדק במסמכים של Kotlin.
- `aiagent-lib` וה-SDK-ים שבו, Anthropic ו-Google, הם JVM בלבד.
- אי אפשר לשתף קוד רק בין JVM לאנדרואיד. Kotlin לא תומך ב-source set משותף לשתי הפלטפורמות האלה בלבד.

לכן מה שתלוי בספרייה יושב במודול JVM רגיל (`services`), והקוד המשותף מדבר איתו דרך interfaces.

## המבנה

```
aigame/
  shared/       Multiplatform: desktop (jvm) + android
     commonMain    objects · state · brain (interfaces) · repository · process · viewmodel · view · audio
     desktopMain   JavaSoundMicrophone · JavaSoundSpeaker · SherpaSpeakerRecognizer · Log/זמן (actual)
     androidMain   Log/זמן (actual) בלבד — השאר בפרויקט הבא
     desktopTest   הבדיקות הקיימות של מה שעבר ל-shared
  services/     JVM: הסוכן (orchestrator) · Gemini (STT/TTS) · storage (קבצים) · ExamplesStorage + קובצי הדוגמאות
     test          בדיקות הסוכן, האחסון ו-Gemini
  desktopApp/   Main · Env (.env) · AiWiring (בונה את services ומחבר) · logback.xml
```

**מי תלוי במי:**
- `desktopApp` תלוי ב-`shared` (פלטפורמת המחשב) וב-`services`.
- `services` תלוי ב-`aiagent-lib`, ובטיפוסים של `shared`, דרך פלטפורמת המחשב שלו.
- `shared` לא תלוי ב-`services`.

`services` צריך גם את הטיפוסים המשותפים, כמו `HostMemoryState` ו-`HostExamples`, ומקבל אותם מ-`shared`. אם
התלות ב-`shared` מ-`services` מתבררת כבעייתית ב-Gradle, הבונה מחליט איך לפתור את זה. דרך אפשרית: מודול `model`
Multiplatform קטן עם הטיפוסים בלבד.

## הגבולות: מה מוגדר בקוד המשותף ומה ממומש בחוץ

| ב-`commonMain` | המימוש | הערות |
|---|---|---|
| `Brain`: `isConfigured`, `think(input, memory)`, `profile(name, memory)` | `services`, מעל `HostOrchestrator` | מחליף את `AgentRepository` שקורא לסוכן ישירות. `AgentRepository` נשאר ב-common, עם משפטי הגיבוי ועם `brainError` |
| `AgentMemory`: הזיכרון העדכני, ו-`addPlayer`, `addTask`, `grantAbility`, `useAbility` | ב-`HostProcess`, כמו `HostAgentContext` היום | `services` בונה ממנו את `HostOrchestratorContext` עם ה-`Llms` והדוגמאות שלו |
| `BrainError`: `Refused`, `Slow`, `Failed(message)` | `services` ממפה אליו את החריגות של הספרייה | ככה `common` לא מכיר את `LlmSendException` |
| `HostInput`, `HostOutput` | — | עוברים מ-`orchestrator` לחבילה `brain` המשותפת |
| `SpeechToText`, `TextToSpeech`, `SpeakerRecognizer`, `SpeechStyle`, `SpeechVoice` | `services` (Gemini), `desktopMain` (sherpa) | ה-interfaces עוברים כמו שהם |
| `MemoryStore`, `VoiceprintStore`: טעינה ושמירה | `services`, מעל `FileStore` כמו היום | `MemoryRepository` ו-`VoiceprintRepository` מקבלים אותם |
| `DataFiles`: `read(name)` ו-`write(name, bytes)` | `services` (תיקיית `data/`) | בשביל קבצי `fillers/*.wav` ו-`last-recording.wav` |
| `Microphone`, `Speaker` | `desktopMain` (JavaSound) | ה-interfaces עוברים כמו שהם |
| `Log`: `info`, `warn`, `error`, עם `{}` וחריגה בסוף, כמו slf4j | `expect/actual`: במחשב slf4j, ובאנדרואיד Logcat | כל 36 הקריאות נשארות באותה צורה |
| `nowMillis()` ו-`clockText(millis)` (HH:mm:ss / HH:mm) | `expect/actual` | מחליפים את `System.currentTimeMillis` ואת `java.time` |
| עיצוב מספר עם ספרה אחת אחרי הנקודה | פונקציה משותפת | מחליף את `"%.1f".format` |
| כלי אודיו: `isSaturated`, `pitchHz`, `voiceGender`, `pcmSamples`, כתיבת WAV | Kotlin טהור ב-common | קריאת WAV בלי `javax.sound` (ראו "מה נשאר לבונה") |

**`AppRepository`:**
- עובר ל-common.
- מקבל מבחוץ, דרך ה-constructor, את מה שהוא צריך:
  - `Brain`.
  - שני ה-interfaces של הדיבור.
  - `SpeakerRecognizer`.
  - ה-stores.
  - `DataFiles`.
  - `hostName`.
- כמו היום, ב-init הוא בונה את הרפוזיטורים וטוען את הזיכרון מהדיסק. הוא כבר לא קורא ל-`Env` ולא בונה שירותים.

**ההרכבה:**
- `desktopApp` בונה את השירותים מ-`.env` (`AiWiring`) ומעביר אותם ל-`AppRepository`.
- אחר כך הוא בונה את התהליכים ופותח את החלון, כמו `Main` היום.

## בדיקות, קבצים ותיעוד: איפה כל דבר עובר

**הבדיקות:**
- **`shared` / `desktopTest`:** בדיקות שבודקות קוד משותף בלי הסוכן האמיתי:
  - `AppEvents`, `AppProcess`, `WakeUpProcess`.
  - המיקרופון ו-`RecordingProcess`.
  - `Voiceprint`, `Memory` ו-`SpeechToText` (הרפוזיטורים).
  - הרוויה, גובה הקול, `PartyViewModel` ו-`FaceSnapshots`.
- **`services` / `test`:**
  - `HostOrchestratorTest`, עם `ScriptedLlm` ו-`FakeContext`.
  - `ExamplesStorageTest`, `MemoryStorageTest`.
  - הבדיקות של `GeminiSpeechToText` ו-`GeminiTextToSpeech`, ו-`GeminiQuotaTest`.
- **`desktopApp` / `test`:** בדיקות שצריכות גם את `shared` וגם את `services`:
  - `HostProcessTest`. הבדיקות שלו עוברות דרך הסוכן האמיתי עם מודל מזויף, למשל `add_player` שנכתב לדיסק.
  - `TestParty`, שנבנה מחדש מעל `AppRepository` ו-`HostProcess`, עם ה-`Brain` של `services`.
  - שלוש בדיקות ה-Live, שקוראות את `.env`.

  ככה אין תלות של `shared` ב-`services`, גם לא בבדיקות.

**הקבצים:**
- **קובצי הדוגמאות** עוברים ל-`services/src/main/resources/`. המשתמש עורך אותם, ולכן `CLAUDE.md` וה-README
  יאמרו את המיקום החדש.
- **`logback.xml`** עובר ל-`desktopApp/src/main/resources/`. התיקיות `data/` ו-`logs/` נשארות בשורש הפרויקט,
  כמו היום.

**הרצה ותיעוד:**
- **ההרצה:** `./gradlew :desktopApp:run`, עם אותו `jvmArgs` (`--enable-native-access=ALL-UNNAMED`).
- **`CLAUDE.md`:** טבלת השכבות ו"מי רשאי לקרוא למי" מתעדכנות למודולים: `commonMain` לא מכיר את `services`,
  ו-`desktopApp` הוא המקום היחיד שבונה שירותים.
- **ה-README:** הפרקים "הרצה", "הארכיטקטורה" ו"מבנה" מתעדכנים.

## Gradle

- **Kotlin:** 2.4.21, כמו היום. `includeBuild("../aiagent-lib")` נשאר.
- **אנדרואיד:**
  - `minSdk = 30` (אנדרואיד 11).
  - `compileSdk` הוא פלטפורמה שמותקנת: 36, 36.1 או 37.0.
  - אם גרסת Compose Multiplatform דורשת פלטפורמה שלא מותקנת (1.13 דורשת 37.1), עוצרים ושואלים את המשתמש לפני
    `sdkmanager`.
- **Compose Multiplatform:** נשארים ב-1.12.1, אלא אם היא לא עובדת עם הפלטפורמות המותקנות.
- **plugin האנדרואיד:** את הבחירה בין `com.android.kotlin.multiplatform.library` (AGP 9) לבין
  `com.android.library` עם `androidTarget()` עושים לפי המסמכים לגרסאות שבשימוש.
- **הגרסה של Gradle נשארת:** 9.7.1. אם AGP דורש אחרת, עוצרים ושואלים.

## בדיקה

- **הבדיקות:** כל 89 הבדיקות עוברות. הן עוברות למודול שבו הקוד שהן בודקות יושב. אף בדיקה לא נמחקת.
- **פלטפורמת האנדרואיד מתקמפלת**, בלי `actual` חסר ובלי שימוש ב-API של JVM ב-common.
- **`commonMain` נקי.** `grep` על `java.`, `javax.` ו-`org.slf4j` לא מחזיר כלום.
- **הרצה אמיתית במחשב, עם המשתמש:** לדבר, להקליד, לחכות להתעוררות, לעשות איתחול קול, ולסגור.

## מה נשאר לבונה

- **שמות החבילות** בתוך המודולים. ההמלצה: לשמור את `com.aigame.*` כמו היום, כדי שהשינוי יהיה רק במיקום
  הקבצים.
- **קריאת WAV ב-Kotlin טהור.** ההקלטות הן PCM 16 ביט, מונו, וכותרת RIFF רגילה. מספיק לקרוא את chunk ה-`fmt`
  ואת chunk ה-`data`.
- **פרטי הלוגר:** איך `{}` מוחלף באנדרואיד, ואיך החריגה מועברת.
- **איך `services` מקבל את הטיפוסים המשותפים:** ראו "המבנה".
- **ה-API של Compose שעובד רק במחשב:** אם יש כזה ב-`view/` מעבר לחלון (`Main`), הוא נשאר ב-`desktopMain`
  מאחורי פונקציה קטנה. בבדיקה מקדימה נמצא רק `Main`.
- **בדיקות:** לאיזה מודול עוברת כל אחת. אם צריך כפילים חדשים לבדיקות, למשל `FakeBrain`, הם נכתבים שם.

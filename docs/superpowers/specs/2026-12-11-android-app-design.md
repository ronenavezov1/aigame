# אפליקציית האנדרואיד — עיצוב

נכתב ב-2026-12-11, אחרי ניסוי על הטאבלט. הניסוי נמצא בענף `spike/android`, בתיקייה `../aigame-spike`.

## למה

המשתמש רוצה להריץ את המשחק המלא על הטאבלט: אותו פרצוף, אותו מארח, דיבור, קול, טביעת קול והתעוררות.
הבסיס כבר קיים: `shared` מתקמפל לאנדרואיד. מה שחסר הוא האפליקציה עצמה, והחלקים שתלויים בפלטפורמה.

**המכשיר:** CHCNAV LT800, אנדרואיד 12 (SDK 32), arm64-v8a, מסך 1200×1920. מחובר ב-USB.

## מה הניסוי הראה

| נבדק | תוצאה |
|---|---|
| המסך המשותף (`PartyScreen`) על הטאבלט | עובד: לרוחב, עברית מימין לשמאל, וכפתור "הגדרות" שמגיב למגע |
| `services`, `aiagent-lib` ו-anthropic-java על אנדרואיד | עובדים. Claude ענה תוך כ-9 שניות. אנדרואיד מקבלת את הקוד שקומפל ל-Java 21, ולכן אין צורך לשנות את `aiagent-lib` |
| קובצי הדוגמאות (resources של `services`) | נקראים: השם, 90 משימות, 14 משפטים |
| מפתח מה-`.env` אל `BuildConfig` בזמן הבנייה | עובד |
| `MemoryStorage` / `FolderDataFiles` ב-`filesDir` | עובדים |
| sherpa-onnx לאנדרואיד (`com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8`, AAR) | **API אחר**: `SpeakerEmbeddingExtractorConfig` הוא `data class`, ו-`SpeakerEmbeddingExtractor(AssetManager?, config)` |
| Compose Multiplatform 1.12.1 | דורש `compileSdk 37`, באפליקציה וגם ב-`shared` |
| גודל ה-APK | 197MB. sherpa מגיעה עם 4 ABIs, ו-google-genai מושך ספריות רבות. לא הופעל כיווץ |
| כפילויות באריזה | ‎`META-INF/INDEX.LIST`‎ וחבריו, ו-`mozilla/public-suffix-list.txt` — מספריות של Google ושל Apache |
| `GeminiApi` (`java.net.http`) ו-`LocalLlmClient` (גם `java.net.http`) | לא נבדקו. `java.net.http` לא קיים באנדרואיד |

## מטרות

- **המשחק המלא על הטאבלט:**
  - לדבר בלחיצה ארוכה על הפרצוף.
  - Claude עונה, ו-Gemini מקריא בקול.
  - משפטי המתנה.
  - התעוררות לבד.
  - איתחול של טביעת קול, וזיהוי מי מדבר.
  - פאנל הפיתוח ופאנל טביעות הקול, שניהם במגע.
- **המחשב ממשיך לעבוד בדיוק כמו היום,** וכל הבדיקות עוברות.
- **ההתקנה והפעלה בפקודה אחת:** `./gradlew :androidApp:installDebug`, או דרך Android Studio.

## לא בתוכנית

- **פרסום ב-Play,** חתימת release, או התקנה אצל אנשים אחרים.
- **שיתוף זיכרון בין המחשב לטאבלט.** לכל מכשיר יש זיכרון משלו (ראו "החלטות").
- **שרת מפתחות.** העיצוב שלו מושהה.
- **מסך לאורך.**
- **SQLite.**
- **שינויים ב-`aiagent-lib`.**

## מה ייחשב כישלון, גם אם הכל עובד

- **המפתחות נכנסים ל-git.** הם יושבים רק ב-`.env` ובתיקיות `build/`.
- **שכפול:** אותו קוד מועתק פעמיים, בין `desktopApp` ל-`androidApp`, או בין `desktopMain` ל-`androidMain`. בנייה
  של השירותים מההגדרות נכתבת פעם אחת.
- **המחשב מתנהג אחרת.**
- **המסך נכבה באמצע ערב.**

## גישות

| גישה | מה היא | החלטה |
|---|---|---|
| `androidApp` מקבל את `shared` ואת `services`, ויש מימושי אנדרואיד ב-`shared/androidMain`, כמו `desktopMain` | אותו מבנה כמו במחשב. לכל פלטפורמה המיקרופון, הרמקול וזיהוי הדובר שלה | **נבחרה** |
| מימושי האנדרואיד בתוך `androidApp` | `shared` נשאר רזה יותר | נפסלה: המחשב שם אותם ב-`desktopMain`, ושני מבנים שונים מבלבלים |
| זיהוי דובר אחד ל-JVM ולאנדרואיד, ב-`services` | בלי שכפול | נפסלה: ה-API של sherpa שונה בין שתי הגרסאות, כפי שהניסוי הראה |

## מה הוחלט

### המבנה

```
androidApp/        (חדש) com.android.application
  MainActivity        מסך מלא, נעול לרוחב, המסך לא נכבה. בונה הכל ופותח את PartyScreen
  AndroidSettings     ההגדרות מ-BuildConfig (שנבנה מה-.env בזמן הבנייה)
  assets/             מודל טביעת הקול, מועתק בזמן הבנייה מ-models/ שבשורש (לא ב-git)
shared/androidMain (מתווסף)
  AndroidMicrophone   AudioRecord: ‏16kHz, מונו, 16 ביט → WAV (wavOf). אותו MIN_BYTES כמו במחשב (9600)
  AndroidSpeaker      AudioTrack (PCM float, מ-pcmSamples). עוצמה לפה, כמו במחשב
  AndroidSpeakerRecognizer  sherpa עם AssetManager — אותה זרימה כמו במחשב (createStream → compute)
services (משתנה)
  ServiceWiring       חדש: בונה את השירותים מהגדרות (settings: (String) -> String?), תיקייה, ו-SpeakerRecognizer.
                      משותף ל-desktopApp ול-androidApp. מחליף את גוף AiWiring.build
  GeminiApi           OkHttp במקום java.net.http — עובד גם במחשב וגם באנדרואיד
desktopApp (משתנה)
  AiWiring            רק: ההגדרות מ-Env, ו-sherpa ל-Linux → ServiceWiring
```

### השירותים

**`ServiceWiring` (ב-`services`):**
- מה הוא מקבל:
  - `settings: (String) -> String?`. במחשב זה `Env::get`, ובאנדרואיד המפה מ-`BuildConfig`.
  - `dataDir: Path`.
  - `recognizer: SpeakerRecognizer`.
- מה הוא מחזיר: `DesktopServices`, שהשם שלו משתנה ל-`AppServices`, ועובר מ-`desktopApp` ל-`services`.
- גם השם של המארח (מ-`ExamplesStorage`) ו-`wakeSchedule(settings)` עוברים ל-`ServiceWiring`. `AiWiring.wakeSchedule` של
  היום עובר לשם, ושתי האפליקציות משתמשות בו.
- אותם מפתחות הגדרה בדיוק: `ANTHROPIC_API_KEY`, `ANTHROPIC_WORKSPACE_ID`, `ANTHROPIC_FALLBACKS`, `GOOGLE_API_KEY`,
  `GOOGLE_STT_MODEL`.

**ב-`Llms` נבנה רק `claude`, בשתי הפלטפורמות.**
- `Llms.gemini` (google-genai) ו-`Llms.local` (Ollama, `java.net.http`) לא בשימוש בשום מקום במשחק.
- `LocalLlmClient` היה קורס באנדרואיד ברגע שהיו בונים אותו.
- את השדות עצמם לא מוחקים מ-`Llms`.

**`GeminiApi` עובר ל-OkHttp:**
- שומרים על ההתנהגות של היום:
  - timeout של 5 שניות לחיבור ו-60 שניות לבקשה.
  - ביטול של הקורוטינה מבטל את הבקשה.
  - אותן הודעות שגיאה (`GeminiException`).
- הגרסה של OkHttp היא זו ש-anthropic-java כבר מביא, וכך אין עוד עותק שלה.

### אנדרואיד

**ההגדרות:**
- `androidApp/build.gradle.kts` קורא את ה-`.env` שבשורש בזמן הבנייה, ויוצר `BuildConfig` עם כל מפתחות
  ההגדרה, כולל `WAKE_MIN_MINUTES` ו-`WAKE_MAX_MINUTES`.
- אם אין `.env`, הבנייה ממשיכה, והאפליקציה עולה "בלי מוח", כמו במחשב בלי מפתח.

**הרשאות:**
- `INTERNET`.
- `RECORD_AUDIO`: מבקשים אותה בהפעלה הראשונה. סירוב מוביל לאותו מסלול כמו מחשב בלי מיקרופון
  (`MicrophoneUnavailable`, ושורה בהודעה).

**המסך:**
- נעול לרוחב, במסך מלא (immersive), ו-`FLAG_KEEP_SCREEN_ON`.
- מחזור החיים: התהליכים מתחילים ב-`onCreate` ונעצרים ב-`onDestroy`. סיבוב המסך לא קורה, כי הוא נעול.
  - כדי שהמשחק לא יתאפס באמצע ערב, למשל כשמחברים מקלדת או כשמצב לילה משתנה, ה-Activity מצהירה על
    `android:configChanges`: ‏`orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|navigation|uiMode|density|fontScale|locale|layoutDirection`.

**טביעת קול:**
- המודל `wespeaker_en_voxceleb_resnet34_LM.onnx` מועתק בזמן הבנייה מ-`models/` לתוך ה-assets של האפליקציה.
- אם הוא חסר, האפליקציה נבנית בלי מודל, ומשתמשת ב-`NoSpeakerRecognizer`, כמו במחשב. את זה בודקים
  ב-`assets.list("")`.
- `MainActivity` בונה את `AndroidSpeakerRecognizer`, עם `assets`, ומעביר אותו ל-`ServiceWiring`, כמו ש-`AiWiring` מעביר
  את sherpa של Linux.

**הזיכרון:** `filesDir` של האפליקציה. שם יושבים `players.json`, `party.json`, `voices.json`, `fillers/` ו-`last-recording.wav`,
באותם שמות כמו ב-`data/` במחשב.

**לוגים:** Logcat. `Log` כבר עושה את זה.

### המסך המשותף (`shared/view`), עבור מגע

- **כפתור מגע לפאנל הפיתוח,** ליד "⚙ הגדרות". במחשב F1 ו-F2 נשארים, כמו היום.
- **ההודעה למעלה לא מזכירה F1.** "אין זיהוי דיבור — F1 כדי להקליד" הופך ל"אין זיהוי דיבור — אפשר להקליד בפאנל
  הפיתוח". הנוסח בשתי הפלטפורמות זהה.
- **לדבר:** לחיצה ארוכה על הפרצוף, שכבר קיימת.
- **מסך מלא:** `onToggleFullscreen` באנדרואיד לא עושה כלום, כי האפליקציה כבר במסך מלא.

### גודל ה-APK

- `abiFilters` = `arm64-v8a` בלבד.
- מחריגים את `com.google.genai` (והתלויות שלו) מהאפליקציה. הוא לא נבנה יותר (ראו "השירותים"). ל-R8 לא צריך
  `-dontwarn`, כי R8 לא מופעל.
- החרגות האריזה מהניסוי.
- R8 לא מופעל, כי Jackson ו-anthropic-java נשענים על reflection. אם הגודל עדיין מפריע, חוזרים לזה.

### `compileSdk`

`37`, גם ב-`shared` (`android { }`) וגם ב-`androidApp`. הפלטפורמה `android-37.0` מותקנת. `minSdk` נשאר 30, ו-`targetSdk`
יהיה 37.

## בדיקה

- **הבדיקות הקיימות:** `./gradlew test` עובר, 101 ומעלה, וכל השמות הקיימים נשארים.
- **בדיקות חדשות** לחלקים שלא תלויים במכשיר:
  - `ServiceWiring`: הגדרות חסרות, יש מפתח או אין, ש-`Llms` נבנה רק עם `claude`.
  - `GeminiApi` מול שרת HTTP מזויף: הנתיב, הכותרת, שגיאה, וביטול.
  - `AndroidSpeaker` מנגן את מה ש-`pcmSamples` מחזיר, ושם כבר יש בדיקות, אז אין צורך בבדיקה חדשה.
- **`./gradlew :androidApp:assembleDebug` עובר,** וגודל ה-APK נרשם.
- **הרצה על הטאבלט, יחד עם המשתמש:**
  - הרשאת מיקרופון.
  - לדבר: הוא עונה בקול.
  - להקליד בפאנל הפיתוח.
  - איתחול של טביעת קול, ואחריו זיהוי.
  - התעוררות לבד.
  - המסך לא נכבה.
  - סגירה ופתיחה מחדש: הזיכרון נשמר.

## לפני שמתחילים

- **משימה 4 של המעבר ל-Multiplatform** (התיעוד, וההרצה במחשב) שמורה ב-commit. העבודה על אנדרואיד מתחילה
  מנקודה נקייה.
- **Android Studio שינה שני קבצים בזמן הפתיחה:** הוא הוסיף ל-`settings.gradle.kts` את ה-plugin `foojay-resolver`, ויצר את
  `gradle/gradle-daemon-jvm.properties`. הקובץ השני גורם ל-Gradle להוריד ולהשתמש ב-JDK 25 של JetBrains, במקום ה-JDK
  שמוגדר ב-`JAVA_HOME`. ההצעה: לא להכניס אותם. מחזירים את `settings.gradle.kts` ומוחקים את הקובץ, אלא אם המשתמש
  מעדיף שהם יישארו.

## מה נשאר לבונה

- **שמות מדויקים, וחלוקה לקבצים** בתוך `androidMain` ו-`androidApp`.
- **הפרטים של `AudioRecord` ושל `AudioTrack`:** גודל הבאפרים, ואיך מדווחים את העוצמה. העוצמה מדווחת בערך 20
  פעם בשנייה, כמו במחשב.
- **באיזה API של OkHttp להשתמש לבקשה שאפשר לבטל.** בודקים ב-Context7.
- **איך מחריגים את google-genai ב-Gradle.** החרגה בתלות של `androidApp` על `services`, או ב-configuration.
- **הוראות ההרצה לאנדרואיד** ב-README וב-`CLAUDE.md`, כולל `adb` ו-Android Studio.
- **`CLAUDE.md`:** הכלל "רק `desktopApp` בונה שירותים" הופך ל"רק האפליקציות (`desktopApp`, `androidApp`) מרכיבות.
  הבנייה עצמה ב-`ServiceWiring`".
- **הניקוי בסוף:** מוחקים את `../aigame-spike` ואת הענף `spike/android`, ומסירים את אפליקציית הניסוי
  (`com.aigame.spike`) מהטאבלט.

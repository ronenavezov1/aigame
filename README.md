# ai-game — המארח

אפליקציה שמנהלת ערב משחקי שתייה — במחשב ובטאבלט אנדרואיד. על המסך יש פרצוף שישן, מתעורר בזמנים
אקראיים כדי לתת משימות, ומקשיב כשלוחצים על הכפתור.

Kotlin, ו-Compose למסך (במחשב Compose Multiplatform, באנדרואיד Jetpack Compose). המוח הוא Claude. הסוכן ולקוחות ה-LLM מגיעים מהספרייה המשותפת
[llm-agent](../aiagent-lib).

## הרצה

```bash
cp .env.example .env      # ולמלא ANTHROPIC_API_KEY
JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :desktopApp:run
```

הוא רץ מתיקיית השורש — שם `.env`, `data/`, `logs/` ו-`models/`. לבנייה צריך גם את ה-SDK של אנדרואיד
(Gradle מגדיר בכל בנייה גם את `androidApp`): `local.properties` עם `sdk.dir=…`, או `ANDROID_HOME`.

הספרייה מחוברת לפי נתיב (`includeBuild("../aiagent-lib")` ב-`settings.gradle.kts`): כל בנייה
של המשחק מקמפלת אותה מהקוד שלה. שינוי ב-`aiagent-lib` נכנס בבנייה הבאה — בלי להעתיק jar
ובלי לפרסם. היא צריכה לשבת ליד `ai-game`, באותה תיקייה.

| מקש | מה הוא עושה |
|---|---|
| רווח / PageUp / PageDown | להחזיק = הוא מקשיב. PageUp/PageDown הם מה שקליקר של מצגות שולח |
| לחיצה ארוכה על הפרצוף | אותו דבר, עם העכבר |
| F1 / 🌙 ערב | מי פה, להקליד במקום לדבר, להעיר אותו, יומן, טווח ההתעוררות (נשמר ב-`party.json`, וגובר על ה-`.env` של המחשב), המתג "הקשבה לחדר", כל כמה דקות הסוכן המאזין עובר, לכל היותר כל כמה דקות הוא מעיר את המארח וכל כמה דקות הוא שומר רגע, הרגעים, ו"ערב חדש" |
| F2 / 👥 שחקנים | נמצא / הלך, טביעות קול (איתחול לכל שחקן, כדי שהוא ידע מי מדבר), ומחיקה |
| F11 | מסך מלא |

## אנדרואיד

אותו משחק, אותו מסך. נבדק על CHCNAV LT800 (אנדרואיד 12). הטאבלט מחובר ב-USB, עם ניפוי באגים ב-USB פעיל:

```bash
JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :androidApp:installDebug
```

או מ-Android Studio: לפתוח את התיקייה, לבחור `androidApp` ו-Run.

- **ההגדרות** — מה-`.env` שבשורש, בזמן הבנייה, אל `BuildConfig` (בתיקיית `build/`, לא ב-git). שינוי ב-`.env` —
  בונים ומתקינים מחדש. המפתחות נמצאים בתוך ה-APK: לא לשלוח אותו לאחרים.
- **טביעת קול** — המודל מ-`models/` מועתק לאפליקציה בזמן הבנייה ("המודל הועתק" בלוג של הבנייה). אין מודל —
  האפליקציה נבנית בלעדיו, וכל מי שמדבר הוא user.
- **במגע** — לחיצה ארוכה על הפרצוף = מדברים. "🌙 ערב" ו-"👥 שחקנים" למעלה. מסך מלא, מסתובב לפי הגדרות הסיבוב של אנדרואיד, לא נכבה.
- **הזיכרון** — בתיקייה של האפליקציה בטאבלט, באותם שמות כמו `data/` במחשב.
- **לוגים** — `adb logcat`.

## הארכיטקטורה

הכללים — מי רשאי לקרוא למי, ומה מותר בכל שכבה — ב-[CLAUDE.md](CLAUDE.md).

שלושה מודולים — משותף, ואפליקציה לכל פלטפורמה:

| מודול | מה יש בו |
|---|---|
| `shared/` | ספריית Kotlin/JVM רגילה: כל השכבות שבציור חוץ מהמסך, הסוכן (`HostOrchestrator`), Gemini, הקבצים, ו-`ServiceWiring` — בונה את השירותים מהגדרות. בלי שום קוד של פלטפורמה |
| `desktopApp/` | `Main`, `AiWiring` (ה-`.env`, `data/` וטביעת הקול של Linux אל `ServiceWiring`), המסך ב-Compose, ומיקרופון ורמקול של מחשב |
| `androidApp/` | `MainActivity` — אותו דבר בטאבלט: `BuildConfig`, התיקייה של האפליקציה, טביעת הקול מה-assets, עותק של המסך ב-Jetpack Compose, ומיקרופון ורמקול של אנדרואיד |

המסך משוכפל — עותק זהה בכל אפליקציה (`view/`). תיקון במסך נעשה בשניהם.

```
 view/                   viewmodel/                repository/ (passive)          process/ (background)
┌──────────────┐ UiEvent ┌────────────────┐ calls  ┌──────────────────────┐ calls ┌──────────────────┐
│ PartyScreen  │───────▶ │ PartyViewModel │──────▶ │ Microphone · Host    │◀──────│ HostProcess      │
│ FaceView     │         │                │        │ Memory · Voiceprint  │       │ RecordingProcess │
│ SpeechPlayer │ ◀────── │ Evening·Players│        │ Room · Voice · ...   │       │ WakeUpProcess    │
│              │         │                │        │                      │       │ RoomProcess      │
└──────────────┘         └───────▲────────┘        └──────────┬───────────┘       └──────────────▲───┘
                                 │ AppStates (read)           │ updateX / addX                   │ listen
                         ┌───────┴────────────────────────────▼──────────────────────────────────┴────────┐
                         │ AppStateManager — the single source of truth                                   │
                         │   states: hostMemory · host · microphone · voiceprint · environment · room     │
                         │   events: hostEvents · recordings · roomRecordings                             │
                         └────────────────────────────────────────────────────────────────────────────────┘
```

- **`state/`** — `AppStateManager`, מקור האמת היחיד. רק רפוזיטורים כותבים אליו; תהליכים רק מאזינים. לכל state יש `StateFlow` לקריאה ו-`updateX { it.copy(...) }`
  לשינוי. האירועים (`AppEvents`) הם `SharedFlow` — אירוע שעבר נעלם. החוצה יוצא רק הצד לקריאה, `AppStates`.
- **`repository/`** — פסיביים: עושים משהו רק כשקוראים להם. בלי scope, בלי לולאות, ולא קוראים זה לזה.
- **`process/`** — חיים בלי מסך: `start()` / `stop()`. מאזינים ל-states ולאירועים, קוראים לרפוזיטורים,
  ומחברים ביניהם. `Main` מפעיל אותם לפני שהחלון נפתח, ועוצר אותם ביציאה.
- **`orchestrator/`** — `HostOrchestrator`, המנצח. בלי זיכרון: כל מה שיש לו מגיע ב-context, והוא מחזיר
  `HostOutput` (מה לומר, איזו הבעה, באיזה קול).
- **`viewmodel/`** — שלושה, אחד לכל מסך: הפרצוף, הערב, השחקנים. מאזינים ל-`AppStates` ומתרגמים למסך. אירוע מהמסך הופך לפונקציה ברפוזיטורי.
- **`view/`** — מציג: הפרצוף, הכתובית והקול, ומסכי הערב והשחקנים. כשסיים להקריא — `SpeechFinished`.

| Repository | התפקיד |
|---|---|
| `MicrophoneRepository` | המיקרופון — רק הוא נוגע במכשיר. הכפתור (`recordings`) וחתיכות של החדר (`roomRecordings`); הכפתור גובר |
| `RoomRepository` | מה שנשמע בחדר מאז הסבב הקודם של הסוכן המאזין. RAM בלבד |
| `SpeechToTextRepository` | הקלטה → טקסט |
| `VoiceprintRepository` | טביעות קול: איתחול, וזיהוי מי מדבר |
| `HostRepository` | הפקודות למארח: `hear`, `wakeNow`, `roomNoticed`, `speechFinished` |
| `MemoryRepository` | הזיכרון: שחקנים, משימות, שיחה ושעון — ל-state, ומיד לקובץ |
| `VoiceRepository` | ממיר משפט לאודיו, בקול ובטון שהמנצח בחר |
| `FillerRepository` | משפטי המתנה ו"לא הבנתי" מ-filler-examples.json, מוקלטים מראש (משפט ששונה — מוקלט מחדש) |

| Process | מאזין ל- | מה הוא עושה |
|---|---|---|
| `HostProcess` | `hostEvents`, הכפתור | אירוע → מגריל שחקנים → `HostOrchestrator` חדש (בכישלון: משפט קבוע) → קול וכתובית. ער / ישן. מקליט את משפטי ההמתנה |
| `RecordingProcess` | `recordings` | מי אמר ומה → `Heard` / `Misheard`. באמצע איתחול — טביעת קול |
| `WakeUpProcess` | השעון | שולח `WakeUp` בזמן אקראי, כל 5–10 דקות |
| `RoomProcess` | המתג, המיקרופון, `roomRecordings` | מקשיב לחדר כל הזמן (לא כשהמארח מדבר): חתיכות של דקה, רק עם דיבור → תמלול. כל כמה דקות `RoomOrchestrator` חדש: שומר רגעים (לכל היותר רגע כל כמה דקות — "רגע לזכור כל", ברירת מחדל 3), מעדכן שחקנים, ומעיר את המארח (`RoomNoticed`): פנו אליו — תמיד; דיברו עליו או קרה משהו — לכל היותר פעם בכמה דקות ("השכמה מהחדר כל", במסך הערב; ברירת מחדל 10). רק כשהוא ישן ואף אחד לא מדבר איתו; אחרת לא מעירים ולא מחכים: הבקשה נשמרת (רק האחרונה), והסבב הבא — גם כשלא נשמע כלום — רואה אותה ומחליט אם לנסות שוב; אחריו, או כשהמתג כבה, היא נשכחת |
| `HomeModelProcess` | — | בהפעלה: שואל את המודל הביתי שאלה אחת, וכותב ביומן אם הוא עונה |

| State | מה הוא מחזיק | נשמר לדיסק |
|---|---|---|
| `HostMemoryState` | שחקנים, השיחה של רבע השעה האחרונה, השעון של המסיבה, רגעים מהערב | שחקנים, שעון ורגעים — כן |
| `HostState` | ישן / ער / חושב / מדבר, הבעה, כתובית | לא |
| `MicrophoneState` | הכפתור מקליט? ההקלטה בעיבוד? חתיכה של החדר? העוצמה | לא |
| `RoomState` | מה שנשמע בחדר מאז הסבב הקודם | לא — ובכוונה |
| `VoiceprintState` | מי באמצע איתחול, ומה השתבש | לא (הטביעות — בתוך השחקנים) |
| `EnvironmentState` | מה מחובר: מוח, שמיעה, מיקרופון. שגיאה אחרונה | לא |

## שמירה בין הפעלות

`MemoryRepository` כותב לקובץ מיד אחרי כל שינוי, ובהדלקה טוען ממנו:

| קובץ | מה יש בו |
|---|---|
| `data/players.json` | השחקנים: רקע, אופי, משימות, יכולות, וטביעת הקול |
| `data/party.json` | השעון: ההתעוררות הבאה, כמה פעמים הוא קם, טווח ההתעוררות, המתג "הקשבה לחדר", כל כמה דקות הסוכן המאזין עובר, ולכל היותר כל כמה דקות הוא מעיר את המארח ושומר רגע |
| `data/moments.json` | רגעים מהערב: שעה ומקרה. המארח רואה אותם ויכול להזכיר. "ערב חדש" מרוקן |

הכתיבה אטומית (`FileStore`): קובץ זמני, `force` לדיסק, ואז החלפה בשם. אחרי נפילת חשמל נשאר או המצב
הקודם או החדש, אף פעם לא חצי קובץ.

המנצח לא זוכר כלום בין תורות: בכל אירוע `HostProcess` מעביר לו את השחקנים ואת סוף השיחה
מ-`HostMemoryState`. לכן הפעלה מחדש שקופה לו לגמרי.

מה שלא נשמר, ובכוונה: הפרצוף, המיקרופון, הכתובית והשיחה עצמה — אין טעם להתעורר באמצע משפט שנקטע.

שעון חדש למסיבה חדשה: למחוק את `data/party.json`. כדי שהמארח ישכח גם את השחקנים — גם את `data/players.json`.

## המודל הביתי — Ollama

לא חובה, ואף סוכן עוד לא משתמש בו. ב-`.env`, כמו כל שרת:

```
LOCAL_LLM_URL=http://192.168.0.10:11434   # המחשב שמריץ את Ollama. ה-IP שלו: hostname -I
LOCAL_LLM_MODEL=gemma4:12b                # ollama list
```

מהטלפון `localhost` הוא הטלפון עצמו, לכן ה-IP ברשת הביתית. הוא השתנה — מעדכנים כאן, ובאנדרואיד בונים ומתקינים
מחדש. מאנדרואיד 17 האפליקציה מבקשת הרשאה לרשת הביתית, רק אם יש כתובת.

## קול ושמיעה — Gemini

עם `GOOGLE_API_KEY` ב-`.env` — מפתח מ-[Google AI Studio](https://aistudio.google.com):

- **קול:** מודלי ההקראה של Gemini. המנצח בוחר לכל משפט קול וטון (`set_voice`):

  | קול | מודל | מתי |
  |---|---|---|
  | `CHARON_PRO` | Pro — עמוק ועשיר, איטי בכשתי שניות | רגעים גדולים |
  | `PUCK` | Flash — קליל ושמח | ברירת המחדל |
  | `FENRIR` | Flash — נרגש ומלא אנרגיה | התלהבות |

  הטון הוא הוראת משחק חופשית ("whispering like a villain"), שנשלחת יחד עם הטקסט.
- **שמיעה:** ההקלטה נשלחת ל-Gemini עם הוראה לתמלל בעברית. שמות השחקנים נכנסים להוראה.

שניהם ב-`speech/` — שירות שממיר קול↔טקסט, לא סוכן. בלי המפתח: כתובית ופה שזז במקום
קול, והקלדה ב"🌙 ערב" (F1) במקום דיבור. אם Gemini לא עונה באמצע הערב, המארח ממשיך בכתובית.

## מה עוד לא אמיתי

| | עכשיו | בהמשך |
|---|---|---|
| מצלמה | אין | Claude רואה את התמונה באותה קריאה. צ'ק-אין וזיהוי לפי בגדים |

המכשירים של המשתמש (מיקרופון, רמקול, ובהמשך מצלמה) הם interface אחד כל אחד ב-`devices/`
(ב-`shared`), עם מימוש בכל אפליקציה, ונבנים ב-`Main` / `MainActivity`. שירותי הדיבור הם interface ב-`speech/`,
ונבנים ב-`ServiceWiring`.

## בדיקות

```bash
JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test
```

`shared` ו-`desktopApp`. כמעט הכל ב-`shared`; ב-`desktopApp` — הפרצוף (`FaceSnapshots`) ובדיקות ה-Live, שקוראות
את ה-`.env`.

מודל מזויף שעונה לפי תסריט. נבדק ש:

- שחקן נרשם ומקבל תשובה.
- המצב שורד "הפעלה מחדש".
- ההגרלה הוגנת, ופעם בעשר יוצאת קבוצה: כל הבנים, כל הבנות או כולם.
- בלי מפתח המארח עדיין אומר משהו.
- קובץ פגום לא מפיל את האפליקציה.

שיחה אמיתית מול Claude, דרך כל השכבות חוץ מהמסך. היא עולה כמה סנטים, וכותבת לתיקייה
זמנית ולא ל-`data/`:

```bash
LIVE_HOST_CHECK=1 JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :desktopApp:test --tests '*LiveHostCheck*'
```

לראות את הפרצוף בכל המצבים בלי לפתוח חלון:

```bash
SNAPSHOTS_DIR=/tmp/faces JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :desktopApp:test --tests '*FaceSnapshots*'
```

## מבנה

```
shared/src/main/
  kotlin/com/aigame/ ServiceWiring (בונה את השירותים לשתי האפליקציות)
    viewmodel/       PartyViewModel · EveningViewModel · PlayersViewModel
    repository/      AppRepository (מה שה-ViewModel מחזיק) · Microphone · SpeechToText · Voiceprint
                     · Host · Memory · Agent · Voice · Filler
    process/         AppProcess (start / stop) · HostProcess · RecordingProcess · WakeUpProcess · RoomProcess
    state/           AppStates (קריאה) · AppStateManager (כתיבה) · AppEvents
                     · HostMemory · Host · Microphone · Voiceprint · Environment (State)
    orchestrator/    HostOrchestrator · HostInput / HostOutput · HostActions · RoomOrchestrator · ProfilerAgent · TaskInventorAgent · Llms
    devices/         Microphone · Speaker (interfaces)
    speech/          SpeechToText · TextToSpeech · SpeakerRecognizer (interfaces) · GeminiApi · GeminiSpeechToText
                     · GeminiTextToSpeech
    storage/         MemoryStore · DataFiles (interfaces) · MemoryStorage
                     · FolderDataFiles · ExamplesStorage · FileStore
    audio/           Wav · Pcm · Saturation · VoicePitch
    util/            clockText · fixed
    objects/         Player · ConversationLine · HostEvent · Task · Ability · PartyClock · Voiceprint · HostExamples · HostName
  resources/         style-examples.json (הסגנון) · task-examples.json · filler-examples.json (משפטי ההמתנה)
desktopApp/src/main/
  kotlin/com/aigame/ Main · AiWiring · Env
    view/            PartyScreen · FaceView · SpeechPlayer · EveningPanel · PlayersPanel
    devices/         JavaSoundMicrophone · JavaSoundSpeaker
    speech/          SherpaSpeakerRecognizer
  resources/         logback.xml
androidApp/src/main/
  kotlin/com/aigame/android/ MainActivity · AndroidSettings · LogcatSlf4j (slf4j → Logcat)
  kotlin/com/aigame/
    view/            עותק של המסך — זהה לזה של desktopApp
    devices/         AndroidMicrophone · AndroidSpeaker
    speech/          AndroidSpeakerRecognizer
  AndroidManifest.xml
```

`AiAgent`, `LlmClient` ושאר מסגרת הסוכן — ב-[aiagent-lib](../aiagent-lib).

כדי לראות כל קלט ופלט של הסוכן: ב-`desktopApp/src/main/resources/logback.xml` לשנות את
`com.aiagent.lib` ל-`DEBUG`.

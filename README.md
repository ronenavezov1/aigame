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
- **הגלאי של השם** — ארבעת הקבצים של המודל מ-`models/` מועתקים לאפליקציה, ל-`assets/kws/`, ולידם `keywords.txt`
  ריק ("המודל של השם הועתק" בלוג של הבנייה). חסר קובץ, או שהגודל של אחד לא נכון (קטוע) — האפליקציה נבנית בלי
  המודל, עם אזהרה בלוג של הבנייה, ולא מקשיבים לשם.
- **במגע** — לחיצה ארוכה על הפרצוף = מדברים. "🌙 ערב" ו-"👥 שחקנים" למעלה. מסך מלא, מסתובב לפי הגדרות הסיבוב של אנדרואיד, לא נכבה.
- **הזיכרון** — בתיקייה של האפליקציה בטאבלט, באותם שמות כמו `data/` במחשב.
- **לוגים** — `adb logcat`.

## הארכיטקטורה

הכללים — מי רשאי לקרוא למי, ומה מותר בכל שכבה — ב-[CLAUDE.md](CLAUDE.md).

שלושה מודולים — משותף, ואפליקציה לכל פלטפורמה:

| מודול | מה יש בו |
|---|---|
| `shared/` | ספריית Kotlin/JVM רגילה: כל השכבות שבציור חוץ מהמסך, הסוכן (`HostOrchestrator`), Gemini, הקבצים, ו-`ServiceWiring` — בונה את השירותים מהגדרות. בלי שום קוד של פלטפורמה |
| `desktopApp/` | `Main`, `AiWiring` (ה-`.env`, `data/`, וטביעת הקול והגלאי של השם של Linux אל `ServiceWiring`), המסך ב-Compose, ומיקרופון ורמקול של מחשב |
| `androidApp/` | `MainActivity` — אותו דבר בטאבלט: `BuildConfig`, התיקייה של האפליקציה, טביעת הקול והגלאי של השם מה-assets, עותק של המסך ב-Jetpack Compose, ומיקרופון ורמקול של אנדרואיד |

המסך משוכפל — עותק זהה בכל אפליקציה (`view/`). תיקון במסך נעשה בשניהם.

```
 view/                   viewmodel/                repository/ (passive)          process/ (background)
┌──────────────┐ UiEvent ┌────────────────┐ calls  ┌──────────────────────┐ calls ┌──────────────────┐
│ PartyScreen  │───────▶ │ PartyViewModel │──────▶ │ Microphone · Host    │◀──────│ HostProcess      │
│ FaceView     │         │                │        │ Memory · Voiceprint  │       │ RecordingProcess │
│ SpeechPlayer │ ◀────── │ Evening·Players│        │ Room · Voice · ...   │       │ WakeUpProcess    │
│              │         │                │        │                      │       │ RoomProcess      │
│              │         │                │        │                      │       │ WakeWordProcess  │
└──────────────┘         └───────▲────────┘        └──────────┬───────────┘       └──────────────▲───┘
                                 │ AppStates (read)           │ updateX / addX                   │ listen
                         ┌───────┴────────────────────────────▼──────────────────────────────────┴────────┐
                         │ AppStateManager — the single source of truth                                   │
                         │   states: hostMemory · host · microphone · voiceprint · environment · room     │
                         │   events: hostEvents · recordings · roomRecordings · answerRecordings          │
                         │           micAudio                                                             │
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
| `MicrophoneRepository` | המיקרופון — רק הוא נוגע במכשיר. הכפתור (`recordings`), חתיכות של החדר (`roomRecordings`), וההקשבה לתשובה אחרי שקראו לו בשם (`answerRecordings`); הכפתור גובר. בזמן חתיכה או הקשבה — כל קטע של 50ms גם ל-`micAudio` |
| `RoomRepository` | מה שנשמע בחדר מאז הסבב הקודם של הסוכן המאזין. RAM בלבד |
| `SpeechToTextRepository` | הקלטה → טקסט |
| `VoiceprintRepository` | טביעות קול: איתחול, וזיהוי מי מדבר |
| `HostRepository` | הפקודות למארח: `hear`, `wakeNow`, `roomNoticed`, `speechFinished`. והקריאה בשם (`HostState.call`, שלושה שלבים, לכל שלב בעלים): `called`, `listenForAnswer`, `heardAnswer`, `answering` / `nobodyAnswered`, `endListening` / `callEnded`. הוא שואל שאלה — `asking`: אותם שלבים, בלי `Called` |
| `MemoryRepository` | הזיכרון: שחקנים, משימות, שיחה ושעון — ל-state, ומיד לקובץ |
| `WakeWordRepository` | הגלאי של השם (`WakeWordDetector`): `hears` על כל קטע של החדר, `reset` בין חתיכות, `close` ב-`AppRepository.close`. הגלאי — sherpa, מהאפליקציה; אין מודל, או שהוא לא עלה — `NoWakeWordDetector`, שלא שומע כלום |
| `VoiceRepository` | ממיר משפט לאודיו, בקול ובטון שהמנצח בחר |
| `FillerRepository` | משפטי המתנה, "לא הבנתי", ומשפטי הקריאה בשם ("מה אתה רוצה??" / "מה?" / "טוב, לא משנה.") מ-filler-examples.json, מוקלטים מראש (משפט ששונה — מוקלט מחדש) |

| Process | מאזין ל- | מה הוא עושה |
|---|---|---|
| `HostProcess` | `hostEvents`, הכפתור | אירוע → מגריל שחקנים → `HostOrchestrator` חדש (בכישלון: משפט קבוע) → קול וכתובית. ער / ישן. מקליט את משפטי ההמתנה. קראו לו בשם (`Called`): משפט מוכן, ורק אחרי שסיים — `listenForAnswer`; התשובה — בלי משפט המתנה; `NobodyAnswered` — "טוב, לא משנה." שאל שאלה שהוא צריך את התשובה עליה (`awaitsAnswer`: שחקן חדש, "מי זה?") — `asking`, ואחרי שסיים `listenForAnswer`; לא ענו, או שנשמע רק דיבור בחדר — בשקט |
| `RecordingProcess` | `recordings`, `answerRecordings` | מי אמר ומה → `Heard` / `Misheard`. באמצע איתחול — טביעת קול. ההקלטה של ההקשבה לתשובה → `heardAnswer` (לא לאיתחול) |
| `WakeUpProcess` | השעון | שולח `WakeUp` בזמן אקראי, כל 5–10 דקות |
| `RoomProcess` | המתג, המיקרופון, `roomRecordings` | מקשיב לחדר כל הזמן (לא כשהמארח מדבר, ולא מהשם ועד שההקשבה לתשובה נסגרת): חתיכות של דקה, רק עם דיבור → תמלול. כל כמה דקות `RoomOrchestrator` חדש: שומר רגעים (לכל היותר רגע כל כמה דקות — "רגע לזכור כל", ברירת מחדל 3), מעדכן שחקנים, ומעיר את המארח (`RoomNoticed`): פנו אליו — תמיד; דיברו עליו או קרה משהו — לכל היותר פעם בכמה דקות ("השכמה מהחדר כל", במסך הערב; ברירת מחדל 10). רק כשהוא ישן, אף אחד לא מדבר איתו ולא קראו לו בשם; אחרת לא מעירים ולא מחכים: הבקשה נשמרת (רק האחרונה), והסבב הבא — גם כשלא נשמע כלום — רואה אותה ומחליט אם לנסות שוב; אחריו, או כשהמתג כבה, היא נשכחת |
| `WakeWordProcess` | `micAudio`, הקריאה (`HostState.call`), המיקרופון | האוזניים של הקריאה בשם: הגלאי שמע את השם בקטעי החדר (יש כאלה רק כשההקשבה לחדר רצה), והוא פנוי → `called`. כש-`HostProcess` סיים את המשפט המוכן (`LISTENING`) — פותח את המיקרופון לתשובה ומחליט לפי הדיבור, מול הרעש של החדר: התחילו וסיימו → ההקלטה ל-`answerRecordings`; לא התחילו בזמן → `nobodyAnswered`. הכפתור גובר: ההקלטה שלו היא התשובה. הוא זה ששאל (`call.question`) — אותו דבר, עם זמנים ארוכים יותר. קריאה שלא נסגרה — נמחקת אחרי זמן קבוע. הזמנים והספים — ב-`CallTiming`. בלי גלאי (`NoWakeWordDetector`) — אף לולאה לא רצה |
| `HomeModelProcess` | — | בהפעלה: שואל את המודל הביתי שאלה אחת, וכותב ביומן אם הוא עונה |

| State | מה הוא מחזיק | נשמר לדיסק |
|---|---|---|
| `HostMemoryState` | שחקנים, השיחה של רבע השעה האחרונה, השעון של המסיבה, רגעים מהערב | שחקנים, שעון ורגעים — כן |
| `HostState` | ישן / ער / חושב / מדבר, הבעה, כתובית, הקריאה בשם (`call`: `CALLED` / `LISTENING` / `ANSWERING`), ומתי סיים לדבר | לא |
| `MicrophoneState` | הכפתור מקליט? ההקלטה בעיבוד? חתיכה של החדר? מקשיב לתשובה? העוצמה | לא |
| `RoomState` | מה שנשמע בחדר מאז הסבב הקודם | לא — ובכוונה |
| `VoiceprintState` | מי באמצע איתחול, ומה השתבש | לא (הטביעות — בתוך השחקנים) |
| `EnvironmentState` | מה מחובר: מוח, שמיעה, טביעת קול, הגלאי של השם, מיקרופון. שגיאה אחרונה | לא |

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

  הטון הוא הוראת משחק חופשית ("whispering like a villain"), שנשלחת בנפרד מהטקסט — כדי שלא תיאמר בקול.
- **שמיעה:** ההקלטה נשלחת ל-Gemini עם הוראה לתמלל בעברית. שמות השחקנים נכנסים להוראה.

שניהם ב-`speech/` — שירות שממיר קול↔טקסט, לא סוכן. בלי המפתח: כתובית ופה שזז במקום
קול, והקלדה ב"🌙 ערב" (F1) במקום דיבור. אם Gemini לא עונה באמצע הערב, המארח ממשיך בכתובית.

## על המכשיר — sherpa-onnx

שני מודלים קטנים רצים על המחשב או על הטאבלט עצמו, בלי רשת ובלי עלות. הם ב-`models/`, שלא נכנסת ל-git. במחשב
הם נקראים משם בהרצה (נתיב יחסי — מתיקיית השורש); בטאבלט הם מועתקים לאפליקציה בבנייה (ראו "אנדרואיד"). מודל
חסר — האפליקציה עולה בלעדיו, עם שורה ביומן.

- **טביעת קול** — `models/wespeaker_en_voxceleb_resnet34_LM.onnx`. במחשב `VOICEPRINT_MODEL` (בסביבה או ב-`.env`)
  מחליף את הנתיב. בלי המודל — כל מי שמדבר הוא user.
- **הגלאי של השם** — זיהוי מילת מפתח (KWS) של sherpa-onnx, עם המודל `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`
  (אנגלית). הוא מגיע מה-releases של הפרויקט sherpa-onnx ב-GitHub, בתג `kws-models` — ארכיון באותו שם. פותחים אותו
  בתוך `models/dl-gigaspeech/`, כך שהקבצים יושבים ב-`models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01/`
  (לא ישר ב-`models/`: שם הקוד לא מחפש, ואין גלאי). ממנה נחוצים ארבעה קבצים, כ-5MB:
  `encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx`, ‏`decoder-…` ו-`joiner-…` (באותו סיום), ו-`tokens.txt`. במחשב
  `WAKE_WORD_MODEL` (גם הוא בסביבה או ב-`.env`) מחליף את התיקייה — לא את המודל: הגדלים נבדקים. הטאבלט לוקח תמיד
  מהתיקייה הזאת. בלי המודל — לא מקשיבים לשם. הקוד: `SherpaWakeWordDetector` במחשב, `AndroidWakeWordDetector` בטאבלט.
  - השם בטוקנים של המודל — "JIMMY CLOUD" (`▁ J IM M Y ▁C LO U D`) — הספים, והגודל המדויק של כל קובץ: ב-`WakeWordModel`
    (`speech/` ב-`shared`). כיול של הגלאי — רק שם. החלפת מודל — גם בסקריפט הבנייה של הטאבלט וב-`AiWiring`
    (`WakeWordBuildScriptTest` בודק שהם שווים).
  - נבדק לפני sherpa: קובץ בגודל לא נכון (הורדה שנקטעה), וחיזוק (`:`) או סף (`#`) שאינם מספר — sherpa מפיל עליהם את
    כל האפליקציה, בלי חריגה; וטוקן שאין במודל. בכל אחד — אין גלאי, עם שורה ביומן. במחשב הכל נבדק בהפעלה; בטאבלט
    הגודל נבדק בבנייה.
  - שומע רק כשההקשבה לחדר רצה: המתג "הקשבה לחדר" פועל, ויש Claude ו-Gemini. אין גלאי והמתג פועל — שורה בהודעה
    למעלה: "אין גלאי של השם — לא שומע כשקוראים לו".

## מה עוד לא אמיתי

| | עכשיו | בהמשך |
|---|---|---|
| מצלמה | אין | Claude רואה את התמונה באותה קריאה. צ'ק-אין וזיהוי לפי בגדים |
| הקריאה בשם | גלאי מקומי (sherpa) בשתי האפליקציות, ו-`Main` / `MainActivity` מפעילים את `WakeWordProcess`. המודל והספים נבחרו בניסויים על קול סינתטי — בחדר אמיתי ועל הטאבלט עוד לא נבדקו | כיול בחדר אמיתי ועל הטאבלט: הספים (`WakeWordModel`), חלונות ההד (`CallTiming`), ומדידת המעבד |

המכשירים של המשתמש (מיקרופון, רמקול, ובהמשך מצלמה) הם interface אחד כל אחד ב-`devices/`
(ב-`shared`), עם מימוש בכל אפליקציה, ונבנים ב-`Main` / `MainActivity`. שירותי הדיבור הם interface ב-`speech/`:
השמיעה והקול (Gemini) נבנים ב-`ServiceWiring`; טביעת הקול והגלאי של השם — באפליקציה (`AiWiring` / `MainActivity`),
ומועברים ל-`ServiceWiring.build`.

## בדיקות

```bash
JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test
```

`shared` ו-`desktopApp`. כמעט הכל ב-`shared`; ב-`desktopApp` — הפרצוף (`FaceSnapshots`), הגלאי של השם כשאין
מה לבנות (`WakeWordWiringTest`: אין מודל, קובץ קטוע, טוקן או מספר פגומים), שסקריפט הבנייה של הטאבלט לוקח אותו
מודל (`WakeWordBuildScriptTest`), ובדיקות ה-Live: רצות רק עם משתנה סביבה, וכולן חוץ מהגלאי של השם קוראות את ה-`.env`.

מודל מזויף שעונה לפי תסריט. נבדק ש:

- שחקן נרשם ומקבל תשובה; חדש — נשאל שאלה אחת, ומה שענה נכתב ברקע שלו.
- המצב שורד "הפעלה מחדש".
- ההגרלה הוגנת, ופעם בעשר יוצאת קבוצה: כל הבנים, כל הבנות או כולם.
- בלי מפתח המארח עדיין אומר משהו.
- קובץ פגום לא מפיל את האפליקציה.

שיחה אמיתית מול Claude, דרך כל השכבות חוץ מהמסך. היא עולה כמה סנטים, וכותבת לתיקייה
זמנית ולא ל-`data/`:

```bash
LIVE_HOST_CHECK=1 JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :desktopApp:test --tests '*LiveHostCheck*'
```

היכרות עם שחקן חדש, ושם שכבר ברשימה — שיחות של כמה תורות מול Claude, מודפסות לקריאה (עולה כסף; המספר — כמה
פעמים כל שיחה):

```bash
LIVE_INTRO_CHECK=1 JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :desktopApp:test --tests '*LiveIntroCheck*'
```

הגלאי של השם, באמת: הספרייה המקומית והמודל מ-`models/`, על קובצי הבדיקה שבאו עם המודל, בקטעים של 50ms. מקומית,
בלי רשת. הקלטה של השם אין — את השמיעה מוכיחה מילה שהמודל מכיר ("LIGHT UP"), ונבדק שהשם לא נשמע במשפטים שאין בהם אותו:

```bash
LIVE_WAKE_WORD_CHECK=1 JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :desktopApp:test --rerun --tests '*LiveWakeWordCheck*'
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
                     · Host · Memory · Agent · Voice · Filler · WakeWord
    process/         AppProcess (start / stop) · HostProcess · RecordingProcess · WakeUpProcess · RoomProcess
                     · WakeWordProcess (שומע את השם) · NameGates (השערים של הקריאה בשם)
    state/           AppStates (קריאה) · AppStateManager (כתיבה) · AppEvents
                     · HostMemory · Host · Microphone · Voiceprint · Environment (State)
    orchestrator/    HostOrchestrator · HostInput / HostOutput · HostActions · RoomOrchestrator · ProfilerAgent · TaskInventorAgent · Llms
    devices/         Microphone · Speaker (interfaces)
    speech/          SpeechToText · TextToSpeech · SpeakerRecognizer · WakeWordDetector (interfaces) · GeminiApi
                     · GeminiSpeechToText · GeminiTextToSpeech · NoWakeWordDetector (בלי גלאי)
                     · WakeWordModel (המודל של השם: הקבצים, המילה והספים)
    storage/         MemoryStore · DataFiles (interfaces) · MemoryStorage
                     · FolderDataFiles · ExamplesStorage · FileStore
    audio/           Wav · Pcm · Saturation · VoicePitch · NoiseFloor (הרעש של החדר) · SpeechEdges (התחילו / סיימו לענות)
    util/            clockText · fixed
    objects/         Player · ConversationLine · HostEvent · Task · Ability · PartyClock · Voiceprint · HostExamples · HostName
                     · CallTiming (הזמנים והספים של הקריאה בשם) · MicAudio
  resources/         style-examples.json (הסגנון) · task-examples.json (המשימות; "נועזת": true — מיניות ומגע, בלי הסימון — רגילה) · filler-examples.json (משפטי ההמתנה)
desktopApp/src/main/
  kotlin/com/aigame/ Main · AiWiring · Env
    view/            PartyScreen · FaceView · SpeechPlayer · EveningPanel · PlayersPanel
    devices/         JavaSoundMicrophone · JavaSoundSpeaker
    speech/          SherpaSpeakerRecognizer · SherpaWakeWordDetector (הגלאי של השם)
  resources/         logback.xml
androidApp/src/main/
  kotlin/com/aigame/android/ MainActivity · AndroidSettings · LogcatSlf4j (slf4j → Logcat)
  kotlin/com/aigame/
    view/            עותק של המסך — זהה לזה של desktopApp
    devices/         AndroidMicrophone · AndroidSpeaker
    speech/          AndroidSpeakerRecognizer · AndroidWakeWordDetector (הגלאי של השם)
  AndroidManifest.xml
```

`AiAgent`, `LlmClient` ושאר מסגרת הסוכן — ב-[aiagent-lib](../aiagent-lib).

כדי לראות כל קלט ופלט של הסוכן: ב-`desktopApp/src/main/resources/logback.xml` לשנות את
`com.aiagent.lib` ל-`DEBUG`.

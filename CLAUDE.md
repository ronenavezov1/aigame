# ai-game — כללי ארכיטקטורה

הכללים האלה מחייבים כל קוד חדש. כשקוד קיים סותר אותם — הקוד הוא שצריך להשתנות.

## המודולים

| מודול | מה יש בו |
|---|---|
| `shared/` | ספריית Kotlin/JVM רגילה: כל מה שאינו מסך — הלוגיקה, הסוכן, Gemini, הקבצים, ו-`ServiceWiring` שבונה את השירותים. בלי שום קוד של פלטפורמה |
| `desktopApp/` | המשחק במחשב: `Main`, ה-`.env` → `AiWiring` → `ServiceWiring`, המסך (`view/`, Compose), ומיקרופון / רמקול / טביעת קול / גלאי השם של מחשב |
| `androidApp/` | המשחק בטאבלט: `MainActivity`, ה-`.env` (דרך `BuildConfig`, בזמן הבנייה) → `ServiceWiring`, המסך (`view/`, Jetpack Compose), ומיקרופון / רמקול / טביעת קול / גלאי השם של אנדרואיד |

פלטפורמה חדשה = אפליקציה חדשה ליד השתיים, בלי לגעת ב-`shared`.

## השכבות

| תיקייה | מודול | מה יש בה |
|---|---|---|
| `view/` | כל אפליקציה | המסך — עותק בכל אפליקציה |
| `devices/` | `shared` + אפליקציה | `Microphone`, `Speaker` — ה-interfaces ב-`shared`, המימוש בכל אפליקציה. במיקרופון נוגע רק `MicrophoneRepository` |
| `viewmodel/` | `shared` | שלושה — הפרצוף, הערב, השחקנים: מתרגמים states למסך, ואירועים מהמסך לפונקציות ברפוזיטורי |
| `repository/` | `shared` | פסיביים: עושים משהו רק כשקוראים להם |
| `process/` | `shared` | חיים בלי מסך: `start()` / `stop()`, מאזינים ומגיבים. `WakeWordProcess` (שומע את השם ומקשיב לתשובה) מופעל כמו כולם; בלי גלאי (`NoWakeWordDetector`) הוא לא מקשיב לשם |
| `state/` | `shared` | `AppStateManager` וה-States — מקור האמת היחיד |
| `audio/` | `shared` | WAV, עוצמה, רוויה, גובה קול — Kotlin טהור |
| `util/` | `shared` | שעה מקומית (`clockText`), עיגול מספרים (`fixed`) |
| `objects/` | `shared` | אובייקטי-תחום |
| `speech/` | `shared` + אפליקציה | קול ↔ טקסט: ה-interfaces, Gemini, ו-`WakeWordModel` — הקבצים, המילה והספים של הגלאי של השם (`shared`); טביעת הקול והגלאי של השם, sherpa (בכל אפליקציה) |
| `storage/` | `shared` | ה-interfaces של האחסון, והקבצים ב-`data/`: השחקנים (כל אחד עם טביעת הקול שלו), השעון, ורגעים מהערב |
| `orchestrator/` | `shared` | הסוכן: קלט → פלט (`HostInput` / `HostOutput`), בלי מצב. כל מה שיש לו מגיע ב-context. `HostProcess` בונה אותו מחדש בכל תור |

קובצי הדוגמאות לסוכן — הסגנון, המשימות, משפטי ההמתנה — ב-`shared/src/main/resources/`. השם שלו קבוע בקוד: `HOST_NAME` ב-`objects/`.

## מי רשאי לקרוא למי

| מי | רשאי | אסור |
|---|---|---|
| ViewModel | `AppRepository` והרפוזיטורים שהוא חושף, `AppStates` (קריאה) | תהליכים, `AppStateManager` (כתיבה) |
| Repository | `AppStateManager`, ה-interfaces של `storage/`, `speech/`, `devices/` | רפוזיטורי אחר, תהליך |
| Process | רפוזיטורים, `AppStates` (קריאה), orchestrator (בונה ומריץ) | תהליך אחר, `AppStateManager` (כתיבה) |

## `shared` ואפליקציות

- `shared` היא ספריית Kotlin/JVM רגילה — המחשב והאנדרואיד מריצים אותה כמו שהיא. מותרות בה ספריות JVM
  שקיימות גם באנדרואיד. **אסור בה:** Compose, `androidx.`, `android.`, `javax.sound`, `java.awt`,
  `java.net.http` (רשת — OkHttp). ספרייה עם גרסה נפרדת לכל פלטפורמה (Compose, lifecycle) לא נכנסת
  ל-`shared`: הקוד היה מתקמפל מול גרסה אחת ונופל בשנייה.
- מה שקיים רק בפלטפורמה אחת: interface ב-`shared`, המימוש באפליקציה.
- **המסך משוכפל:** `view/` בכל אפליקציה, שני העותקים זהים. תיקון במסך נעשה בשניהם —
  `diff -r desktopApp/src/main/kotlin/com/aigame/view androidApp/src/main/kotlin/com/aigame/view` צריך להיות ריק.
  הבדל מכוון — בהערה בראש הקובץ, בשני העותקים.
- רק `ServiceWiring` בונה שירותים. רק האפליקציות קוראות לו: מעבירות הגדרות, תיקייה, וטביעת הקול
  והגלאי של השם של הפלטפורמה, ומחברות את מה שחוזר ל-`AppRepository`.
- הלוג — slf4j בכל מקום: logback במחשב, `LogcatSlf4j` באנדרואיד.
- בדיקות: `./gradlew test` מריץ את הבדיקות של `shared` ו-`desktopApp`. ב-`shared/src/testFixtures` —
  `ScriptedLlm` ו-`FakeContext`, גם לבדיקות של `desktopApp`.

## StateManager

- `AppStateManager` — מופע אחד, מקור האמת היחיד.
- מחזיק states (`StateFlow`) ומחלקה נפרדת של אירועים (`SharedFlow`). אירוע חי בזיכרון — גם הוא סוג של מצב.
- שני צדדים:
  - **קריאה** — `AppStates` (interface) ו-`AppEventFlows`: רק flows. זה מה שיוצא החוצה.
  - **כתיבה** — `AppStateManager` ו-`AppEvents`: פונקציות `updateX` / `addX`. **רק רפוזיטורים** — גם states וגם
    אירועים. לכל state ולכל אירוע יש מקום אחד שמשנה אותו: פונקציה עם שם ברפוזיטורי.
- כל flow: ה-Mutable פרטי, החוצה יוצא רק `StateFlow` / `SharedFlow`, ושינוי רק דרך פונקציה אחת עם שם.
- מ-state אפשר לקחת צילום (`.value`) או להאזין (`collect`). מאירוע — רק להאזין: אירוע שעבר נעלם.
- לכל אירוע מחליטים במפורש מה קורה כשהבאפר מלא, וכותבים בהערה למה. `DROP_OLDEST` זורק בשקט —
  רק כשמותר לאבד. מידע שאסור לאבד: `BufferOverflow.SUSPEND` עם `emit`.
- אירוע שנשלח כשאף אחד לא מאזין — הולך לאיבוד. לכן תהליך מתחיל להאזין לפני שמישהו שולח.

## Repository

- פסיבי: עושה משהו רק כשקוראים לו — קורא, כותב, מעדכן state, שולח אירוע — ומחזיר.
- מחזור החיים: `init` ו-`close` בלבד. אין `start` / `stop`.
- אין `CoroutineScope`, אין `launch`, אין לולאות. פונקציות `suspend` — מותרות.
- לא קורא לרפוזיטורי אחר, ולא לתהליך. מי שצריך שניים — תהליך.

## Process

- משהו שחי בלי מסך. בתיקייה `process/`, והשם נגמר ב-`Process`.
- `start()` / `stop()`. כל עבודה ברקע רצה בתהליך.
- כל לולאה בתהליך עומדת בפני עצמה: לולאה שנופלת נרשמת ביומן, והאחרות ממשיכות (`AppProcess` דואג לזה).
- מאזין ל-states ולאירועים, מחליט, וקורא לרפוזיטורים. **לא כותב בעצמו** — מקבל רק את `AppStates`
  (צד הקריאה), והקומפיילר אוכף: אין לו `updateX` ואין לו `addX`. שינוי — דרך פונקציה ברפוזיטורי.
- רק תהליך מחבר בין רפוזיטורים.
- לא קורא לתהליך אחר. תהליכים מדברים רק דרך states ואירועים.

## ViewModel

- מחזיק רק את `AppRepository`.
- מאזין ל-state דרך `AppStates` — קריאה בלבד. אירוע מהמסך → פונקציה ברפוזיטורי.
- לא מכיר תהליכים.
- מחלקה רגילה, בלי ה-ViewModel של lifecycle: scope משלו על `Dispatchers.Default`, ו-`close()` שמבטל אותו.
- אחד לכל מסך: `PartyViewModel` (הפרצוף), `EveningViewModel` (🌙 ערב), `PlayersViewModel` (👥 שחקנים). לכל אחד
  מצב משלו (`PartyUi` / `EveningUi` / `PlayersUi`) ואירועים משלו.

## AppRepository ו-Main

- `AppRepository` — הרפוזיטורי שכל ViewModel מחזיק. מקבל מ-`Main` את `AppStateManager` ואת השירותים
  (שמיעה, קול, טביעת קול, הגלאי של השם, מיקרופון, אחסון, קבצים, ואם יש מוח). ב-`init` בונה את הרפוזיטורים וטוען אותם מהדיסק (`load()`),
  ואחרי זה לא קורא לאף אחד מהם. ב-`close` סוגר אותם. חושף אותם ואת `AppStates`.
- `Main` (במחשב) ו-`MainActivity` (בטאבלט) — בונים את `AppStateManager` (צד הכתיבה הולך ל-`AppRepository`,
  ולתהליכים — רק כ-`AppStates`), את השירותים (`ServiceWiring`), את `AppRepository` ואת התהליכים, ומפעילים אותם (`start`) לפני
  שהמסך עולה, ואת שלושת ה-ViewModels. ביציאה (`onDestroy` בטאבלט): `stop` לתהליכים, `close` ל-ViewModels, ואחר כך
  `close` ל-`AppRepository`.

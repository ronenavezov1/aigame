# ai-game — כללי ארכיטקטורה

הכללים האלה מחייבים כל קוד חדש. כשקוד קיים סותר אותם — הקוד הוא שצריך להשתנות.

## המודולים

| מודול | מה יש בו |
|---|---|
| `shared/` | Multiplatform (מחשב + אנדרואיד): הלוגיקה והמסך. `commonMain` — הקוד המשותף; `desktopMain` / `androidMain` — מה שקיים רק בפלטפורמה אחת |
| `services/` | JVM (רץ גם באנדרואיד): הסוכן, Gemini, הקבצים, ו-`ServiceWiring` שבונה את השירותים. מממש את ה-interfaces של `shared` |
| `desktopApp/` | המשחק במחשב: `Main`, וה-`.env` → `AiWiring` → `ServiceWiring` |
| `androidApp/` | המשחק בטאבלט: `MainActivity`, וה-`.env` (דרך `BuildConfig`, בזמן הבנייה) → `ServiceWiring` |

## השכבות

| תיקייה | מודול | מה יש בה |
|---|---|---|
| `view/` | `shared` | המסך, ו-`devices/` — מיקרופון ורמקול (ה-interfaces משותפים, המימוש לכל פלטפורמה) |
| `viewmodel/` | `shared` | מתרגם states ל-`UiState`, ואירועים מהמסך לפונקציות ברפוזיטורי |
| `repository/` | `shared` | פסיביים: עושים משהו רק כשקוראים להם |
| `process/` | `shared` | חיים בלי מסך: `start()` / `stop()`, מאזינים ומגיבים |
| `state/` | `shared` | `AppStateManager` וה-States — מקור האמת היחיד |
| `brain/` | `shared` | `Brain`, `AgentMemory`, קלט ופלט של תור — המוח, מבחוץ |
| `audio/` | `shared` | WAV, עוצמה, רוויה, גובה קול — Kotlin טהור |
| `platform/` | `shared` | `Log`, שעון ושעה, עיגול מספרים — במקום ה-API של JVM |
| `objects/` | `shared` | אובייקטי-תחום |
| `speech/` | `shared` + `services` | ה-interfaces של קול ↔ טקסט (`shared`); Gemini (`services`); sherpa (`shared/desktopMain`) |
| `storage/` | `shared` + `services` | ה-interfaces של האחסון (`shared`); הקבצים ב-`data/` (`services`) |
| `orchestrator/` | `services` | הסוכן: קלט → פלט, בלי מצב. כל מה שיש לו מגיע ב-context |

קובצי הדוגמאות לסוכן — השם שלו, הסגנון, המשימות — ב-`services/src/main/resources/`.

## מי רשאי לקרוא למי

| מי | רשאי | אסור |
|---|---|---|
| ViewModel | `AppRepository` והרפוזיטורים שהוא חושף, `AppStates` (קריאה) | תהליכים, `AppStateManager` (כתיבה) |
| Repository | `AppStateManager`, ה-interfaces של `brain/`, `storage/`, `speech/` | רפוזיטורי אחר, תהליך |
| Process | רפוזיטורים, `AppStateManager` | תהליך אחר |

## Multiplatform

- `commonMain` משתמש רק ב-Kotlin ובספריות Multiplatform. אין בו `java.`, `javax.` או `org.slf4j` — הקומפיילר
  אוכף, כי הוא מתקמפל גם לאנדרואיד. במקומם: `platform/` (`Log`, `nowMillis`, `clockText`, `fixed`) ו-`audio/`.
- `shared` לא תלוי ב-`services` — גם לא בבדיקות. הקוד המשותף מדבר עם `services` רק דרך interfaces.
- מה שקיים רק בפלטפורמה אחת: interface ב-`commonMain` ומימוש ב-`desktopMain` / `androidMain` (או ב-`services`).
  `expect` / `actual` — רק לפונקציות קטנות (`platform/`), לא למחלקות.
- רק `ServiceWiring` (ב-`services`) בונה שירותים. רק האפליקציות — `desktopApp` ו-`androidApp` — קוראות לו:
  מעבירות הגדרות, תיקייה וטביעת קול של הפלטפורמה, ומחברות את מה שחוזר ל-`AppRepository`.
- `services` רץ גם באנדרואיד: בלי `java.net.http` (רשת — OkHttp), ובלי מה שאין ב-Android.
- בדיקות: `./gradlew test` מריץ את הבדיקות של `shared`, `services` ו-`desktopApp`. בדיקה שצריכה גם את `shared` וגם את `services` — ב-`desktopApp`.

## StateManager

- `AppStateManager` — מופע אחד, מקור האמת היחיד.
- מחזיק states (`StateFlow`) ומחלקה נפרדת של אירועים (`SharedFlow`). אירוע חי בזיכרון — גם הוא סוג של מצב.
- שני צדדים:
  - **קריאה** — `AppStates` (interface) ו-`AppEventFlows`: רק flows. זה מה שיוצא החוצה.
  - **כתיבה** — `AppStateManager` ו-`AppEvents`: פונקציות `updateX` / `addX`. רק רפוזיטורים ותהליכים.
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
- מאזין ל-states ולאירועים, קורא לרפוזיטורים, וכותב ל-`AppStateManager`.
- רק תהליך מחבר בין רפוזיטורים.
- לא קורא לתהליך אחר. תהליכים מדברים רק דרך states ואירועים.

## ViewModel

- מחזיק רק את `AppRepository`.
- מאזין ל-state דרך `AppStates` — קריאה בלבד. אירוע מהמסך → פונקציה ברפוזיטורי.
- לא מכיר תהליכים.

## AppRepository ו-Main

- `AppRepository` — הרפוזיטורי שה-ViewModel מחזיק. מקבל מ-`Main` את `AppStateManager` ואת השירותים
  (מוח, שמיעה, קול, טביעת קול, אחסון, קבצים). ב-`init` בונה את הרפוזיטורים וטוען אותם מהדיסק (`load()`),
  ואחרי זה לא קורא לאף אחד מהם. ב-`close` סוגר אותם. חושף אותם ואת `AppStates`.
- `Main` (במחשב) ו-`MainActivity` (בטאבלט) — בונים את `AppStateManager` (הוא צריך את צד הכתיבה בשביל
  התהליכים), את השירותים (`ServiceWiring`), את `AppRepository` ואת התהליכים, ומפעילים אותם (`start`) לפני
  שהמסך עולה. ביציאה (`onDestroy` בטאבלט): `stop` לתהליכים, ואחר כך `close` ל-`AppRepository`.

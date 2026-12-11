# ai-game — כללי ארכיטקטורה

הכללים האלה מחייבים כל קוד חדש. כשקוד קיים סותר אותם — הקוד הוא שצריך להשתנות.

## השכבות

| תיקייה | מה יש בה |
|---|---|
| `view/` | המסך, ו-`devices/` — מיקרופון ורמקול |
| `viewmodel/` | מתרגם states ל-`UiState`, ואירועים מהמסך לפונקציות ברפוזיטורי |
| `repository/` | פסיביים: עושים משהו רק כשקוראים להם |
| `process/` | חיים בלי מסך: `start()` / `stop()`, מאזינים ומגיבים |
| `state/` | `AppStateManager` וה-States — מקור האמת היחיד |
| `storage/` | הזיכרון על הדיסק |
| `orchestrator/` | הסוכן: קלט → פלט, בלי מצב. כל מה שיש לו מגיע ב-context |
| `objects/` | אובייקטי-תחום |
| `speech/` | שירותי קול ↔ טקסט |

## מי רשאי לקרוא למי

| מי | רשאי | אסור |
|---|---|---|
| ViewModel | `AppRepository` והרפוזיטורים שהוא חושף, `AppStates` (קריאה) | תהליכים, `AppStateManager` (כתיבה) |
| Repository | `AppStateManager`, `storage/`, `speech/`, `orchestrator/` | רפוזיטורי אחר, תהליך |
| Process | רפוזיטורים, `AppStateManager` | תהליך אחר |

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
- מאזין ל-states ולאירועים, קורא לרפוזיטורים, וכותב ל-`AppStateManager`.
- רק תהליך מחבר בין רפוזיטורים.
- לא קורא לתהליך אחר. תהליכים מדברים רק דרך states ואירועים.

## ViewModel

- מחזיק רק את `AppRepository`.
- מאזין ל-state דרך `AppStates` — קריאה בלבד. אירוע מהמסך → פונקציה ברפוזיטורי.
- לא מכיר תהליכים.

## AppRepository ו-Main

- `AppRepository` — הרפוזיטורי שה-ViewModel מחזיק. מקבל את `AppStateManager` מ-`Main`. ב-`init`
  בונה את הרפוזיטורים וטוען אותם מהדיסק (`load()`), ואחרי זה לא קורא לאף אחד מהם. ב-`close`
  סוגר אותם. חושף אותם ואת `AppStates`.
- `Main` — בונה את `AppStateManager` (הוא צריך את צד הכתיבה בשביל התהליכים), את `AppRepository`
  ואת התהליכים, ומפעיל אותם (`start`) לפני שהחלון נפתח.
  ביציאה: `stop` לתהליכים, ואחר כך `close` ל-`AppRepository`.

## עדיין לא לפי הכללים

הקוד בסידור. עד שזה נגמר — לא להעתיק מכאן דפוסים. כשהרשימה מתרוקנת, למחוק את הפרק.

- `HostRepository` — מריץ לולאות (`start`). יהפוך ל-`HostProcess`.
- `MicrophoneRepository` — מחזיק scope וקורא ל-`VoiceprintRepository`. עיבוד ההקלטה עובר ל-`RecordingProcess`,
  וההמרה לטקסט לרפוזיטורי משלה.
- `AgentRepository` — קורא ל-`MemoryRepository`. ה-context של הסוכן יורכב ב-`HostProcess`.
- `AppRepository` — מחזיק scope ומפעיל תהליכים. ההפעלה עוברת ל-`Main`.
- `README.md` — פרק הארכיטקטורה לא מעודכן.

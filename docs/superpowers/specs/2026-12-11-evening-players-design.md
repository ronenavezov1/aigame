# מסך "ערב" ומסך "שחקנים" — עיצוב

נכתב ב-2026-12-11. מאושר בשיחה.

## למה

- המשתמש רוצה למחוק שחקנים, ולהתחיל ערב חדש בלחיצה.
- את שני הפאנלים של היום ("⌨ פיתוח" ו-"⚙ הגדרות") הוא רוצה כשני מסכים לפי נושא: הערב והשחקנים. לכל אחד
  ViewModel משלו.
- טביעת הקול של שחקן תישמר בתוך השחקן ב-`players.json`, ולא בקובץ נפרד. ככה כל מה שידוע על שחקן נמצא
  במקום אחד, ומחיקת שחקן מוחקת גם את הקול שלו.

## מה

**👥 שחקנים** — במקום "⚙ הגדרות" (F2):
- רשימת כל השחקנים. ליד כל אחד: נמצא / הלך, איתחול טביעת קול, ו-🗑 למחיקה.
- מחיקה מבקשת אישור. היא מוחקת את השחקן ואת טביעת הקול שלו.

**🌙 ערב** — במקום "⌨ פיתוח" (F1):
- כל מה שבפאנל הפיתוח היום: להקליד למארח, "העֵר אותו", מי נוכח, ההתעוררות הבאה, טווח ההתעוררות והיומן.
- כפתור **"🌙 ערב חדש"**, עם אישור. ערב חדש:
  - **השחקנים נשארים,** עם מי שהם: שם, רקע, אופי, פנייה וטביעת קול.
  - **מתאפס:** משימות, יכולות וכמה פעמים נבחר בהגרלה. כולם מסומנים "לא הגיע".
  - **השעון מתחיל עכשיו:** אפס התעוררויות, והתעוררות הבאה מוגרלת מחדש. השיחה מתרוקנת.
  - **טווח ההתעוררות נשאר,** כי הוא הגדרה.

**האישור** נעשה בתוך המסך, בלי חלון קופץ. הכפתור מתחלף ל"בטוח? [כן] [לא]". *(החלטה שלי: עובד אותו דבר במחשב
ובמגע.)*

## לא בשינוי הזה

- **שינוי שם של שחקן**, והוספת שחקן מהמסך. שחקנים נוספים כמו היום, כשהם מציגים את עצמם למארח.
- **ביטול מחיקה.** האישור הוא ההגנה.

## מה הוחלט

### השמירה

- **`Player`** מקבל שדה `@SerialName("טביעת קול") val voiceprint: List<Float>? = null`. ‏`null` פירושו שעוד לא עשה איתחול.
- **מה יוצא:** `voices.json`, ‏`VoiceprintStore` ו-`VoiceprintStorage`. ב-`VoiceprintState` נשארים רק `enrolling` ו-`problem`,
  מה שקורה ברגע זה.
- **העברה חד-פעמית, ב-`MemoryStorage.load()`:** אם יש `voices.json`, כל טביעה נכנסת לשחקן עם אותו שם, `players.json`
  נשמר, ו-`voices.json` משנה את שמו ל-`voices.json.old`. טביעה של שם שאין לו שחקן לא עוברת, והיא נשארת רק בקובץ הישן.

### מי עושה מה

| מה | איפה |
|---|---|
| שמירת טביעת קול על שחקן | `MemoryRepository.setVoiceprint(name, vector)` |
| מחיקת שחקן | `MemoryRepository.deletePlayer(name)`. טביעת הקול נמחקת איתו, כי היא בתוכו |
| ערב חדש | `MemoryRepository.newEvening()` |
| חישוב טביעה מהקלטה | `VoiceprintRepository.enroll(wav)` מחזיר `Enrolled(name, vector)` או `null`, ומנקה את `enrolling` |
| החיבור בין השניים | `RecordingProcess`: מקבל `Enrolled` ומעביר ל-`memory.setVoiceprint`. רק תהליך מחבר רפוזיטורים |
| זיהוי מי מדבר | `VoiceprintRepository.identify`: הטביעות של מי שנוכח, מתוך `hostMemoryState` |

**ערב חדש והשעון המעורר:** `newEvening()` שם `nextWakeAt = null`. הלולאה של `WakeUpProcess` כבר מגרילה מועד חדש כשהמועד
משתנה ל-`null`, אז לא צריך לשנות אותה.

### שלושה ViewModels

כל אחד מחזיק רק את `AppRepository`, רץ ב-scope משלו על `Dispatchers.Default`, ויש לו `close()`. ‏`Main` ו-`MainActivity`
יוצרים את שלושתם וסוגרים אותם.

| ViewModel | מצב למסך | אירועים |
|---|---|---|
| `PartyViewModel` — הפרצוף | `PartyUi`: `hostName`, `face`, `subtitle`, `speech`, `notice`, `canTalk` | `PartyEvent`: `TalkPressed`, `TalkReleased`, `MicrophoneUnavailable`, `SpeechFinished` |
| `EveningViewModel` | `EveningUi`: `present`, `recent`, `nextWake`, `wakeMinMinutes`, `wakeMaxMinutes` | `EveningEvent`: `Typed`, `WakeNow`, `SetWakeRange`, `NewEvening` |
| `PlayersViewModel` | `PlayersUi`: `hostName`, `rows` (`name`, `present`, `enrolled`), `enrolling`, `recording`, `processing`, `problem` | `PlayersEvent`: `SetPresent`, `EnrollVoice`, `CancelEnrollment`, `DeletePlayer` |

- **הטיפוסים הישנים יוצאים:** `UiState` ו-`UiEvent` מתחלקים לשלושת הזוגות שבטבלה. כל זוג יושב בקובץ של ה-ViewModel שלו.
- **הפונקציות שמתרגמות states למסך** נשארות טהורות: `toPartyUi`, `toEveningUi`, `toPlayersUi`.

### המסכים, בשתי האפליקציות

- **`DevPanel.kt` נקרא `EveningPanel.kt`,** ו-`VoicePanel.kt` נקרא `PlayersPanel.kt`. העותקים במחשב ובטאבלט זהים.
- **הכפתורים למעלה:** "🌙 ערב" ו-"👥 שחקנים". F1 ו-F2 נשארים.
- **הטקסטים שמפנים לפאנל:** "אין זיהוי דיבור — אפשר להקליד בפאנל הפיתוח" הופך ל"…אפשר להקליד ב'ערב'". אותו שינוי ב-`NO_EARS`.

## בדיקה

- **בדיקות:** ‏`./gradlew test`.
  - **בשמירה:** טביעת קול בתוך `players.json`, וההעברה מ-`voices.json`.
  - **ב-`MemoryRepository`:** שמירת טביעה, מחיקה, ערב חדש.
  - **בשני ה-ViewModels החדשים:** מה הם מציגים, ושהאירועים מגיעים לרפוזיטורי.
- **במחשב, לפני ההרצה הראשונה:** גיבוי של `data/`, כי ההעברה משנה את `players.json`. אחרי ההרצה: 6 טביעות הקול נמצאות
  בתוך השחקנים, ו-`voices.json.old` קיים.
- **ביד, במחשב ובטאבלט:**
  - מחיקת שחקן;
  - ערב חדש (השחקנים וטביעות הקול נשארים);
  - איתחול קול ואחריו זיהוי.

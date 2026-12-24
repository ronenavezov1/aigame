# הגלאי האמיתי — sherpa-onnx, והפעלת `WakeWordProcess`

## למה

השלב הקודם (`2026-12-18-wake-word-process-design.md`) בנה ב-`shared` את כל ההתנהגות של "קוראים לו בשם", מאחורי
`WakeWordDetector`, עם `NoWakeWordDetector` בלבד, ובלי להפעיל את התהליך. השלב הזה: גלאי אמיתי בכל אפליקציה, קובצי
המודל, וההפעלה ב-`Main` וב-`MainActivity`. המשתמש ביקש לבצע את השלבים שנשארו ולהחליט לבד — כל ההחלטות כאן הן שלי,
ומבוססות על הניסויים (`.superpowers/research/experiments.md`: נתונים סינתטיים בלבד, לא מאומתים).

## ההחלטות

1. **מודל: GigaSpeech (אנגלית, BPE), שלב אחד, שורה אחת.**
   - המודל: `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01` — encoder / decoder / joiner ב-int8 (chunk 16),
     ו-`tokens.txt`. כ-5.25MB.
   - המילה: `▁ J IM M Y ▁C LO U D @ג'ימיקלוד` ("JIMMY CLOUD" — הפענוח השכיח של השם בניסויים).
   - ההגדרות: threshold ‏0.25, ‏score (boost) ‏2.25, ‏maxActivePaths ‏4, ‏numTrailingBlanks ‏1, ‏numThreads ‏1.
   - בניסויים: 78.0% בקטעים נקיים, 52.3% בזרם ארוך, כ-1 אזעקת שווא לשעה.
   - נשקלו ונדחו (לעכשיו):
     - zh-en עם 96 וריאנטים (85.6% / 55.7%, ‏2 לשעה) — פי 2 אזעקות שווא, מעבד כבד יותר (maxActivePaths ‏64),
       ודיווחים שהוא חלש במילים באנגלית.
     - שני שלבים (63.6% בזרם, 1 לשעה) — הכי טוב בזרם, אבל maxActivePaths ‏128 ו-135 בדיקות חוזרות בשעה; המעבד של
       הטאבלט לא נמדד מעולם. שווה לנסות אחרי מדידה על הטאבלט.
     - Gemini כשלב שני — עלות ושנייה-שתיים של המתנה.
   - הכל במקום אחד ב-`shared` (`speech/WakeWordModel.kt`) — כיול בחדר אמיתי משנה רק אותו.
2. **המילה עוברת ב-`createStream(line)`, וקובץ המילים ריק.** ‏sherpa דורש קובץ מילים; קובץ ריק עובד. טוקן לא מוכר
   בקובץ — האפליקציה כולה נופלת (קוד native). ב-`createStream` — חוזר stream עם `ptr == 0`, ואפשר לבדוק. בנוסף: לפני
   שבונים, בודקים ב-Kotlin שכל הטוקנים קיימים ב-`tokens.txt`, ואם לא — "אין גלאי" עם שורה ביומן.
3. **גלאי בכל אפליקציה, כמו טביעת הקול:** `SherpaWakeWordDetector` (מחשב, ה-builders של Java) ו-
   `AndroidWakeWordDetector` (טאבלט, ה-data classes של Kotlin עם `AssetManager`). כל אחד:
   - בונה `KeywordSpotter` ו-stream אחד שנשאר פתוח.
   - `hears(pcm)`: ‏PCM16 → float (‏/32768, פונקציה ב-`shared/audio`), `acceptWaveform(..., 16000)`, ואז כל עוד
     `isReady` — `decode` ו-`getResult`. מילה → `reset(stream)` ו-true.
   - `reset()` → `reset(stream)`. ‏`close()` → `release()` ל-stream ול-spotter.
   - `@Synchronized` על הכל (העוטף ב-`shared` כבר נועל, וזה לא מזיק). אין גלאי (קבצים חסרים, ספרייה לא נטענה) →
     `NoWakeWordDetector`, עם שורה ביומן — כמו `speakerRecognizer` היום.
4. **הקבצים:**
   - במחשב: הגדרה חדשה `WAKE_WORD_MODEL` — התיקייה של המודל, ברירת מחדל
     `models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01` (איפה שהוא כבר יושב). קובץ המילים
     הריק — קובץ זמני.
   - בטאבלט: משימת בנייה מעתיקה את ארבעת הקבצים מ-`models/` ל-assets, לתיקייה `kws/`, ויוצרת שם `keywords.txt` ריק.
     אין מודל ב-`models/` — נבנה בלי, עם אזהרה (כמו טביעת הקול). `BuildConfig.WAKE_WORD_MODEL = "kws"`. לפני שבונים
     — בודקים ב-`assets.list("kws")` שכל הקבצים שם (asset חסר מפיל את האפליקציה).
5. **ההפעלה:** `AiWiring` ו-`MainActivity` מעבירים את הגלאי ל-`ServiceWiring.build`. ‏`Main` ו-`MainActivity` מעבירים
   את `services.wakeWord` ל-`AppRepository` (היום הוא לא מועבר, ו-`AppRepository` נופל לברירת המחדל), ומפעילים את
   `WakeWordProcess` — אחרי `WakeUpProcess` ולפני `RoomProcess` — ועוצרים אותו ביציאה.
   - הוא שומע רק כשההקשבה לחדר באמת רצה: המתג פועל, ויש Claude ו-Gemini (`RoomProcess.record`).

## לא בשלב הזה

כיול בחדר אמיתי ועל הטאבלט (ספים, חלונות הד, ומדידת מעבד); מקור מיקרופון `VOICE_RECOGNITION` באנדרואיד; שדרוג
sherpa ל-2.0.x; שני שלבים; zh-en.

## בדיקות

- `shared`: ‏PCM16 → float; בדיקת הטוקנים מול `tokens.txt` (טוקן חסר — שגיאה עם השם שלו); ש-`WakeWordModel` שלם.
- `desktopApp`: בלי מודל (תיקייה לא קיימת) → `NoWakeWordDetector`, תמיד רץ. בדיקה חיה (`LIVE_WAKE_WORD_CHECK=1`, כמו
  `LiveVoiceprintCheck`), מקומית, בלי רשת: המודל נטען; קובצי הבדיקה של המודל — השם לא נשמע בהם; ועם מילה אחרת
  (`▁ L IGHT ▁UP` מ-`keywords.txt` של המודל) — היא כן נשמעת ב-`test_wavs/0.wav`, בקטעים של 50ms. ככה מוכח שכל המסלול
  עובד: ההמרה, ה-stream, והפענוח.
- `androidApp`: ‏`assembleDebug`, וב-APK יש `assets/kws/` עם חמשת הקבצים. אין התקנה על הטאבלט (צריך לשאול קודם).

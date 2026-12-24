# הגלאי האמיתי ב-sherpa — תוכנית עבודה

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** גלאי "ג'ימיקלוד" אמיתי (sherpa-onnx KWS, GigaSpeech) במחשב ובטאבלט, ו-`WakeWordProcess` מופעל ב-`Main` וב-`MainActivity`.

**Architecture:** מה שמשותף — ב-`shared`: ההגדרות והמילה (`speech/WakeWordModel`), ההמרה ל-float, ובדיקת הטוקנים. הקריאות ל-sherpa — בכל אפליקציה, כמו טביעת הקול. ההפעלה — שורות בודדות ב-`Main` / `MainActivity`.

**Tech Stack:** Kotlin, sherpa-onnx v1.13.8 (כבר בשתי האפליקציות: ‏`sherpa-onnx-jvm` + native linux-x64 במחשב, AAR בטאבלט), Gradle.

**Spec:** `docs/superpowers/specs/2026-12-19-sherpa-wake-word-design.md`. רקע מדויק (API, קבצים, חיווט): `.superpowers/research/kws-api.md`, ‏`models.md`, ‏`wiring.md`, ‏`experiments.md`.

## Global Constraints

- הכללים ב-`CLAUDE.md` מחייבים. ‏`shared` בלי sherpa ובלי קוד פלטפורמה. ‏`view/` לא משתנה (שני העותקים זהים).
- **אין קומיט** (המשתמש). לא לשנות מצב git. ‏`models/` פרטי ולא ב-git — לא לשנות, לא להזיז, לא למחוק בו כלום.
- אין הורדות ואין התקנה על הטאבלט.
- המילה: `▁ J IM M Y ▁C LO U D @ג'ימיקלוד`. ההגדרות: threshold ‏0.25, ‏score ‏2.25, ‏maxActivePaths ‏4, ‏numTrailingBlanks ‏1, ‏numThreads ‏1, ‏provider `cpu`, ‏debug false. קבצים: `encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx`, ‏`decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx`, ‏`joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx`, ‏`tokens.txt`.
- ברירת המחדל במחשב: `WAKE_WORD_MODEL=models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`.
- מלכודות native (מה-research): טוקן לא מוכר בקובץ המילים → האפליקציה נופלת; שורה שמתחילה ב-`#` → נופלת; `createStream` עם טוקן לא מוכר → `ptr == 0` (לבדוק!); asset חסר באנדרואיד → נופלת; קריאה אחרי `release()` → נופלת.
- פקודת הבדיקות: `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew :shared:test --rerun :desktopApp:test --rerun :androidApp:assembleDebug` (העוזר `runtests.sh` בתיקיית העבודה מדפיס מספרים).
- סגנון: הערות בעברית, שמות בדיקות באנגלית ב-backticks.

## Review Focus

1. **מודל חסר או ספרייה שלא נטענת** — האפליקציה עולה בלי גלאי, עם שורה ביומן, ולא נופלת (משימות 2, 4).
2. **מילה עם טוקן שלא קיים** — "אין גלאי", לא קריסת native (משימות 1, 2, 4).
3. **יציאה מהאפליקציה** — `WakeWordProcess` נעצר לפני `app.close()`, והגלאי נסגר פעם אחת (משימות 3, 4).
4. **הגלאי באמת שומע** — בקובץ הבדיקה של המודל, עם מילה שלו, בקטעים של 50ms (משימה 2, בדיקה חיה).
5. **APK** — חמשת הקבצים ב-`assets/kws/` (משימה 4).

---

### Task 1: מה שמשותף — ההגדרות, ההמרה, ובדיקת הטוקנים

**Files:**
- Create: `shared/src/main/kotlin/com/aigame/speech/WakeWordModel.kt`
- Modify: `shared/src/main/kotlin/com/aigame/audio/Pcm.kt`
- Test: `shared/src/test/kotlin/com/aigame/WakeWordModelTest.kt`, `PcmTest.kt`

**Interfaces:**
- Produces: `object WakeWordModel` — `ENCODER`, ‏`DECODER`, ‏`JOINER`, ‏`TOKENS` (שמות הקבצים), ‏`KEYWORD` (השורה), ‏`THRESHOLD = 0.25f`, ‏`SCORE = 2.25f`, ‏`MAX_ACTIVE_PATHS = 4`, ‏`TRAILING_BLANKS = 1`, ‏`THREADS = 1`, ‏`SAMPLE_RATE = 16_000`; ‏`val FILES = listOf(ENCODER, DECODER, JOINER, TOKENS)`. הערה בראש: למה המודל הזה (מהמסמך), ושהכיול בחדר אמיתי משנה רק כאן.
- Produces: `fun missingTokens(keyword: String, tokensTxt: String): List<String>` (ב-`WakeWordModel`) — הטוקנים שלפני ה-`@` (ושאינם `:x` / `#x`) שלא מופיעים כמילה ראשונה בשורה של `tokensTxt`.
- Produces: `fun pcm16ToFloats(pcm: ByteArray, n: Int = pcm.size): FloatArray` ב-`audio/Pcm.kt` — little-endian, ‏/32768.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `pcm16 becomes floats in -1 to 1`()        // [0x00,0x40] → 0.5f; [0x00,0x80] → -1f; odd last byte ignored
@Test fun `every token of the keyword is in the tokens file`()   // tokensTxt "▁ 20\nJ 299\n..." with all → empty
@Test fun `a missing token is named`()                // tokensTxt without "LO" → ["LO"]
@Test fun `boost, threshold and label are not tokens`()   // "A B :2.0 #0.3 @שם" with A,B present → empty
@Test fun `the model lists its four files`()          // FILES.size == 4, KEYWORD ends with "@ג'ימיקלוד"
```

- [ ] **Step 2: Run** `--tests 'com.aigame.WakeWordModelTest' --tests 'com.aigame.PcmTest'` — Expected: לא מתקמפל.
- [ ] **Step 3:** מממשים.
- [ ] **Step 4: Run** — Expected: PASS.

### Task 2: הגלאי במחשב

**Files:**
- Create: `desktopApp/src/main/kotlin/com/aigame/speech/SherpaWakeWordDetector.kt`
- Modify: `desktopApp/src/main/kotlin/com/aigame/AiWiring.kt`
- Test: Create `desktopApp/src/test/kotlin/com/aigame/WakeWordWiringTest.kt`, `desktopApp/src/test/kotlin/com/aigame/LiveWakeWordCheck.kt`

**Interfaces:**
- Consumes: משימה 1.
- Produces: `class SherpaWakeWordDetector(modelDir: Path, keyword: String = WakeWordModel.KEYWORD) : WakeWordDetector` — בנאי שזורק אם משהו חסר (קבצים, טוקנים, `ptr == 0`). קובץ מילים ריק — `Files.createTempFile` (נמחק ב-`close`). הקריאות — לפי `kws-api.md` (ה-builders של Java; ‏`setDebug(false)`). ‏`hears`: ‏`pcm16ToFloats`, ‏`acceptWaveform(samples, 16000)`, ולולאת `isReady/decode/getResult`; מילה → `reset(stream)`, ‏true. הכל `@Synchronized`, ודגל `closed`.
- Produces: ב-`AiWiring`: `fun wakeWordDetector(dir: Path): WakeWordDetector` — כמו `speakerRecognizer`: תיקייה לא קיימת או חסר קובץ → `NoWakeWordDetector` עם `log.warn`; ‏`UnsatisfiedLinkError` / `Exception` → `NoWakeWordDetector` עם `log.error`. ‏`build(...)` מעביר אותו ל-`ServiceWiring.build(..., wakeWord)`. ההגדרה: `Env.get("WAKE_WORD_MODEL", "<ברירת המחדל>")`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// WakeWordWiringTest — always runs, no native library needed
@Test fun `no model folder - no detector, and the app still starts`()   // wakeWordDetector(Path.of("no-such")) === NoWakeWordDetector
// LiveWakeWordCheck — only with LIVE_WAKE_WORD_CHECK=1 and the model in models/ (like LiveVoiceprintCheck)
@Test fun `the model loads, and his name is not heard in the model's own test sentences`()
    // SherpaWakeWordDetector(dir): feed test_wavs/0.wav and 1.wav in 50 ms pieces (1600 bytes of PCM) → never true
@Test fun `the whole path really hears - a keyword the model knows, in its own test sentence`()
    // SherpaWakeWordDetector(dir, keyword = "▁ L IGHT ▁UP @LIGHT_UP"): feed test_wavs/0.wav ("... LIGHT UP ...") in 50 ms pieces → true at least once
@Test fun `a keyword with a token the model does not have - not built, no crash`()
    // SherpaWakeWordDetector(dir, keyword = "▁ QQQ @X") throws (no native abort)
```

- [ ] **Step 2: Run** `:desktopApp:test --rerun` — Expected: לא מתקמפל. ואז `LIVE_WAKE_WORD_CHECK=1` — אותו דבר.
- [ ] **Step 3:** מממשים. קריאת ה-WAV: ‏`audio/` ב-shared כבר יודע לקרוא PCM מ-WAV (`pcmSamples`) — או לדלג על כותרת של 44 בתים אם זה פשוט יותר; לבדוק את פורמט הקבצים (16kHz מונו).
- [ ] **Step 4: Run** `:desktopApp:test --rerun` (רגיל) ואז `LIVE_WAKE_WORD_CHECK=1 ... :desktopApp:test --rerun --tests 'com.aigame.LiveWakeWordCheck'` — Expected: הכל עובר. אם הבדיקה החיה של `LIGHT UP` לא שומעת — לחקור (סדר בתים, קצב, `isReady`), לא לוותר עליה.

### Task 3: ההפעלה במחשב

**Files:**
- Modify: `desktopApp/src/main/kotlin/com/aigame/Main.kt`

**Interfaces:**
- Consumes: משימה 2; ‏`WakeWordProcess(scope, states, host, microphone, wakeWord)` (shared).
- Changes: `AppRepository(...)` מקבל את `services.wakeWord` (פרמטר אחרון). ‏`WakeWordProcess(processScope, stateManager, app.host, app.microphone, app.wakeWord)` — נבנה ומופעל אחרי `WakeUpProcess` ולפני `RoomProcess`, ונעצר ביציאה יחד עם השאר (לפני `app.close()`). שורה ביומן בעלייה: יש גלאי / אין גלאי.

- [ ] **Step 1:** מממשים (אין בדיקה אוטומטית ל-`Main`; מוסיפים ל-`WakeWordWiringTest` בדיקה ש-`AiWiring.build` עם `WAKE_WORD_MODEL` לא קיים מחזיר `services.wakeWord === NoWakeWordDetector`, אם `AiWiring.build` ניתן לקריאה בבדיקה בלי מפתחות — אחרת מדלגים ורושמים).
- [ ] **Step 2: Run** `:desktopApp:test --rerun` ו-`:desktopApp:compileKotlin` — Expected: עובר.

### Task 4: הגלאי וההפעלה בטאבלט

**Files:**
- Create: `androidApp/src/main/kotlin/com/aigame/speech/AndroidWakeWordDetector.kt`
- Modify: `androidApp/build.gradle.kts`, `androidApp/src/main/kotlin/com/aigame/android/MainActivity.kt` (הנתיב המדויק — ב-`wiring.md`)

**Interfaces:**
- Consumes: משימה 1.
- Produces: `class AndroidWakeWordDetector(assets: AssetManager, dir: String, keyword: String = WakeWordModel.KEYWORD) : WakeWordDetector` — ה-data classes של Kotlin עם `assetManager = assets`, נתיבים יחסיים ל-assets (`"$dir/…"`), ‏`keywordsFile = "$dir/keywords.txt"` (ריק). אותה התנהגות כמו במחשב (`ptr`, ‏`@Synchronized`, ‏`closed`). בדיקת הטוקנים: `assets.open("$dir/tokens.txt")`.
- Produces: ב-`build.gradle.kts`: ‏`buildConfigField("String", "WAKE_WORD_MODEL", "\"kws\"")`; משימת העתקה (כמו `CopyVoiceprintModel`, או הכללה שלה) שמעתיקה את ארבעת הקבצים מ-`models/dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01/` ל-`assets/kws/`, ויוצרת `keywords.txt` ריק; בלי המודל — אזהרה ובנייה בלי. רשומה ב-`onVariants` כמו הקיימת.
- Changes: ב-`MainActivity`: ‏`wakeWordDetector()` — `assets.list(BuildConfig.WAKE_WORD_MODEL)` מכיל את חמשת הקבצים, אחרת `NoWakeWordDetector`; ‏try/catch כמו `speakerRecognizer()`. מועבר ל-`ServiceWiring.build`; ‏`services.wakeWord` ל-`AppRepository`; ‏`WakeWordProcess` מופעל אחרי `WakeUpProcess` ולפני `RoomProcess`, ונעצר ב-`onDestroy` לפני `app.close()`.

- [ ] **Step 1:** מממשים.
- [ ] **Step 2: Run** `:androidApp:assembleDebug` ואז `unzip -l androidApp/build/outputs/apk/debug/*.apk | grep assets/kws/` — Expected: הבנייה עוברת, וחמשת הקבצים ב-APK.
- [ ] **Step 3: Run** את פקודת הבדיקות המלאה — Expected: הכל עובר.

### Task 5: תיעוד

**Files:**
- Modify: `CLAUDE.md` (שורת `process/` — `WakeWordProcess` מופעל; שורת `speech/` — הגלאי באפליקציות), `README.md` (הקטעים ש-`wiring.md` מונה: מה אמיתי ומה לא, ההגדרות — `WAKE_WORD_MODEL`, המודלים ב-`models/`), `docs/superpowers/specs/2026-12-18-wake-word-process-design.md` (סעיף "בשלב הזה" — הערה שהשלב הבא בוצע, עם הפניה למסמך החדש), והערות בראש הקבצים החדשים.

- [ ] **Step 1:** מעדכנים — רק משפטים נכונים לקוד כמו שהוא.
- [ ] **Step 2: Run** את פקודת הבדיקות המלאה — Expected: הכל עובר.

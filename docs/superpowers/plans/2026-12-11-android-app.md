# אפליקציית האנדרואיד — תוכנית

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** המשחק המלא רץ על הטאבלט (CHCNAV LT800, אנדרואיד 12): דיבור, קול, טביעת קול, התעוררות, ופאנלים במגע. המחשב ממשיך לעבוד כמו היום.

**Architecture:** מודול חדש, `androidApp`, פותח את אותו `PartyScreen`. ב-`shared/androidMain` יושבים המיקרופון, הרמקול וזיהוי הדובר לאנדרואיד. את השירותים בונה `ServiceWiring` (ב-`services`) פעם אחת לשתי האפליקציות, מתוך מפת הגדרות: במחשב היא מגיעה מה-`.env`, ובאנדרואיד מה-`BuildConfig`, שנבנה מה-`.env`. `GeminiApi` עובר ל-OkHttp.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.12.1, AGP 9.2.1 (`com.android.application` + `com.android.kotlin.multiplatform.library`), OkHttp 4.12.0 (הגרסה ש-anthropic-java כבר מביא), sherpa-onnx 1.13.8 (AAR: `com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8`).

**Spec:** `docs/superpowers/specs/2026-12-11-android-app-design.md`

## Global Constraints

- **אנדרואיד:** `minSdk 30`, `compileSdk 37` (ב-`shared` וב-`androidApp`), `targetSdk 37`, ABI `arm64-v8a` בלבד.
- **מפתחות:**
  - נכנסים רק ל-`BuildConfig`, שנוצר בתיקייה `build/` מה-`.env` שבשורש.
  - לא נכתבים לשום קובץ ב-git, ולא מודפסים ללוג.
  - בסוף כל משימה: `git grep -nE "sk-ant|AIza"` לא מחזיר כלום.
- **לפני שמתקינים משהו על הטאבלט, או מוחקים ממנו, שואלים את המשתמש.**
- **בלי שכפול:** את ההגדרות לשירותים בונים רק ב-`ServiceWiring`.
- **בניית `Llms`:** רק `claude`. לא בונים את `GoogleLlmClient` ולא את `LocalLlmClient` (`LocalLlmClient` משתמש ב-`java.net.http`).
- **המחשב:** אותם טקסטים, קבצים ולוגים, חוץ מההודעה על זיהוי הדיבור (משימה 4).
- **הרצת הבדיקות:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`. נקודת המוצא: 101 עוברות.
- **Context7:** בודקים בו את ה-API של OkHttp, של AGP (assets ו-`BuildConfig`) ושל activity-compose, לפני שכותבים קוד שמשתמש בהם.
- **קצב:** משימה אחת בכל פעם, ואחריה מסבירים ומחכים לאישור, כמו בתוכניות הקודמות.

## Review Focus

1. **המשתמש לוחץ לדבר לפני שאישר הרשאת מיקרופון, או שסירב.** `start()` מחזיר `false`, ועל המסך כתוב "אין מיקרופון". אחרי שההרשאה ניתנת, הלחיצה הבאה עובדת בלי להפעיל מחדש, כי `start()` בודק את ההרשאה בכל פעם. הבדיקה: משימה 7, צעד 2.
2. **שינוי הגדרות באמצע ערב** (מקלדת, מצב לילה) בונה את ה-Activity מחדש. אז השיחה מתאפסת, ויש תהליכים כפולים. ההגנה: `configChanges`. הבדיקה: משימה 7, צעד 2, להחליף מצב לילה באמצע.
3. **מפתחות נכנסים ל-git.** הבדיקה: `git grep` בסוף כל משימה, ו-`git check-ignore` על הקבצים שנוצרים.
4. **מודל טביעת הקול לא הגיע לאפליקציה,** ואז זיהוי הדובר לא עובד ואין שום סיבה נראית. ההגנה: ה-build מדפיס אם המודל הועתק, ועל המסך כתוב "אין מודל טביעת קול". הבדיקה: משימה 6, צעד 4.
5. **ה-Wi-Fi נופל באמצע.** `GeminiApi` זורק חריגה (ולא נתקע), והמארח ממשיך בכתובית. הבדיקה: משימה 2, `a dead server - an exception, not a hang`.

---

### Task 1: נקודת התחלה נקייה

- [ ] **Step 1: שני הקבצים ש-Android Studio שינה:** מחזירים את `settings.gradle.kts` (`git checkout -- settings.gradle.kts`) ומוחקים את `gradle/gradle-daemon-jvm.properties`. ההחלטה מהעיצוב.
- [ ] **Step 2: לשאול את המשתמש** אם לשמור ב-commit את התיעוד של משימה 4 הקודמת (`CLAUDE.md`, `README.md`) ואת שני מסמכי העיצוב של האנדרואיד. אחרי אישור:

```bash
git add CLAUDE.md README.md docs && git commit -m "Document the multiplatform layout; add the Android app design and plan"
git checkout -b feature/android
```

- [ ] **Step 3:** `JAVA_HOME=$HOME/.jdks/openjdk-26.0.1 ./gradlew test`. מצפים ל-101 עוברות.

---

### Task 2: `GeminiApi` על OkHttp

**Files:**
- Modify: `services/src/main/kotlin/com/aigame/speech/GeminiApi.kt`, `services/build.gradle.kts` (`implementation("com.squareup.okhttp3:okhttp:4.12.0")`)
- Create: `services/src/test/kotlin/com/aigame/GeminiApiTest.kt` (שרת מזויף עם `com.sun.net.httpserver.HttpServer`, בתוך הקובץ)

**Interfaces:**
- Produces:
  ```kotlin
  class GeminiApi(private val apiKey: String, private val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta/models") {
      suspend fun generate(model: String, body: JsonObject): JsonObject   // POST $baseUrl/$model:generateContent, x-goog-api-key
  }
  // חיבור: 5 שניות. בקשה: 60 שניות. ביטול הקורוטינה מבטל את הקריאה. סטטוס שאינו 2xx: GeminiException(status, ההודעה מ-error.message)
  ```

- [ ] **Step 1: לכתוב בדיקות נכשלות**

```kotlin
@Test fun `sends the model path and the key header`()   // השרת עונה {"candidates":[]}. הנתיב "/v1beta/models/m:generateContent", הכותרת x-goog-api-key == "k", והתשובה חוזרת כ-JsonObject
@Test fun `an error status becomes GeminiException with the server's message`()   // 429 {"error":{"message":"quota"}} → status 429, ו-"quota" בהודעה
@Test fun `cancelling the coroutine cancels the request`()   // השרת לא עונה. מבטלים, וה-job נגמר תוך 2 שניות של זמן אמיתי
@Test fun `a dead server - an exception, not a hang`()   // baseUrl לפורט סגור → נזרקת חריגה תוך 6 שניות
```

- [ ] **Step 2:** להריץ `./gradlew :services:test --tests '*GeminiApiTest*'`. מצפים לשגיאת קומפילציה, כי ל-`GeminiApi` עוד אין `baseUrl`.
- [ ] **Step 3: לכתוב את `GeminiApi` מעל OkHttp.** הקריאה היא `enqueue` בתוך `suspendCancellableCoroutine`, ובביטול נקרא `call.cancel()`.
- [ ] **Step 4:** `./gradlew test`. מצפים ל-105 עוברות.
- [ ] **Step 5:** commit: `Move GeminiApi to OkHttp so it runs on Android too`

---

### Task 3: `ServiceWiring`, בנייה אחת לשתי האפליקציות

**Files:**
- Create: `services/src/main/kotlin/com/aigame/ServiceWiring.kt`
- Modify: `desktopApp/src/main/kotlin/com/aigame/AiWiring.kt`. נשארים בו רק ההגדרות מ-`Env`, התיקייה מ-`PARTY_DATA_DIR`, ו-sherpa של Linux. הוא קורא ל-`ServiceWiring`.
- Modify: `desktopApp/src/main/kotlin/com/aigame/Main.kt`, `desktopApp/src/test/kotlin/com/aigame/LiveHostCheck.kt` (`AiWiring.buildLlms` הופך ל-`ServiceWiring.buildLlms { Env.get(it) }`)
- Create: `services/src/test/kotlin/com/aigame/ServiceWiringTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  class AppServices(val brain: Brain, val stt: SpeechToText, val tts: TextToSpeech, val recognizer: SpeakerRecognizer,
                    val memoryStore: MemoryStore, val voiceprintStore: VoiceprintStore, val files: DataFiles,
                    val hostName: String, val wakeSchedule: WakeSchedule)
  object ServiceWiring {
      fun build(settings: (String) -> String?, dataDir: Path, recognizer: SpeakerRecognizer): AppServices
      fun buildLlms(settings: (String) -> String?): Llms          // claude בלבד (ANTHROPIC_API_KEY, WORKSPACE_ID, FALLBACKS, PARTY_RETRY)
      fun wakeSchedule(settings: (String) -> String?): WakeSchedule   // WAKE_MIN_MINUTES (5), WAKE_MAX_MINUTES (10, לא פחות מהמינימום)
  }
  ```
- `DesktopServices` נמחק. `AiWiring.wakeSchedule` עובר ל-`ServiceWiring`. `Main` משתמש ב-`services.wakeSchedule`.

- [ ] **Step 1: לכתוב בדיקות נכשלות**

```kotlin
@Test fun `no keys - no brain, no ears, no voice`()   // build({ null }, temp, NoSpeakerRecognizer): brain.isConfigured false, stt.isConfigured false, tts === NoTextToSpeech
@Test fun `an Anthropic key - Claude only, never Gemini or the local model`()   // גם כש-GOOGLE_API_KEY קיים: claude != null, gemini == null, local == null
@Test fun `wake schedule - 5 to 10 minutes by default, max never below min`()   // ({null}) → (5, 10) דקות. MIN=7, MAX=3 → (7, 7)
@Test fun `the host's name comes from the examples`()   // build(...).hostName == "ג'ימיקלוד"
```

- [ ] **Step 2:** `./gradlew :services:test --tests '*ServiceWiringTest*'`. מצפים לשגיאת קומפילציה.
- [ ] **Step 3: לכתוב את `ServiceWiring`,** להעביר אליו את הגוף של `AiWiring.build`, ולעדכן את `Main`.
- [ ] **Step 4:** `./gradlew test`. מצפים ל-109 עוברות. בנוסף, הרצה קצרה של `:desktopApp:run`, ובלוג מופיע "נטענו … הגדרות מ-.env".
- [ ] **Step 5:** commit: `Build the services once for both apps (ServiceWiring)`

---

### Task 4: המסך המשותף במגע, ו-`compileSdk 37`

**Files:**
- Modify: `shared/src/commonMain/kotlin/com/aigame/view/PartyScreen.kt`: כפתור "⌨ פיתוח" ליד "⚙ הגדרות", שפותח וסוגר את `DevPanel`. F1 נשאר.
- Modify: `shared/src/commonMain/kotlin/com/aigame/viewmodel/PartyViewModel.kt`: ההודעה "אין זיהוי דיבור — F1 כדי להקליד" הופכת ל"אין זיהוי דיבור — אפשר להקליד בפאנל הפיתוח".
- Modify: `shared/src/commonMain/kotlin/com/aigame/process/HostProcess.kt`: ב-`NO_EARS`, "F1 כדי להקליד" הופך ל"אפשר להקליד בפאנל הפיתוח".
- Modify: `shared/build.gradle.kts`: `compileSdk = 37`.
- Test: `shared/src/desktopTest/kotlin/com/aigame/PartyViewModelTest.kt`

- [ ] **Step 1: בדיקה נכשלת:** `without speech recognition - the notice points to the dev panel, not a key`. ההודעה מכילה "פאנל הפיתוח" ולא מכילה "F1".
- [ ] **Step 2:** להריץ ולראות שהיא נכשלת.
- [ ] **Step 3: הכפתור, שני הטקסטים, ו-`compileSdk`.**
- [ ] **Step 4:** `./gradlew test :shared:compileAndroidMain`. מצפים ל-110 עוברות, והקומפילציה לאנדרואיד עוברת.
- [ ] **Step 5:** commit: `Touch access to the dev panel; no F1 in on-screen texts`

---

### Task 5: מיקרופון, רמקול וזיהוי דובר לאנדרואיד

**Files:**
- Create: `shared/src/androidMain/kotlin/com/aigame/view/devices/AndroidMicrophone.kt`, `AndroidSpeaker.kt`
- Create: `shared/src/androidMain/kotlin/com/aigame/speech/AndroidSpeakerRecognizer.kt`
- Modify: `shared/src/commonMain/kotlin/com/aigame/view/devices/Microphone.kt`: `const val MIN_RECORDING_BYTES = 9600`. `JavaSoundMicrophone` עובר להשתמש בו.
- Modify: `shared/build.gradle.kts`: ב-`androidMain`, `implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8")`.

**Interfaces:**
- Consumes: `wavOf`, `pcmSamples`, `pcmLevel` (`audio/`), `Log`
- Produces:
  ```kotlin
  class AndroidMicrophone(context: Context) : Microphone   // start: בודק RECORD_AUDIO (context.checkSelfPermission). אין הרשאה או אין מיקרופון → false.
                                                          // AudioRecord MIC, ‏16kHz, מונו, PCM_16BIT. stop: wavOf(pcm, 16000), או null אם קצר מ-MIN_RECORDING_BYTES
  class AndroidSpeaker : Speaker                          // AudioTrack בקידוד ENCODING_PCM_FLOAT, מ-pcmSamples. עוצמה בערך 20 פעם בשנייה. ביטול עוצר מיד
  class AndroidSpeakerRecognizer(assets: AssetManager, modelAsset: String) : SpeakerRecognizer
  // SpeakerEmbeddingExtractor(assets, SpeakerEmbeddingExtractorConfig(model = modelAsset, numThreads = 2, debug = false, provider = "cpu")).
  // אותה זרימה כמו SherpaSpeakerRecognizer: createStream → acceptWaveform → inputFinished → compute, ו-@Synchronized
  ```

- [ ] **Step 1: לכתוב את שלושת הקבצים** ואת הקבוע המשותף. החלקים שאפשר לבדוק בלי מכשיר (WAV, עוצמה, אורך מינימלי) כבר מכוסים בבדיקות של `audio/`.
- [ ] **Step 2:** `./gradlew test :shared:compileAndroidMain`. מצפים ל-110 עוברות, והקומפילציה עוברת.
- [ ] **Step 3:** commit: `Android microphone, speaker and voiceprint`

---

### Task 6: `androidApp`

**Files:**
- Modify: `settings.gradle.kts` (`include(":androidApp")`), `build.gradle.kts` (`id("com.android.application") version "9.2.1" apply false`)
- Create: `androidApp/build.gradle.kts`, `androidApp/src/main/AndroidManifest.xml`, `androidApp/src/main/kotlin/com/aigame/android/MainActivity.kt`, `AndroidSettings.kt`

**Interfaces:**
- Consumes: `ServiceWiring.build` (משימה 3), `AndroidMicrophone`, `AndroidSpeaker`, `AndroidSpeakerRecognizer` (משימה 5)
- **`androidApp/build.gradle.kts`:**
  - `applicationId = "com.aigame"`, `minSdk 30`, `compileSdk 37`, `targetSdk 37`.
  - `abiFilters += "arm64-v8a"`.
  - `buildFeatures { compose = true; buildConfig = true }`.
  - `BuildConfig`: שבעה שדות מה-`.env` שבשורש (`rootProject.file(".env")`): `ANTHROPIC_API_KEY`, `ANTHROPIC_WORKSPACE_ID`, `ANTHROPIC_FALLBACKS`, `GOOGLE_API_KEY`, `GOOGLE_STT_MODEL`, `WAKE_MIN_MINUTES`, `WAKE_MAX_MINUTES`. ערך חסר הופך למחרוזת ריקה. מרכאות ו-`\` מוברחים.
  - Assets: משימה מעתיקה את `models/wespeaker_en_voxceleb_resnet34_LM.onnx` לתיקייה שנוצרת ב-`build/`, אם הקובץ קיים, ומדפיסה אם הועתק. איך מחברים את התיקייה ל-assets ב-AGP 9: לפי Context7.
  - `configurations.all { exclude(group = "com.google.genai") }`.
  - `packaging.resources.excludes`: `META-INF/INDEX.LIST`, `META-INF/DEPENDENCIES`, `META-INF/LICENSE*`, `META-INF/NOTICE*`, `META-INF/*.md`, `mozilla/public-suffix-list.txt`.
  - תלויות: `project(":shared")`, `project(":services")`, ו-`androidx.activity:activity-compose`, בגרסה לפי Context7.
- **ה-Manifest:**
  - `INTERNET`, `RECORD_AUDIO`.
  - activity אחת: `screenOrientation="landscape"`, ה-`configChanges` מהעיצוב, `exported`, ו-launcher.
  - `android:label="ג'ימיקלוד"`.
- **`AndroidSettings`:** `fun settings(): (String) -> String?` מתוך `BuildConfig`. מחרוזת ריקה הופכת ל-`null`.
- **`MainActivity`:**
  - **`onCreate`:**
    1. `FLAG_KEEP_SCREEN_ON`, ו-immersive (`window.insetsController.hide(systemBars)`).
    2. בקשת `RECORD_AUDIO`, עם `ActivityResultContracts.RequestPermission`.
    3. בניית השירותים: `recognizer` הוא `AndroidSpeakerRecognizer` אם המודל נמצא ב-`assets.list("")`, ואחרת `NoSpeakerRecognizer`. `ServiceWiring.build(settings, filesDir.toPath(), recognizer)`.
    4. `AppRepository(...)`.
    5. התהליכים, לפי הסדר: Host, Recording, WakeUp. מפעילים אותם, ורק אחר כך `setContent { PartyScreen(viewModel { PartyViewModel(app) }, AndroidMicrophone(this), AndroidSpeaker(), onToggleFullscreen = {}) }`.
  - **`onDestroy`:** עוצרים את התהליכים בסדר הפוך, ואחר כך `app.close()`.

- [ ] **Step 1: לכתוב את הקבצים.**
- [ ] **Step 2:** `./gradlew test :androidApp:assembleDebug`. מצפים ל-110 עוברות ולבנייה מוצלחת.
- [ ] **Step 3: לרשום ביומן את גודל ה-APK.** בניסוי הוא היה 197MB, ומצפים לירידה משמעותית.
- [ ] **Step 4: Review Focus 3 ו-4:**
  - בלוג הבנייה מופיעה השורה "המודל הועתק".
  - `git grep -nE "sk-ant|AIza"` לא מחזיר כלום.
  - `git check-ignore androidApp/build` מראה שהתיקייה מוחרגת.
- [ ] **Step 5:** commit: `Add the Android app`

---

### Task 7: על הטאבלט, תיעוד וניקוי

- [ ] **Step 1: לשאול את המשתמש, ואחרי אישור להתקין:** `./gradlew :androidApp:installDebug`, ואז `adb shell am start -n com.aigame/com.aigame.android.MainActivity`.
- [ ] **Step 2: הרצה יחד עם המשתמש.** בודקים:
  1. בקשת ההרשאה. לחיצה לפני האישור מציגה "אין מיקרופון", ואחרי האישור הלחיצה עובדת.
  2. לדבר בלחיצה ארוכה: הוא עונה בקול.
  3. להקליד בפאנל הפיתוח (הכפתור החדש).
  4. איתחול של טביעת קול ב"⚙ הגדרות", ואחריו זיהוי.
  5. אחרי דקה של שקט הוא קם לבד.
  6. המסך לא נכבה.
  7. מחליפים מצב לילה באמצע, והשיחה נשארת.
  8. סוגרים ופותחים: השחקנים נשמרו.
  
  במקביל קוראים את `adb logcat` ובודקים שאין `AndroidRuntime` ושאין `FATAL`.
- [ ] **Step 3: תיעוד.**
  - `CLAUDE.md`: הכלל "רק האפליקציות מרכיבות, והבנייה ב-`ServiceWiring`", ו-`androidApp` בטבלת המודולים.
  - `README.md`: פרק "אנדרואיד": התקנה עם `installDebug`, Android Studio, `.env` בזמן הבנייה, ו-`models/`.
- [ ] **Step 4: לשאול את המשתמש, ואחרי אישור לנקות:**
  - `git worktree remove ../aigame-spike`.
  - `git branch -D spike/android`.
  - `adb uninstall com.aigame.spike`.
- [ ] **Step 5: הרצה קצרה של המשחק במחשב** (`:desktopApp:run`), כדי לוודא שהמחשב עדיין עובד.
- [ ] **Step 6:** commit: `Document the Android app`

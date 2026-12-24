// ============================================================
//  המשחק בטאבלט: אותו PartyScreen, אותם שירותים (ServiceWiring).
//
//  ההגדרות — מה-.env שבשורש, בזמן הבנייה, אל BuildConfig. BuildConfig
//  נוצר בתיקיית build/, שלא נכנסת ל-git. אין .env — האפליקציה נבנית
//  ועולה "בלי מוח", כמו המחשב בלי מפתח.
//
//  טביעת הקול — המודל מ-models/ (לא ב-git) מועתק ל-assets בזמן הבנייה.
//  אין מודל — האפליקציה נבנית בלעדיו, וכל מי שמדבר הוא user.
//
//  הגלאי של השם — אותו דבר: ארבעת הקבצים של המודל מ-models/ אל assets/kws/,
//  ולידם keywords.txt ריק. אין מודל, או שקובץ בגודל לא נכון (קטוע) — נבנית
//  בלעדיו, ואף אחד לא מקשיב לשם.
// ============================================================

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

/** ההגדרות שהאפליקציה קוראת. כל אחת נהיית שדה ב-BuildConfig (חסרה — מחרוזת ריקה). */
val settingKeys = listOf(
    "ANTHROPIC_API_KEY", "ANTHROPIC_WORKSPACE_ID", "ANTHROPIC_FALLBACKS",
    "GOOGLE_API_KEY", "GOOGLE_STT_MODEL",
    "LOCAL_LLM_URL", "LOCAL_LLM_MODEL",
)

/** אותו פירוק כמו Env במחשב: KEY=value, בלי הערות, בלי מרכאות מסביב. */
val dotEnv: Map<String, String> = rootProject.file(".env").takeIf { it.exists() }?.readLines().orEmpty()
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
    .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim().trim('"', '\'') }

/** מחרוזת Java: \ ומרכאות מוברחים. */
fun javaString(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val voiceprintModel = "wespeaker_en_voxceleb_resnet34_LM.onnx"

/**
 * המודל של השם: התיקייה ב-models/ (כמו AiWiring במחשב), הקבצים והגודל המדויק של כל אחד בבתים (כמו
 * WakeWordModel ב-shared), קובץ המילים (כמו AndroidWakeWordDetector), והתיקייה ב-assets. הסקריפט לא יכול
 * לקרוא את הקוד — WakeWordBuildScriptTest (ב-desktopApp) בודק שהם שווים.
 */
val wakeWordModel = "dl-gigaspeech/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01"
val wakeWordFiles = mapOf(
    "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx" to 4_807_159L,
    "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx" to 277_985L,
    "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx" to 163_380L,
    "tokens.txt" to 5_006L,
)
val wakeWordKeywords = "keywords.txt"
val wakeWordAssets = "kws"

android {
    namespace = "com.aigame.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.aigame"
        minSdk = 30 // אנדרואיד 11
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        // הטאבלט (CHCNAV LT800) — arm64. בלי שאר המעבדים: sherpa מגיעה עם ארבעה.
        ndk { abiFilters += "arm64-v8a" }

        settingKeys.forEach { key -> buildConfigField("String", key, javaString(dotEnv[key].orEmpty())) }
        buildConfigField("String", "VOICEPRINT_MODEL", javaString(voiceprintModel))
        buildConfigField("String", "WAKE_WORD_MODEL", javaString(wakeWordAssets))
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // קבצי מידע כפולים מכמה ספריות — לא נחוצים באפליקציה.
        resources.excludes += setOf(
            "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.md",
            "mozilla/public-suffix-list.txt",
        )
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

logger.lifecycle("androidApp: {} מתוך {} ההגדרות נמצאו ב-.env", settingKeys.count { !dotEnv[it].isNullOrBlank() }, settingKeys.size)

/** מעתיק את מודל טביעת הקול לתיקייה ש-AGP מוסיף ל-assets. */
abstract class CopyVoiceprintModel : DefaultTask() {
    @get:InputFiles
    abstract val model: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val source = model.files.singleOrNull { it.exists() }
        if (source == null) {
            logger.warn("אין מודל טביעת קול ב-models/ — האפליקציה נבנית בלי טביעת קול")
            return
        }
        source.copyTo(out.resolve(source.name))
        logger.lifecycle("המודל הועתק: {} ({} MB)", source.name, source.length() / 1_000_000)
    }
}

val copyVoiceprintModel = tasks.register<CopyVoiceprintModel>("copyVoiceprintModel") {
    model.from(rootProject.file("models/$voiceprintModel"))
}

/**
 * מעתיק את המודל של השם לתת-תיקייה ב-assets, ויוצר שם קובץ מילים ריק: sherpa דורש קובץ מילים,
 * והמילה עצמה עוברת בקוד (AndroidWakeWordDetector). הכל או כלום — חסר קובץ אחד, או שהגודל של אחד
 * לא כמו ב-sizes (קטוע: הורדה או פתיחה שנקטעו), לא מעתיקים כלום. קובץ קטוע ב-APK היה מפיל את
 * האפליקציה בכל הפעלה (ONNX Runtime, בקוד native), וה-APK לא משתנה אחרי הבנייה — לכן נבדק כאן.
 */
abstract class CopyWakeWordModel : DefaultTask() {
    @get:InputFiles
    abstract val model: ConfigurableFileCollection

    /** הגודל המדויק של כל קובץ, בבתים, לפי השם שלו. */
    @get:Input
    abstract val sizes: MapProperty<String, Long>

    @get:Input
    abstract val keywords: Property<String>

    @get:Input
    abstract val folder: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val missing = model.files.filterNot { it.isFile }
        if (missing.isNotEmpty()) {
            logger.warn("אין מודל של השם ב-models/ (חסרים: {}) — האפליקציה נבנית בלי, ולא מקשיבים לשם", missing.joinToString { it.name })
            return
        }
        val wrongSize = model.files.filter { it.length() != sizes.get()[it.name] }
        if (wrongSize.isNotEmpty()) {
            logger.warn(
                "קבצים בגודל לא נכון במודל של השם ב-models/ (קטועים, או מודל אחר): {} — האפליקציה נבנית בלי, ולא מקשיבים לשם",
                wrongSize.joinToString { "${it.name} — ${it.length()} בתים, צריך ${sizes.get()[it.name]}" },
            )
            return
        }
        val dir = out.resolve(folder.get())
        model.files.forEach { it.copyTo(dir.resolve(it.name)) }
        dir.resolve(keywords.get()).writeText("")
        logger.lifecycle("המודל של השם הועתק ל-assets/{}: {} קבצים ({} MB)", folder.get(), model.files.size, model.files.sumOf { it.length() } / 1_000_000)
    }
}

val copyWakeWordModel = tasks.register<CopyWakeWordModel>("copyWakeWordModel") {
    model.from(wakeWordFiles.keys.map { rootProject.file("models/$wakeWordModel/$it") })
    sizes.set(wakeWordFiles)
    keywords.set(wakeWordKeywords)
    folder.set(wakeWordAssets)
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyVoiceprintModel, CopyVoiceprintModel::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(copyWakeWordModel, CopyWakeWordModel::outputDir)
    }
}

// google-genai מגיע עם llm-agent, אבל האפליקציה לא בונה את GoogleLlmClient (ServiceWiring: Claude והמודל הביתי).
configurations.all { exclude(group = "com.google.genai") }

dependencies {
    implementation(project(":shared"))
    implementation("androidx.activity:activity-compose:1.12.4")
    // המסך: Jetpack Compose — אותן גרסאות שרצו על הטאבלט דרך Compose Multiplatform 1.12.1.
    implementation("androidx.compose.runtime:runtime:1.12.1")
    implementation("androidx.compose.foundation:foundation:1.12.1")
    implementation("androidx.compose.ui:ui:1.12.1")
    implementation("androidx.compose.material3:material3:1.4.0")
    // טביעת קול והגלאי של השם באנדרואיד: sherpa-onnx כ-AAR (בתוכו הספריות המקומיות לכל מעבד).
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8")
    // services ו-aiagent-lib כותבים דרך slf4j — LogcatSlf4j מעביר ל-Logcat.
    implementation("org.slf4j:slf4j-api:2.0.20")
}

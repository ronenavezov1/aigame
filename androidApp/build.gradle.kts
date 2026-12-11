// ============================================================
//  המשחק בטאבלט: אותו PartyScreen, אותם שירותים (ServiceWiring).
//
//  ההגדרות — מה-.env שבשורש, בזמן הבנייה, אל BuildConfig. BuildConfig
//  נוצר בתיקיית build/, שלא נכנסת ל-git. אין .env — האפליקציה נבנית
//  ועולה "בלי מוח", כמו המחשב בלי מפתח.
//
//  טביעת הקול — המודל מ-models/ (לא ב-git) מועתק ל-assets בזמן הבנייה.
//  אין מודל — האפליקציה נבנית בלעדיו, וכל מי שמדבר הוא user.
// ============================================================

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

/** ההגדרות שהאפליקציה קוראת. כל אחת נהיית שדה ב-BuildConfig (חסרה — מחרוזת ריקה). */
val settingKeys = listOf(
    "ANTHROPIC_API_KEY", "ANTHROPIC_WORKSPACE_ID", "ANTHROPIC_FALLBACKS",
    "GOOGLE_API_KEY", "GOOGLE_STT_MODEL",
    "WAKE_MIN_MINUTES", "WAKE_MAX_MINUTES",
)

/** אותו פירוק כמו Env במחשב: KEY=value, בלי הערות, בלי מרכאות מסביב. */
val dotEnv: Map<String, String> = rootProject.file(".env").takeIf { it.exists() }?.readLines().orEmpty()
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
    .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim().trim('"', '\'') }

/** מחרוזת Java: \ ומרכאות מוברחים. */
fun javaString(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val voiceprintModel = "wespeaker_en_voxceleb_resnet34_LM.onnx"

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

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyVoiceprintModel, CopyVoiceprintModel::outputDir)
    }
}

// google-genai מגיע עם llm-agent, אבל האפליקציה לא בונה את GoogleLlmClient (ServiceWiring: רק Claude).
configurations.all { exclude(group = "com.google.genai") }

dependencies {
    implementation(project(":shared"))
    implementation(project(":services"))
    implementation("androidx.activity:activity-compose:1.12.4")
    // המסך: Jetpack Compose — אותן גרסאות שרצו על הטאבלט דרך Compose Multiplatform 1.12.1.
    implementation("androidx.compose.runtime:runtime:1.12.1")
    implementation("androidx.compose.foundation:foundation:1.12.1")
    implementation("androidx.compose.ui:ui:1.12.1")
    implementation("androidx.compose.material3:material3:1.4.0")
    // טביעת קול באנדרואיד: sherpa-onnx כ-AAR (בתוכו הספריות המקומיות לכל מעבד).
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8")
    // services ו-aiagent-lib כותבים דרך slf4j — LogcatSlf4j מעביר ל-Logcat.
    implementation("org.slf4j:slf4j-api:2.0.20")
}

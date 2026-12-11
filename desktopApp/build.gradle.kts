import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// ============================================================
//  המשחק במחשב: החלון, ההגדרות מ-.env, והחיבור בין shared ל-services.
//
//    ./gradlew :desktopApp:run
//
//  רץ מתיקיית השורש — שם .env, data/, logs/ ו-models/, כמו תמיד.
// ============================================================

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":services"))

    // החלון, הפרצוף, והקלט מהמקלדת/קליקר.
    implementation(compose.desktop.currentOs)
    // Dispatchers.Main על תהליכון ה-UI של Swing.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("ch.qos.logback:logback-classic:1.6.3")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation(testFixtures(project(":services")))
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
    sourceSets.named("test") {
        languageSettings.optIn("kotlinx.coroutines.ExperimentalCoroutinesApi")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

compose.desktop {
    application {
        mainClass = "com.aigame.MainKt"
        // Skiko ניגש לספריות מקומיות. בלי זה JDK 26 מדפיס אזהרה בכל הרצה.
        jvmArgs += listOf("--enable-native-access=ALL-UNNAMED")
    }
}

// .env, data/, logs/ ו-models/ יושבים בשורש — לא בתיקייה של המודול.
tasks.withType<JavaExec>().configureEach {
    workingDir = rootProject.projectDir
}

tasks.test {
    useJUnitPlatform()
    workingDir = rootProject.projectDir // בדיקות ה-Live קוראות את .env מהשורש
}

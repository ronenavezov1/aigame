import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// ============================================================
//  הקוד המשותף: מחשב (desktop) ואנדרואיד.
//
//    commonMain   רק Kotlin וספריות Multiplatform — הקומפיילר אוכף,
//                 כי הוא מתקמפל גם לאנדרואיד
//    desktopMain  מה שקיים רק במחשב (JavaSound, sherpa ל-Linux, slf4j)
//    androidMain  מה שקיים רק באנדרואיד
//
//  לא תלוי ב-services — גם לא בבדיקות. החיבור ביניהם רק ב-desktopApp.
// ============================================================

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
    id("com.android.kotlin.multiplatform.library")
}

kotlin {
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
    }

    android {
        namespace = "com.aigame.shared"
        compileSdk = 37
        minSdk = 30 // אנדרואיד 11
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
            // המסך: Compose Multiplatform, ו-ViewModel — אותו API כמו באנדרואיד.
            api("org.jetbrains.compose.runtime:runtime:1.12.1")
            api("org.jetbrains.compose.foundation:foundation:1.12.1")
            api("org.jetbrains.compose.ui:ui:1.12.1")
            api("org.jetbrains.compose.material3:material3:1.9.0")
            api("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
        }
        named("desktopMain") {
            dependencies {
                implementation("org.slf4j:slf4j-api:2.0.20")
                // טביעת קול: מי מדבר, מקומית, בלי ענן (k2-fsa/sherpa-onnx). הספרייה המקומית — ל-Linux x64.
                implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx-jvm:v1.13.8")
                runtimeOnly("com.github.k2-fsa.sherpa-onnx:sherpa-onnx-native-lib-linux-x64:v1.13.8")
            }
        }
        named("androidMain") {
            dependencies {
                // טביעת קול באנדרואיד: אותה ספרייה, כ-AAR (בתוכו הספריות המקומיות לכל מעבד).
                implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8")
            }
        }
        named("desktopTest") {
            // runCurrent / advanceUntilIdle / advanceTimeBy עדיין מסומנים כניסיוניים.
            languageSettings.optIn("kotlinx.coroutines.ExperimentalCoroutinesApi")
            dependencies {
                implementation(kotlin("test"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
                implementation(compose.desktop.currentOs) // FaceSnapshots מצייר את הפרצוף בלי חלון
                runtimeOnly("ch.qos.logback:logback-classic:1.6.3")
            }
        }
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// ב-Multiplatform אין "test" — רק desktopTest. ככה ./gradlew test מריץ גם את הבדיקות של shared.
tasks.register("test") {
    group = "verification"
    description = "הבדיקות של shared (במחשב)."
    dependsOn("desktopTest")
}

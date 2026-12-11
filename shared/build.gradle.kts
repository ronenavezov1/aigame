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
        }
        named("desktopMain") {
            dependencies {
                implementation("org.slf4j:slf4j-api:2.0.20")
            }
        }
        named("desktopTest") {
            // runCurrent / advanceUntilIdle / advanceTimeBy עדיין מסומנים כניסיוניים.
            languageSettings.optIn("kotlinx.coroutines.ExperimentalCoroutinesApi")
            dependencies {
                implementation(kotlin("test"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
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

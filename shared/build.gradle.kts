import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// ============================================================
//  הקוד המשותף: מחשב (desktop) ואנדרואיד.
//
//    commonMain   רק Kotlin וספריות Multiplatform — הקומפיילר אוכף,
//                 כי הוא מתקמפל גם לאנדרואיד
//    desktopMain  מה שקיים רק במחשב (JavaSound, sherpa ל-Linux, slf4j)
//    androidMain  מה שקיים רק באנדרואיד
// ============================================================

plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

kotlin {
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
    }

    androidLibrary {
        namespace = "com.aigame.shared"
        compileSdk = 36
        minSdk = 30 // אנדרואיד 11
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        val desktopMain by getting {
            dependencies {
                implementation("org.slf4j:slf4j-api:2.0.20")
            }
        }
        val desktopTest by getting {
            dependencies {
                implementation(kotlin("test"))
                runtimeOnly("ch.qos.logback:logback-classic:1.6.3")
            }
        }
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

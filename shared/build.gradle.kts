import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// ============================================================
//  הקוד המשותף: ספריית Kotlin/JVM רגילה, בלי מסך ובלי פלטפורמה.
//  המחשב והאנדרואיד מריצים אותה כמו שהיא — שניהם מריצים JVM.
//
//  מותר: Kotlin, ספריות JVM שקיימות גם באנדרואיד.
//  אסור: Compose, androidx, android.*, javax.sound, java.awt, java.net.http.
//  המסך — בכל אפליקציה (desktopApp / androidApp), עותק לכל אחת.
// ============================================================

plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.slf4j:slf4j-api:2.0.20")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testRuntimeOnly("ch.qos.logback:logback-classic:1.6.3")
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
    sourceSets.named("test") {
        // runCurrent / advanceUntilIdle / advanceTimeBy עדיין מסומנים כניסיוניים.
        languageSettings.optIn("kotlinx.coroutines.ExperimentalCoroutinesApi")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.test {
    useJUnitPlatform()
}

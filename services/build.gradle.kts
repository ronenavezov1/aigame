import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// ============================================================
//  מה שתלוי בספריות JVM בלבד: הסוכן (orchestrator), Gemini (שמיעה
//  וקול), והשמירה לקבצים. מממש את ה-interfaces של shared.
//
//  testFixtures: ScriptedLlm ו-FakeContext — גם לבדיקות של desktopApp.
// ============================================================

plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    `java-test-fixtures`
}

dependencies {
    api(project(":shared"))

    // הסוכן ולקוחות ה-LLM — מגיע מ-../aiagent-lib (ראו includeBuild ב-settings.gradle.kts).
    api("com.aiagent:llm-agent:0.1.0")
    implementation("org.slf4j:slf4j-api:2.0.20")
    // ל-Gemini. אותה גרסה ש-anthropic-java כבר מביא — ורץ גם באנדרואיד.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testFixturesApi(project(":shared"))
    testFixturesApi("com.aiagent:llm-agent:0.1.0")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testRuntimeOnly("ch.qos.logback:logback-classic:1.6.3")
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

tasks.test {
    useJUnitPlatform()
}

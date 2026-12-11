// ============================================================
//  השורש: רק הגרסאות של ה-plugins. כל מודול מפעיל את מה שהוא צריך.
//
//    shared/      ספריית Kotlin/JVM: כל מה שאינו מסך
//    services/    JVM: הסוכן, Gemini והקבצים
//    desktopApp/  החלון, ההגדרות מ-.env, והחיבור בין השניים
//    androidApp/  אותו משחק בטאבלט
// ============================================================

plugins {
    kotlin("jvm") version "2.4.21" apply false
    kotlin("plugin.serialization") version "2.4.21" apply false
    kotlin("plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.compose") version "1.12.1" apply false
    id("com.android.application") version "9.2.1" apply false
}

allprojects {
    group = "com.aigame"
    version = "0.1.0"
}

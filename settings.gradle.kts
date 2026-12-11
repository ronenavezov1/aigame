pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

// המאגרים של כל המודולים. השורש עדיין מגדיר משלו — עד שהקוד הישן ב-src/ עובר.
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
        // sherpa-onnx (זיהוי דובר) מתפרסמת רק ב-JitPack — ורק אותה לוקחים משם.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.k2-fsa.sherpa-onnx") }
        }
    }
}

rootProject.name = "ai-game"

// shared: Multiplatform (מחשב + אנדרואיד) · services: JVM (סוכן, Gemini, קבצים) · desktopApp: החלון.
include(":shared", ":services", ":desktopApp", ":androidApp")

// הספרייה המשותפת, לפי נתיב: כל בנייה של המשחק מקמפלת אותה מהקוד שלה,
// אז שינוי שם נכנס אוטומטית — בלי להעתיק jar ובלי לפרסם.
includeBuild("../aiagent-lib")

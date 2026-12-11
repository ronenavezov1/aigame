package com.aigame.android

// ============================================================
//  ההגדרות של הטאבלט — מה-.env, שנכנס ל-BuildConfig בזמן הבנייה
//  (androidApp/build.gradle.kts). מה שחסר שם הוא מחרוזת ריקה,
//  וכאן הוא הופך ל-null — כמו מפתח שלא כתוב ב-.env במחשב.
// ============================================================

object AndroidSettings {

    private val values = mapOf(
        "ANTHROPIC_API_KEY" to BuildConfig.ANTHROPIC_API_KEY,
        "ANTHROPIC_WORKSPACE_ID" to BuildConfig.ANTHROPIC_WORKSPACE_ID,
        "ANTHROPIC_FALLBACKS" to BuildConfig.ANTHROPIC_FALLBACKS,
        "GOOGLE_API_KEY" to BuildConfig.GOOGLE_API_KEY,
        "GOOGLE_STT_MODEL" to BuildConfig.GOOGLE_STT_MODEL,
        "WAKE_MIN_MINUTES" to BuildConfig.WAKE_MIN_MINUTES,
        "WAKE_MAX_MINUTES" to BuildConfig.WAKE_MAX_MINUTES,
    )

    fun settings(): (String) -> String? = { key -> values[key]?.takeIf { it.isNotBlank() } }
}

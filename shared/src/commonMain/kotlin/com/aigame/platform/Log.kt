package com.aigame.platform

/**
 * לוג בשם [name] — אותן קריאות כמו slf4j: log.info("שלום {}", name), ואם הארגומנט
 * האחרון הוא חריגה, היא נרשמת עם ה-stack trace.
 *
 * במחשב: slf4j (logback → המסוף ו-logs/ai-game.log, כמו תמיד). באנדרואיד: Logcat.
 */
class Log(private val name: String) {
    fun info(message: String, vararg args: Any?) = writeLog(LogLevel.INFO, name, message, args)

    fun warn(message: String, vararg args: Any?) = writeLog(LogLevel.WARN, name, message, args)

    fun error(message: String, vararg args: Any?) = writeLog(LogLevel.ERROR, name, message, args)
}

enum class LogLevel { INFO, WARN, ERROR }

/** הכתיבה עצמה — לכל פלטפורמה לאן שהיא כותבת. */
internal expect fun writeLog(level: LogLevel, name: String, message: String, args: Array<out Any?>)

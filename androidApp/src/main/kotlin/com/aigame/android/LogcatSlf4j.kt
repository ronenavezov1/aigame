package com.aigame.android

import org.slf4j.ILoggerFactory
import org.slf4j.IMarkerFactory
import org.slf4j.Marker
import org.slf4j.event.Level
import org.slf4j.helpers.BasicMarkerFactory
import org.slf4j.helpers.LegacyAbstractLogger
import org.slf4j.helpers.MessageFormatter
import org.slf4j.helpers.NOPMDCAdapter
import org.slf4j.spi.MDCAdapter
import org.slf4j.spi.SLF4JServiceProvider

// ============================================================
//  services ו-aiagent-lib כותבים ללוג דרך slf4j. במחשב logback מדפיס;
//  באנדרואיד אין למי — והשורות נעלמות, גם שגיאות של Claude ו-Gemini.
//  כאן slf4j כותב ל-Logcat, כמו Log של shared.
//
//  slf4j מוצא את המחלקה הזו דרך
//  resources/META-INF/services/org.slf4j.spi.SLF4JServiceProvider.
// ============================================================

class LogcatServiceProvider : SLF4JServiceProvider {
    private val loggers = ILoggerFactory { name -> LogcatLogger(name) }
    private val markers = BasicMarkerFactory()
    private val mdc = NOPMDCAdapter()

    override fun getLoggerFactory(): ILoggerFactory = loggers
    override fun getMarkerFactory(): IMarkerFactory = markers
    override fun getMDCAdapter(): MDCAdapter = mdc
    override fun getRequestedApiVersion() = "2.0.99"
    override fun initialize() {}
}

/** info ומעלה, כמו במחשב. */
private class LogcatLogger(name: String) : LegacyAbstractLogger() {
    init {
        this.name = name
    }

    override fun isTraceEnabled() = false
    override fun isDebugEnabled() = false
    override fun isInfoEnabled() = true
    override fun isWarnEnabled() = true
    override fun isErrorEnabled() = true

    override fun getFullyQualifiedCallerName(): String? = null

    override fun handleNormalizedLoggingCall(
        level: Level,
        marker: Marker?,
        messagePattern: String?,
        arguments: Array<out Any?>?,
        throwable: Throwable?,
    ) {
        val text = MessageFormatter.basicArrayFormat(messagePattern, arguments)
        when (level) {
            Level.ERROR -> android.util.Log.e(name, text, throwable)
            Level.WARN -> android.util.Log.w(name, text, throwable)
            Level.INFO -> android.util.Log.i(name, text, throwable)
            Level.DEBUG -> android.util.Log.d(name, text, throwable)
            Level.TRACE -> android.util.Log.v(name, text, throwable)
        }
    }
}

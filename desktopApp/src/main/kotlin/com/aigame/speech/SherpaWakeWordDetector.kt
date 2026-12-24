package com.aigame.speech

import com.aigame.audio.pcm16ToFloats
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.nio.file.Files
import java.nio.file.Path

// ============================================================
//  הגלאי של השם, מקומית, בלי ענן: KWS של sherpa-onnx עם המודל
//  שבתיקייה modelDir (הקבצים והמספרים — WakeWordModel). stream אחד נשאר
//  פתוח, והקטעים של החדר נכנסים אליו אחד אחרי השני.
//
//  קוד native לא זורק חריגות על הכל — חלק מהטעויות מפילות את כל
//  האפליקציה. לכן, לפני sherpa: החיזוק והסף בשורה של המילה הם מספרים,
//  כל הקבצים קיימים ובגודל הנכון (קובץ קטוע — קריסה), וכל הטוקנים של
//  המילה ב-tokens.txt. המילה עוברת ב-createStream, וקובץ המילים
//  ריק: טוקן לא מוכר בקובץ — קריסה; ב-createStream — stream בלי
//  מצביע (ptr == 0), שאפשר לבדוק. ואחרי release — לא נוגעים.
// ============================================================

class SherpaWakeWordDetector(modelDir: Path, keyword: String = WakeWordModel.KEYWORD) : WakeWordDetector {

    // sherpa דורש קובץ מילים, וריק מותר. נמחק ב-close.
    private val keywordsFile: Path
    private val spotter: KeywordSpotter
    private val stream: OnlineStream
    private var closed = false

    init {
        val badNumbers = WakeWordModel.badNumbers(keyword)
        require(badNumbers.isEmpty()) { "חיזוק או סף שאינם מספר בשורה של המילה: ${badNumbers.joinToString(" ")}" }
        val missingFiles = WakeWordModel.FILES.filterNot { Files.isRegularFile(modelDir.resolve(it)) }
        require(missingFiles.isEmpty()) { "חסרים קבצים במודל של השם ב-$modelDir: ${missingFiles.joinToString()}" }
        val wrongSizes = WakeWordModel.wrongSizes { Files.size(modelDir.resolve(it)) }
        require(wrongSizes.isEmpty()) {
            "קבצים בגודל לא נכון במודל של השם ב-$modelDir (קטועים, או מודל אחר): " +
                wrongSizes.joinToString { "$it — ${Files.size(modelDir.resolve(it))} בתים, צריך ${WakeWordModel.SIZES[it]}" }
        }
        val tokens = Files.readString(modelDir.resolve(WakeWordModel.TOKENS))
        val missingTokens = WakeWordModel.missingTokens(keyword, tokens)
        require(missingTokens.isEmpty()) { "אין במודל את הטוקנים של המילה: ${missingTokens.joinToString(" ")}" }

        keywordsFile = Files.createTempFile("wake-word-keywords", ".txt")
        var built: KeywordSpotter? = null
        try {
            built = KeywordSpotter(config(modelDir, keywordsFile))
            val opened = built.createStream(keyword)
            require(opened.ptr != 0L) { "sherpa לא קיבל את המילה: $keyword" }
            spotter = built
            stream = opened
        } catch (e: Throwable) {
            // לא נבנה — לא משאירים מאחור מודל פתוח וקובץ.
            built?.release()
            Files.deleteIfExists(keywordsFile)
            throw e
        }
    }

    override val isConfigured = true

    /** synchronized: stream אחד, ו-close לא יכול לשחרר אותו באמצע פענוח. */
    @Synchronized
    override fun hears(pcm: ByteArray): Boolean {
        if (closed) return false
        stream.acceptWaveform(pcm16ToFloats(pcm), WakeWordModel.SAMPLE_RATE)
        // מפענחים רק כשהצטבר מספיק קול (כ-0.3 שניות) — ברוב הקטעים אין פענוח בכלל.
        while (spotter.isReady(stream)) {
            spotter.decode(stream)
            if (spotter.getResult(stream).keyword.isNotEmpty()) {
                // כמו בדוגמאות של sherpa: אחרי מילה — מתחילים מחדש, שהקטעים הבאים לא ימשיכו אותה.
                spotter.reset(stream)
                return true
            }
        }
        return false
    }

    @Synchronized
    override fun reset() {
        if (!closed) spotter.reset(stream)
    }

    /** פעם אחת. אחרי זה hears עונה "לא" ולא נוגע במודל ששוחרר. */
    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        stream.release()
        spotter.release()
        Files.deleteIfExists(keywordsFile)
    }

    private fun config(modelDir: Path, keywordsFile: Path): KeywordSpotterConfig {
        fun file(name: String) = modelDir.resolve(name).toString()
        val transducer = OnlineTransducerModelConfig.builder()
            .setEncoder(file(WakeWordModel.ENCODER))
            .setDecoder(file(WakeWordModel.DECODER))
            .setJoiner(file(WakeWordModel.JOINER))
            .build()
        val model = OnlineModelConfig.builder()
            .setTransducer(transducer)
            .setTokens(file(WakeWordModel.TOKENS))
            .setNumThreads(WakeWordModel.THREADS)
            .setProvider("cpu")
            // ב-Java ברירת המחדל היא true — ואז sherpa מדפיס ל-stderr יומן משלו.
            .setDebug(false)
            .build()
        return KeywordSpotterConfig.builder()
            .setOnlineModelConfig(model)
            .setKeywordsFile(keywordsFile.toString())
            .setKeywordsThreshold(WakeWordModel.THRESHOLD)
            .setKeywordsScore(WakeWordModel.SCORE)
            .setMaxActivePaths(WakeWordModel.MAX_ACTIVE_PATHS)
            .setNumTrailingBlanks(WakeWordModel.TRAILING_BLANKS)
            .build()
    }
}

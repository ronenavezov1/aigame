package com.aigame.speech

import android.content.res.AssetManager
import com.aigame.audio.pcm16ToFloats
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

// ============================================================
//  הגלאי של השם בטאבלט: אותו KWS של sherpa-onnx ואותו מודל כמו במחשב
//  (SherpaWakeWordDetector), רק שהקבצים נקראים מתוך ה-assets של
//  האפליקציה, מהתיקייה dir (הקבצים והמספרים — WakeWordModel). הקול לא
//  יוצא מהטאבלט.
//
//  כמו במחשב — לפני sherpa: החיזוק והסף בשורה של המילה הם מספרים, כל
//  הקבצים קיימים (כאן asset חסר מפיל את כל האפליקציה), וכל הטוקנים של
//  המילה ב-tokens.txt. את הגודל של כל קובץ בודקת הבנייה
//  (CopyWakeWordModel): קובץ קטוע לא נכנס ל-APK. המילה עוברת
//  ב-createStream, וקובץ המילים ריק (נוצר בבנייה): טוקן לא מוכר
//  ב-createStream — stream בלי מצביע (ptr == 0), שאפשר לבדוק. ואחרי
//  release — לא נוגעים.
// ============================================================

class AndroidWakeWordDetector(
    assets: AssetManager,
    dir: String,
    keyword: String = WakeWordModel.KEYWORD,
) : WakeWordDetector {

    private val spotter: KeywordSpotter
    private val stream: OnlineStream
    private var closed = false

    init {
        val badNumbers = WakeWordModel.badNumbers(keyword)
        require(badNumbers.isEmpty()) { "חיזוק או סף שאינם מספר בשורה של המילה: ${badNumbers.joinToString(" ")}" }
        val present = assets.list(dir).orEmpty().toSet()
        val missingFiles = ASSETS.filterNot { it in present }
        require(missingFiles.isEmpty()) { "חסרים קבצים במודל של השם ב-assets/$dir: ${missingFiles.joinToString()}" }
        val tokens = assets.open("$dir/${WakeWordModel.TOKENS}").bufferedReader().use { it.readText() }
        val missingTokens = WakeWordModel.missingTokens(keyword, tokens)
        require(missingTokens.isEmpty()) { "אין במודל את הטוקנים של המילה: ${missingTokens.joinToString(" ")}" }

        val built = KeywordSpotter(assetManager = assets, config = config(dir))
        try {
            val opened = built.createStream(keyword)
            require(opened.ptr != 0L) { "sherpa לא קיבל את המילה: $keyword" }
            spotter = built
            stream = opened
        } catch (e: Throwable) {
            // לא נבנה — לא משאירים מאחור מודל פתוח.
            built.release()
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
    }

    /** הנתיבים — יחסיים ל-assets: sherpa קורא אותם דרך ה-AssetManager. */
    private fun config(dir: String) = KeywordSpotterConfig(
        modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = "$dir/${WakeWordModel.ENCODER}",
                decoder = "$dir/${WakeWordModel.DECODER}",
                joiner = "$dir/${WakeWordModel.JOINER}",
            ),
            tokens = "$dir/${WakeWordModel.TOKENS}",
            numThreads = WakeWordModel.THREADS,
            debug = false,
            provider = "cpu",
        ),
        keywordsFile = "$dir/$KEYWORDS",
        keywordsThreshold = WakeWordModel.THRESHOLD,
        keywordsScore = WakeWordModel.SCORE,
        maxActivePaths = WakeWordModel.MAX_ACTIVE_PATHS,
        numTrailingBlanks = WakeWordModel.TRAILING_BLANKS,
    )

    companion object {
        /** קובץ המילים — ריק. נוצר בבנייה (CopyWakeWordModel ב-build.gradle.kts), ליד קבצי המודל. */
        const val KEYWORDS = "keywords.txt"

        /** כל מה שצריך להיות בתיקייה ב-assets: ארבעת הקבצים של המודל וקובץ המילים. */
        val ASSETS = WakeWordModel.FILES + KEYWORDS
    }
}

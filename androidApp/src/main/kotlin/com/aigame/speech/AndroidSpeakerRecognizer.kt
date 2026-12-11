package com.aigame.speech

import android.content.res.AssetManager
import com.aigame.audio.pcmSamples
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig

// ============================================================
//  טביעת קול באנדרואיד: אותו sherpa-onnx ואותו מודל WeSpeaker כמו
//  במחשב (SherpaSpeakerRecognizer), רק שהמודל נקרא מתוך ה-assets
//  של האפליקציה. ההקלטות לא יוצאות מהטאבלט.
// ============================================================

class AndroidSpeakerRecognizer(assets: AssetManager, modelAsset: String) : SpeakerRecognizer {

    private val extractor = SpeakerEmbeddingExtractor(
        assets,
        SpeakerEmbeddingExtractorConfig(model = modelAsset, numThreads = 2, debug = false, provider = "cpu"),
    )

    override val isConfigured = true

    /** synchronized: המודל הוא משאב אחד, וחישוב לוקח שבריר שנייה. */
    @Synchronized
    override fun voiceprint(wav: ByteArray): FloatArray? {
        val (samples, sampleRate) = pcmSamples(wav)
        val stream = extractor.createStream()
        try {
            stream.acceptWaveform(samples, sampleRate)
            stream.inputFinished()
            return if (extractor.isReady(stream)) extractor.compute(stream) else null
        } finally {
            stream.release()
        }
    }
}

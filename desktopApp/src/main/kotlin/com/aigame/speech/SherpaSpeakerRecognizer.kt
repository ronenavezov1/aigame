package com.aigame.speech

import com.aigame.audio.pcmSamples
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import java.nio.file.Path

// ============================================================
//  טביעת קול מקומית, בלי ענן: sherpa-onnx עם מודל WeSpeaker
//  (ResNet34). המודל אומן על קולות של אלפי דוברים בהרבה שפות,
//  ולכן מתאים גם לעברית. ההקלטות לא יוצאות מהמחשב.
// ============================================================

class SherpaSpeakerRecognizer(model: Path) : SpeakerRecognizer {

    private val extractor = SpeakerEmbeddingExtractor(
        SpeakerEmbeddingExtractorConfig.builder().setModel(model.toString()).setNumThreads(2).build()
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

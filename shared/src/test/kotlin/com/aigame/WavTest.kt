package com.aigame

import com.aigame.audio.pcmSamples
import com.aigame.audio.wavOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** קריאה וכתיבה של WAV ב-Kotlin טהור — אותן דגימות כמו javax.sound, שעליו זה נשען עד עכשיו. */
class WavTest {

    /** חצי שנייה של צליל, PCM 16 ביט מונו — כמו הקלטה מהמיקרופון. */
    private fun tonePcm(rate: Int = 16_000): ByteArray {
        val n = rate / 2
        val pcm = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) pcm.putShort((sin(2 * PI * 220 * i / rate) * 12_000).toInt().toShort())
        return pcm.array()
    }

    /** WAV שכתב javax.sound — כמו שהמיקרופון כותב היום. */
    private fun javaWav(pcm: ByteArray, rate: Int = 16_000): ByteArray {
        val format = AudioFormat(rate.toFloat(), 16, 1, true, false)
        val out = ByteArrayOutputStream()
        AudioSystem.write(AudioInputStream(ByteArrayInputStream(pcm), format, pcm.size / 2L), AudioFileFormat.Type.WAVE, out)
        return out.toByteArray()
    }

    /** מה ש-javax.sound מפענח — מנורמל לטווח [-1,1] כמו pcmSamples הישן. */
    private fun javaSamples(wav: ByteArray): Pair<FloatArray, Int> =
        AudioSystem.getAudioInputStream(ByteArrayInputStream(wav)).use { input ->
            val bytes = input.readAllBytes()
            FloatArray(bytes.size / 2) { i -> ((bytes[2 * i + 1].toInt() shl 8) or (bytes[2 * i].toInt() and 0xFF)) / 32768f } to
                input.format.sampleRate.toInt()
        }

    private fun assertSameSamples(expected: FloatArray, actual: FloatArray) {
        assertEquals(expected.size, actual.size)
        assertTrue(expected.indices.all { abs(expected[it] - actual[it]) < 1e-4f })
    }

    @Test
    fun `reads the same samples as javax sound`() {
        val wav = javaWav(tonePcm())

        val (samples, rate) = pcmSamples(wav)
        val (expected, expectedRate) = javaSamples(wav)

        assertEquals(expectedRate, rate)
        assertSameSamples(expected, samples)
    }

    @Test
    fun `a wav with an extra chunk is read`() {
        val plain = javaWav(tonePcm())
        // chunk בשם LIST של 10 בתים, אחרי fmt (12 בתי RIFF + 24 בתי fmt) — כמו שחלק מהכלים כותבים.
        val list = ByteBuffer.allocate(18).order(ByteOrder.LITTLE_ENDIAN).put("LIST".toByteArray()).putInt(10).put(ByteArray(10)).array()
        val withList = plain.copyOfRange(0, 36) + list + plain.copyOfRange(36, plain.size)
        ByteBuffer.wrap(withList).order(ByteOrder.LITTLE_ENDIAN).putInt(4, withList.size - 8)

        assertSameSamples(pcmSamples(plain).first, pcmSamples(withList).first)
    }

    @Test
    fun `wavOf round trip`() {
        val pcm = tonePcm(rate = 24_000)

        val (samples, rate) = pcmSamples(wavOf(pcm, 24_000))

        assertEquals(24_000, rate)
        assertSameSamples(javaSamples(javaWav(pcm, 24_000)).first, samples)
    }
}

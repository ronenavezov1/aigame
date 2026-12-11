package com.aigame.devices

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.aigame.audio.floatLevel
import com.aigame.audio.pcmSamples
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

// המימוש באנדרואיד: AudioTrack. ה-interface — ב-shared (devices/).

private val log = LoggerFactory.getLogger("Speaker")

/**
 * כמו במחשב: הבאפר קטן (בערך 120ms), כדי שהפה יזוז לפי מה שנשמע ולא לפי
 * מה שנכתב לבאפר.
 *
 * רמקול שנכשל לא מפיל את האפליקציה: נרשם ביומן, והמשפט נשאר בכתובית.
 */
class AndroidSpeaker : Speaker {

    override suspend fun play(wav: ByteArray, onLevel: (Float) -> Unit) {
        try {
            withContext(Dispatchers.IO) { playNow(wav, onLevel) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.error("הרמקול לא ניגן: {}", e.message)
        }
    }

    private suspend fun playNow(wav: ByteArray, onLevel: (Float) -> Unit) {
        val (samples, rate) = pcmSamples(wav)
        // 30ms של צליל בכל חתיכה.
        val chunk = (rate * 30 / 1000).coerceAtLeast(1)
        val minBytes = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBytes, chunk * 4 * Float.SIZE_BYTES))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        try {
            track.play()
            var written = 0
            while (currentCoroutineContext().isActive && written < samples.size) {
                val n = track.write(samples, written, minOf(chunk, samples.size - written), AudioTrack.WRITE_BLOCKING)
                if (n <= 0) {
                    log.warn("הרמקול החזיר {}", n)
                    break
                }
                onLevel(floatLevel(samples, written, n))
                written += n
            }

            // צליל קצר מהבאפר אולי לא יתחיל להתנגן: ממלאים בשקט, ועוצרים כשהקול עצמו נגמר.
            val bufferFrames = track.bufferSizeInFrames
            track.write(FloatArray(bufferFrames), 0, bufferFrames, AudioTrack.WRITE_NON_BLOCKING)
            val deadline = System.currentTimeMillis() + 1_000 + bufferFrames * 1_000L / rate
            while (currentCoroutineContext().isActive && track.playbackHeadPosition < written && System.currentTimeMillis() < deadline) delay(10)
        } finally {
            // גם בביטול: שקט מיד.
            runCatching {
                track.pause()
                track.flush()
            }
            track.release()
            onLevel(0f)
        }
    }
}

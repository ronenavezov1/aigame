package com.aigame.devices

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.aigame.audio.pcmLevel
import com.aigame.audio.wavOf
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream

// המימוש באנדרואיד: AudioRecord. ה-interface — ב-shared (devices/).

private val log = LoggerFactory.getLogger("Microphone")

private const val SAMPLE_RATE = 16_000

/** 50ms: 16000 דגימות × 2 בתים × 0.05. */
private const val CHUNK_BYTES = 1600

class AndroidMicrophone(private val context: Context) : Microphone {

    private var record: AudioRecord? = null
    private var buffer: ByteArrayOutputStream? = null
    private var reader: Thread? = null

    @Volatile
    private var recording = false

    /**
     * ההרשאה נבדקת בכל לחיצה: אם המשתמש אישר באמצע הערב, הלחיצה הבאה כבר
     * עובדת, בלי להפעיל מחדש.
     */
    @Synchronized
    @SuppressLint("MissingPermission") // נבדקת בשורה הראשונה
    override fun start(onLevel: (Float) -> Unit): Boolean {
        if (record != null) return true
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            log.warn("אין הרשאה למיקרופון")
            return false
        }

        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) {
            log.warn("אין מיקרופון: getMinBufferSize החזיר {}", minBuffer)
            return false
        }
        val opened = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, CHUNK_BYTES * 4),
            )
        } catch (e: Exception) {
            log.warn("אין מיקרופון: {}", e.message)
            return false
        }
        if (opened.state != AudioRecord.STATE_INITIALIZED) {
            opened.release()
            log.warn("אין מיקרופון: AudioRecord לא אותחל")
            return false
        }
        try {
            opened.startRecording()
        } catch (e: IllegalStateException) {
            opened.release()
            log.warn("המיקרופון לא התחיל להקליט: {}", e.message)
            return false
        }

        val out = ByteArrayOutputStream()
        record = opened
        buffer = out
        recording = true
        reader = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val chunk = ByteArray(CHUNK_BYTES)
            while (recording) {
                // read חוסם עד שהחתיכה מלאה; אחרי stop הוא חוזר.
                val n = opened.read(chunk, 0, chunk.size)
                if (n <= 0) break
                out.write(chunk, 0, n)
                onLevel(pcmLevel(chunk, n))
            }
        }, "microphone").apply { isDaemon = true; start() }
        return true
    }

    @Synchronized
    override fun stop(): ByteArray? {
        val r = record ?: return null
        recording = false
        r.stop()
        reader?.join(500)
        r.release()
        record = null
        reader = null

        val pcm = buffer?.toByteArray() ?: return null
        buffer = null
        if (pcm.size < Microphone.MIN_RECORDING_BYTES) return null
        return wavOf(pcm, SAMPLE_RATE)
    }
}

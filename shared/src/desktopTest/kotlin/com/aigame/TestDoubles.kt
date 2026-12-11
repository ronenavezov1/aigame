package com.aigame

import com.aigame.objects.PartyClock
import com.aigame.objects.Player
import com.aigame.speech.SpeakerRecognizer
import com.aigame.state.HostMemoryState
import com.aigame.storage.DataFiles
import com.aigame.storage.MemoryStore
import com.aigame.storage.VoiceprintStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.sin

// ============================================================
//  כפילים לבדיקות של הקוד המשותף: טביעת קול והקלטות מזויפות, ואחסון
//  בזיכרון במקום קבצים — מה ש"נשמר" נשאר כאן, כדי לבדוק אותו.
// ============================================================

/** טביעת קול מזויפת: הבית הראשון בהקלטה אומר של מי הקול. */
class FakeRecognizer(private val voices: Map<Byte, FloatArray>) : SpeakerRecognizer {
    override val isConfigured = true
    override fun voiceprint(wav: ByteArray): FloatArray? = voices[wav.first()]
}

/** הקלטה מזויפת של [who], באורך [seconds] שניות (16kHz, 16 ביט). */
fun recording(who: Int, seconds: Int = 5) = ByteArray(seconds * 32_000) { who.toByte() }

/**
 * WAV אמיתי של צליל עם צלילים עיליים — כמו קול, בגובה [hz]. מתחיל ב-'R' (RIFF).
 * volume 0 = שקט. volume 4 = נחתך בתקרה, כמו מיקרופון מוגבר מדי.
 */
fun voiceLike(hz: Double, seconds: Double = 2.0, rate: Int = 16_000, volume: Double = 1.0): ByteArray {
    val n = (seconds * rate).toInt()
    val pcm = ByteArray(n * 2)
    for (i in 0 until n) {
        val t = i.toDouble() / rate
        val v = 0.5 * sin(2 * PI * hz * t) + 0.25 * sin(4 * PI * hz * t) + 0.12 * sin(6 * PI * hz * t)
        val sample = (v * 20_000 * volume).toInt().coerceIn(-32768, 32767)
        pcm[2 * i] = (sample and 0xFF).toByte()
        pcm[2 * i + 1] = (sample shr 8).toByte()
    }
    val format = AudioFormat(rate.toFloat(), 16, 1, true, false)
    val wav = ByteArrayOutputStream()
    AudioSystem.write(AudioInputStream(ByteArrayInputStream(pcm), format, n.toLong()), AudioFileFormat.Type.WAVE, wav)
    return wav.toByteArray()
}

/** הזיכרון "על הדיסק" — בזיכרון. [load] מחזיר את מה שנשמר אחרון, כמו הפעלה מחדש. */
class InMemoryMemoryStore(var players: Collection<Player> = emptyList(), var clock: PartyClock = PartyClock()) : MemoryStore {
    override fun load() = HostMemoryState(players = players.associateBy { it.name }, clock = clock)

    override fun savePlayers(players: Collection<Player>) {
        this.players = players.toList()
    }

    override fun saveClock(clock: PartyClock) {
        this.clock = clock
    }
}

/** טביעות הקול "על הדיסק" — בזיכרון. */
class InMemoryVoiceprintStore(var saved: Map<String, List<Float>> = emptyMap()) : VoiceprintStore {
    override fun load() = saved

    override fun save(voiceprints: Map<String, List<Float>>) {
        saved = voiceprints
    }
}

/** קבצים בזיכרון. [failWrites] — כל כתיבה נכשלת, כמו דיסק מלא או תיקייה שאי אפשר לכתוב אליה. */
class InMemoryDataFiles(private val failWrites: Boolean = false) : DataFiles {
    val files = mutableMapOf<String, ByteArray>()

    override fun exists(name: String) = name in files

    override fun read(name: String) = files[name]

    override fun write(name: String, bytes: ByteArray) {
        if (failWrites) throw java.io.IOException("אין מקום בדיסק: $name")
        files[name] = bytes
    }
}

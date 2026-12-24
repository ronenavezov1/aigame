package com.aigame

import com.aigame.devices.Microphone
import com.aigame.objects.FillerExamples
import com.aigame.objects.Moment
import com.aigame.objects.PartyClock
import com.aigame.objects.WakeSchedule
import com.aigame.repository.AppRepository
import com.aigame.speech.NoSpeakerRecognizer
import com.aigame.speech.NoSpeechToText
import com.aigame.speech.NoTextToSpeech
import com.aigame.speech.NoWakeWordDetector
import com.aigame.speech.WakeWordDetector
import com.aigame.state.AppStateManager
import com.aigame.objects.Player
import com.aigame.speech.SpeakerRecognizer
import com.aigame.state.HostMemoryState
import com.aigame.storage.DataFiles
import com.aigame.storage.MemoryStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.roundToInt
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

/** קטע PCM של [ms] מילי-שניות (16kHz, 16 ביט), בדגימה קבועה round(rms × 32768) — ה-RMS שלו [rms]. */
fun pcmOf(rms: Double, ms: Int = 50): ByteArray {
    val sample = (rms * 32768).roundToInt()
    val pcm = ByteArray(ms * 16 * 2)
    for (i in pcm.indices step 2) {
        pcm[i] = (sample and 0xFF).toByte()
        pcm[i + 1] = (sample shr 8).toByte()
    }
    return pcm
}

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
class InMemoryMemoryStore(
    var players: Collection<Player> = emptyList(),
    var clock: PartyClock = PartyClock(),
    var moments: List<Moment> = emptyList(),
) : MemoryStore {
    override fun load() = HostMemoryState(players = players.associateBy { it.name }, clock = clock, moments = moments)

    override fun savePlayers(players: Collection<Player>) {
        this.players = players.toList()
    }

    override fun saveClock(clock: PartyClock) {
        this.clock = clock
    }

    override fun saveMoments(moments: List<Moment>) {
        this.moments = moments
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

/** טווח ההתעוררות של הבדיקות: 5–10 דקות, כמו ברירת המחדל של ההגדרות. */
val DEFAULT_WAKE = WakeSchedule(5 * 60_000L, 10 * 60_000L)

/** AppRepository לבדיקות של ה-ViewModels: בלי מוח, בלי קול, הזיכרון בזיכרון. */
/**
 * מיקרופון מזויף: סופר הפעלות ועצירות, ומחזיר את next() כשעוצרים. audio(pcm) — קטע קול מהמכשיר;
 * level(v) — קטע של 50ms שהעוצמה שלו (pcmLevel) יוצאת v, כאילו מישהו מדבר בעוצמה v.
 */
class FakeMicrophone(var available: Boolean = true, var next: () -> ByteArray? = { recording(1) }) : Microphone {
    var attempts = 0
    var starts = 0
    var stops = 0
    private var onAudio: ((ByteArray) -> Unit)? = null

    override fun start(onAudio: (ByteArray) -> Unit): Boolean {
        attempts++
        if (!available) return false
        starts++
        this.onAudio = onAudio
        return true
    }

    override fun stop(): ByteArray? {
        stops++
        onAudio = null
        return next()
    }

    fun audio(pcm: ByteArray) {
        onAudio?.invoke(pcm)
    }

    /** pcmLevel הוא rms × 4 — אז הדגימה הקבועה היא round(v / 4 × 32768). */
    fun level(v: Float) = audio(pcmOf(rms = v / 4.0))
}

/** [ms] מילי-שניות של קול מהמיקרופון, ב-RMS [rms]: קטע של 50ms כל 50ms, בזמן המדומה — כמו מכשיר אמיתי. */
fun TestScope.sound(mic: FakeMicrophone, rms: Double, ms: Int) {
    repeat(ms / 50) {
        mic.audio(pcmOf(rms))
        advanceTimeBy(50)
    }
}

fun testApp(
    stateManager: AppStateManager,
    memory: MemoryStore = InMemoryMemoryStore(),
    microphone: Microphone = FakeMicrophone(),
    wakeWord: WakeWordDetector = NoWakeWordDetector,
) = AppRepository(
    stateManager, false, NoSpeechToText, NoTextToSpeech, NoSpeakerRecognizer, microphone, memory, InMemoryDataFiles(), "בדיקון", FillerExamples(), DEFAULT_WAKE,
    wakeWord,
)

/**
 * גלאי מזויף של השם: שומע כשהבית הראשון בקטע הוא 7. סופר כמה פעמים שאלו אותו ([asked]) ואיפסו אותו ([resets]);
 * [closed] — נסגר. [throwOnce] — הקטע הבא זורק חריגה, פעם אחת; [resetThrowsOnce] — כך גם האיפוס הבא.
 * [isConfigured] = false — כאילו אין מודל.
 */
class FakeWakeWord(override val isConfigured: Boolean = true) : WakeWordDetector {
    var asked = 0
    var resets = 0
    var closed = false
    var throwOnce = false
    var resetThrowsOnce = false
    var closeThrows = false

    override fun hears(pcm: ByteArray): Boolean {
        asked++
        if (throwOnce) {
            throwOnce = false
            throw IllegalStateException("הגלאי נפל על קטע")
        }
        return pcm.first() == 7.toByte()
    }

    override fun reset() {
        resets++
        if (resetThrowsOnce) {
            resetThrowsOnce = false
            throw IllegalStateException("הגלאי נפל באיפוס")
        }
    }

    override fun close() {
        closed = true
        if (closeThrows) throw IllegalStateException("הגלאי נפל בסגירה")
    }
}

/** WAV של 16kHz: [silentSeconds] שניות שקט, ואחריהן [voiceSeconds] שניות של צליל בעוצמה [amplitude] (0..1). */
fun roomChunk(silentSeconds: Int, voiceSeconds: Double = 0.0, amplitude: Double = 0.1): ByteArray {
    val rate = 16_000
    val voice = (voiceSeconds * rate).toInt()
    val pcm = ByteArray((silentSeconds * rate + voice) * 2)
    for (i in 0 until voice) {
        val sample = (sin(2 * PI * 200.0 * i / rate) * amplitude * 32767).toInt()
        val at = (silentSeconds * rate + i) * 2
        pcm[at] = (sample and 0xFF).toByte()
        pcm[at + 1] = (sample shr 8).toByte()
    }
    return com.aigame.audio.wavOf(pcm, rate)
}

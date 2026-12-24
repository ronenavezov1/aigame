package com.aigame

import com.aigame.objects.Address
import com.aigame.objects.Player
import com.aigame.repository.MemoryRepository
import com.aigame.repository.VoiceprintRepository
import com.aigame.state.AppStateManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceprintRepositoryTest {

    private val appStateManager = AppStateManager()
    // מה ש-RecordingProcess עושה: הטביעה מהאיתחול נשמרת על השחקן.
    private val memory = MemoryRepository(appStateManager, InMemoryMemoryStore())

    // שלושה קולות: רוני (1), דנה (2), ומישהו שלא עשה איתחול (3).
    private val recognizer = FakeRecognizer(
        mapOf(
            1.toByte() to floatArrayOf(1f, 0f, 0f),
            2.toByte() to floatArrayOf(0f, 1f, 0f),
            3.toByte() to floatArrayOf(0.3f, 0.3f, 0.9f),
        )
    )
    private val voices = VoiceprintRepository(appStateManager, recognizer)

    init {
        appStateManager.updateHostMemory { it.copy(players = listOf("רוני", "דנה", "אורן").associateWith(::Player)) }
    }

    private fun enroll(name: String, who: Int, voices: VoiceprintRepository = this.voices) {
        voices.startEnrollment(name)
        voices.enroll(recording(who))?.let { memory.setVoiceprint(it.name, it.vector) }
    }

    private fun voiceprintOf(name: String) = appStateManager.hostMemoryState.value.player(name)?.voiceprint

    @Test
    fun `players who did the setup are recognized - a stranger is not`() {
        enroll("רוני", 1)
        enroll("דנה", 2)

        assertEquals("רוני", voices.identify(recording(1, seconds = 1))?.name)
        assertEquals("דנה", voices.identify(recording(2, seconds = 1))?.name)
        assertNull(voices.identify(recording(3, seconds = 1)))
    }

    @Test
    fun `two similar voices - the guess says who else it might be`() {
        val similar = FakeRecognizer(
            mapOf(1.toByte() to floatArrayOf(1f, 0f, 0f), 4.toByte() to floatArrayOf(0.95f, 0.31f, 0f))
        )
        val close = VoiceprintRepository(appStateManager, similar)
        enroll("רוני", 1, close)
        enroll("אורן", 4, close)

        val guess = close.identify(recording(1, seconds = 1))
        assertEquals("רוני", guess?.name)
        assertEquals("אורן", guess?.maybe)
    }

    /** "היי, הגעתי" — בלי שם: הקול אומר מי זה, גם כשהוא עוד מסומן שלא פה. */
    @Test
    fun `someone marked away is recognized when nobody here sounds like him`() {
        enroll("רוני", 1)
        enroll("דנה", 2)
        memory.setPresent("רוני", false)

        assertEquals("רוני", voices.identify(recording(1, seconds = 1))?.name)
        assertEquals("דנה", voices.identify(recording(2, seconds = 1))?.name)
        assertNull(voices.identify(recording(3, seconds = 1)))
    }

    /** זיהוי של שני קולות: של רוני, שמסומן שלא פה, ושל אורן, שפה. הדמיון של ההקלטה לכל אחד — [away] ו-[here]. */
    private fun guess(away: Float, here: Float): Pair<String?, String?> {
        // שלושה צירים: רוני, אורן, והשאר. ההקלטה (5) — בזווית שנותנת בדיוק את שני הדמיונות.
        val rest = kotlin.math.sqrt(1 - away * away - here * here)
        val angled = FakeRecognizer(
            mapOf(1.toByte() to floatArrayOf(1f, 0f, 0f), 2.toByte() to floatArrayOf(0f, 1f, 0f), 5.toByte() to floatArrayOf(away, here, rest))
        )
        val voices = VoiceprintRepository(appStateManager, angled)
        memory.setPresent("רוני", true)
        enroll("רוני", 1, voices)
        enroll("אורן", 2, voices)
        memory.setPresent("רוני", false)
        return voices.identify(recording(5, seconds = 1)).let { it?.name to it?.maybe }
    }

    /** מי שפה מקבל יתרון קטן — אבל לא כשהקול של מי שלא פה דומה בהרבה יותר, ותמיד אומרים כשזה קרוב. */
    @Test
    fun `someone here comes first, unless the voice of someone away is much closer`() {
        assertEquals("אורן" to "רוני", guess(away = 0.65f, here = 0.6f)) // קצת יותר דומה למי שלא פה
        assertEquals("רוני" to null, guess(away = 0.8f, here = 0.52f)) // הרבה יותר
        assertEquals("אורן" to null, guess(away = 0.6f, here = 0.65f))
        assertEquals("רוני" to "אורן", guess(away = 0.51f, here = 0.49f)) // רק הוא עבר את הסף — אבל בקושי
        assertEquals(null to null, guess(away = 0.45f, here = 0.4f))
    }

    @Test
    fun `an unknown woman's voice is the only woman here without a voiceprint`() {
        // רוני עשה איתחול, קרן לא רצתה. WAV אמיתי מתחיל ב-'R' — קול שלא דומה לאף אחד.
        val unknown = FakeRecognizer(mapOf(1.toByte() to floatArrayOf(1f, 0f, 0f), 'R'.code.toByte() to floatArrayOf(0.3f, 0.3f, 0.9f)))
        val voices = VoiceprintRepository(appStateManager, unknown)
        appStateManager.updateHostMemory {
            it.copy(players = mapOf("רוני" to Player("רוני", address = Address.MALE), "קרן" to Player("קרן", address = Address.FEMALE)))
        }
        enroll("רוני", 1, voices)

        val woman = voices.identify(voiceLike(210.0))
        assertEquals("קרן", woman?.name)
        assertEquals(Address.FEMALE, woman?.byVoice)
        // קול של גבר שלא זוהה — כל הגברים פה כבר רשומים, אז אין את מי לנחש.
        assertNull(voices.identify(voiceLike(120.0)))
    }

    @Test
    fun `a short setup recording is refused - and he can try again`() {
        voices.startEnrollment("רוני")
        voices.enroll(recording(1, seconds = 2))

        val state = appStateManager.voiceprintState.value
        assertEquals("רוני", state.enrolling)
        assertNotNull(state.problem)
        assertNull(voiceprintOf("רוני"))
    }

    @Test
    fun `a saturated setup recording is refused - it would look like everyone`() {
        voices.startEnrollment("רוני")
        voices.enroll(voiceLike(150.0, seconds = 5.0, volume = 4.0))

        val state = appStateManager.voiceprintState.value
        assertEquals("רוני", state.enrolling)
        assertNotNull(state.problem)
        assertNull(voiceprintOf("רוני"))
    }

    @Test
    fun `setup again replaces the old voiceprint - cancel keeps it`() {
        enroll("רוני", 1)
        voices.startEnrollment("רוני")
        voices.cancelEnrollment()
        assertEquals(listOf(1f, 0f, 0f), voiceprintOf("רוני"))

        enroll("רוני", 2) // מיקרופון חדש
        assertEquals(listOf(0f, 1f, 0f), voiceprintOf("רוני"))
    }
}

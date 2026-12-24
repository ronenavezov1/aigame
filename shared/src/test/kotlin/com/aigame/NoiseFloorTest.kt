package com.aigame

import com.aigame.audio.NoiseFloor
import com.aigame.objects.CallTiming
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** הרעש של החדר: הרמה השקטה יחסית של השניות האחרונות (לפי מתי הוקלט כל קטע), לא הממוצע. */
class NoiseFloorTest {

    private val noise = NoiseFloor()

    // מתי הוקלט הקטע הבא.
    private var clock = 0L

    /** [ms] מילי-שניות של החדר ב-RMS [rms]: קטע של 50ms כל 50ms, כמו מהמיקרופון. */
    private fun room(rms: Double, ms: Int) {
        repeat(ms / 50) {
            noise.add(clock, rms)
            clock += 50
        }
    }

    @Test
    fun `a short laugh does not raise the noise`() {
        room(0.01, ms = 10_000)
        room(0.5, ms = 500) // חצי שנייה של צחוק

        assertTrue(noise.level() < 0.02, "רעש: ${noise.level()}")
    }

    @Test
    fun `the noise follows the room - only the last seconds count`() {
        room(0.01, ms = 10_000)
        room(0.1, ms = 10_000) // עשר שניות שהחדר רועש יותר

        assertEquals(0.1, noise.level())
    }

    @Test
    fun `after a pause in the room pieces - old levels no longer count`() {
        room(0.01, ms = 10_000)
        // דקה בלי קטעים של החדר — הוא דיבר, הייתה קריאה, הכפתור הוחזק — והחדר בינתיים התמלא.
        clock += 60_000
        room(0.1, ms = 1_000)

        assertEquals(0.1, noise.level())
    }

    @Test
    fun `before anything is heard - the default noise`() {
        assertEquals(CallTiming.DEFAULT_NOISE, NoiseFloor().level())
    }

    @Test
    fun `a silent room - not below the minimum`() {
        room(0.0, ms = 10_000)

        assertEquals(CallTiming.MIN_NOISE, noise.level())
    }
}

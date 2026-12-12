package com.aigame

import com.aigame.audio.loudFrames
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** הסינון של החדר: לא ממוצע של כל הדקה — כמה מסגרות של 50ms יש בהן דיבור. */
class LoudnessTest {

    @Test
    fun `one second of speech in a silent minute is enough`() {
        val minute = roomChunk(silentSeconds = 59, voiceSeconds = 1.0, amplitude = 0.05)

        assertTrue(loudFrames(minute) >= 20, "מסגרות: ${loudFrames(minute)}")
        assertEquals(0, loudFrames(roomChunk(silentSeconds = 60)))
    }

    @Test
    fun `exactly the frames with speech are counted`() {
        // שנייה = 20 מסגרות של 50ms, והדיבור מתחיל בדיוק בגבול של מסגרת.
        assertEquals(20, loudFrames(roomChunk(silentSeconds = 59, voiceSeconds = 1.0, amplitude = 0.05)))
    }

    /**
     * הסף הוא על העוצמה הממוצעת של המסגרת (RMS), לא על השיא. גל של 0.013: שיא מעל
     * 0.01, ממוצע 0.0092 — שקט. ההקלטה עוברת את האפס, אז גם דגימה שלילית שנקראת
     * לא נכון (בלי סימן) — יוצאת כאן רועשת.
     */
    @Test
    fun `the threshold is on the frame's average, not its peak`() {
        assertEquals(0, loudFrames(roomChunk(silentSeconds = 0, voiceSeconds = 1.0, amplitude = 0.013)))
        assertEquals(20, loudFrames(roomChunk(silentSeconds = 0, voiceSeconds = 1.0, amplitude = 0.016)))
    }

    @Test
    fun `half a frame at the end is not counted`() {
        // 75ms של דיבור: מסגרת שלמה ועוד חצי.
        assertEquals(1, loudFrames(roomChunk(silentSeconds = 0, voiceSeconds = 0.075, amplitude = 0.05)))
    }

    @Test
    fun `a wav with an extra chunk before the data`() {
        val plain = roomChunk(silentSeconds = 1, voiceSeconds = 1.0, amplitude = 0.05)
        // chunk בשם LIST של 10 בתים, אחרי fmt (12 בתי RIFF + 24 בתי fmt) — כמו שחלק מהכלים כותבים.
        val list = ByteBuffer.allocate(18).order(ByteOrder.LITTLE_ENDIAN).put("LIST".toByteArray()).putInt(10).put(ByteArray(10)).array()
        val withList = plain.copyOfRange(0, 36) + list + plain.copyOfRange(36, plain.size)

        assertEquals(20, loudFrames(withList))
    }
}

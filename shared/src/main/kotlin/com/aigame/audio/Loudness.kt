package com.aigame.audio

// ============================================================
//  כמה דיבור יש בהקלטה — בשביל הסינון של החדר. לא הממוצע של כל הדקה:
//  משפט אחד בתוך דקה שקטה, או אנשים במרחק 2–3 מטר, יוצאים בממוצע נמוך.
//  במקום זה — מסגרות קצרות, וכמה מהן עברו סף.
//
//  ישר מהבתים, בלי pcmSamples ובלי קריאה לפונקציה על כל דגימה: זה רץ על כל
//  דקה של החדר (960 אלף דגימות), ובאנדרואיד עם דיבאגר מחובר כל קריאה כזאת
//  יקרה — ההמרה לבדה לקחה שם כ-10 שניות CPU לדקה.
// ============================================================

/** כמה מסגרות של [frameMs] שהעוצמה שלהן (RMS, 0..1) מעל [threshold]. WAV מונו 16 ביט. */
fun loudFrames(wav: ByteArray, frameMs: Int = 50, threshold: Double = 0.01): Int {
    val pcm = pcmData(wav)
    val frame = (pcm.rate * frameMs / 1000).coerceAtLeast(1)
    // RMS מעל הסף ⇔ סכום הריבועים של הדגימות הגולמיות מעל סף² × 32768² × מספר הדגימות.
    val limit = threshold * threshold * 32768.0 * 32768.0 * frame
    var loud = 0
    var at = pcm.from
    while (at + 2 * frame <= pcm.to) {
        val end = at + 2 * frame
        var sum = 0L
        while (at < end) {
            val sample = (wav[at].toInt() and 0xFF) or (wav[at + 1].toInt() shl 8) // little-endian, עם סימן
            sum += sample * sample
            at += 2
        }
        if (sum > limit) loud++
    }
    return loud
}

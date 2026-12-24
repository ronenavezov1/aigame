package com.aigame.objects

/**
 * קטע של 50ms מהמיקרופון (PCM 16 ביט, 16kHz, מונו), כמו שיצא מ-MicrophoneRepository — לזיהוי, לא להקלטה.
 *
 *   at          מתי הוקלט
 *   take        מספר ההקלטה: חתיכה חדשה של החדר או הקשבה חדשה — מספר חדש
 *   forAnswer   מההקשבה לתשובה, לא מחתיכה של החדר
 *
 * לא data class: מערך משתווה לפי זהות, לא לפי תוכן.
 */
class MicAudio(val pcm: ByteArray, val at: Long, val take: Int, val forAnswer: Boolean)

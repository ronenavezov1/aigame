package com.aigame.objects

/** מה שמעיר את המארח. כל אירוע מטופל לפי הסדר, אחד אחרי השני. */
sealed interface HostEvent {
    /**
     * מישהו דיבר: לחץ על הכפתור, הקליד בפאנל, או ענה בלי ידיים אחרי שקרא לו בשם (heardAnswer).
     * speaker — מה זיהוי הקול חושב. handsFree — נשמע בהקשבה לתשובה, בלי כפתור: אולי בכלל לא דיברו אליו.
     * question — ה-at של שאלה שלו, אם זה נאמר אחרי שהתחיל לשאול אותה. null — לא תשובה לשאלה, גם אם עד שהאירוע
     * מגיע בתור כבר יש אחת: מי שאמר את זה עוד לא שמע אותה.
     */
    data class Heard(
        val text: String,
        val speaker: SpeakerGuess? = null,
        val handsFree: Boolean = false,
        val question: Long? = null,
    ) : HostEvent

    /**
     * מישהו לחץ על הכפתור ודיבר, אבל לא הבנו מה — אין זיהוי דיבור, או שלא זוהה כלום. רק מהכפתור: תשובה בלי ידיים
     * שלא הובנה היא NobodyAnswered.
     */
    data object Misheard : HostEvent

    /** הטיימר האקראי — המארח קם לבד לתת משימה. */
    data object WakeUp : HostEvent

    /** הסוכן המאזין שמע משהו בחדר ששווה תגובה — המארח קם להגיב. */
    data class RoomNoticed(val what: String) : HostEvent

    /** קראו לו בשם. [at] — מתי נשמע השם: הקריאה ב-HostState.call. */
    data class Called(val at: Long) : HostEvent

    /** הקשיב אחרי שקראו לו, ואף אחד לא ענה (או שלא הובן כלום). [at] — הקריאה. */
    data class NobodyAnswered(val at: Long) : HostEvent
}

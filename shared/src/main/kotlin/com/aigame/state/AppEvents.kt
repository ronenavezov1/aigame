package com.aigame.state

import com.aigame.objects.HostEvent
import com.aigame.objects.MicAudio
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

// ============================================================
//  האירועים. גם הם חיים בזיכרון — סוג של מצב — אבל בלי צילום:
//  אירוע שעבר נעלם. מי שרוצה אותו צריך להאזין לפני שהוא נשלח.
//
//    AppEventFlows   לקריאה — האזנה בלבד. זה מה שיוצא החוצה.
//    AppEvents       לכתיבה — addX. רק לרפוזיטורים.
// ============================================================

interface AppEventFlows {
    /** מה שמעיר את המארח — משפט שנשמע, או התעוררות. כל אירוע הוא תור אחד של הסוכן. */
    val hostEvents: SharedFlow<HostEvent>

    /** הכפתור שוחרר עם הקלטה (WAV). RecordingProcess הופך אותה למי אמר ומה. */
    val recordings: SharedFlow<ByteArray>

    /** חתיכה של החדר (WAV) — עד דקה. RoomProcess מסנן ומתמלל. */
    val roomRecordings: SharedFlow<ByteArray>

    /**
     * כל קטע (50ms) בזמן חתיכה של החדר או הקשבה לתשובה, מיד כשהוקלט — לזיהוי השם, ולמתי סיימו לענות.
     * בזמן הכפתור לא יוצא כלום.
     */
    val micAudio: SharedFlow<MicAudio>

    /** ההקשבה לתשובה נגמרה עם הקלטה (WAV) — בלי כפתור. RecordingProcess הופך אותה למי אמר ומה. */
    val answerRecordings: SharedFlow<ByteArray>
}

class AppEvents : AppEventFlows {

    private val _hostEvents = MutableSharedFlow<HostEvent>(
        replay = 0, // אירוע שעבר לא מעניין מי שרק עכשיו התחיל להאזין
        extraBufferCapacity = 50, // אורחים מדברים גם כשהמארח עוד עונה — האירועים מחכים בתור
        // אם בכל זאת התמלא, הישן ביותר נזרק. Called או NobodyAnswered שנזרקו — הקריאה מחכה לרשת הביטחון (2 דקות).
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val hostEvents: SharedFlow<HostEvent> = _hostEvents.asSharedFlow()

    fun addHostEvent(event: HostEvent) {
        _hostEvents.tryEmit(event)
    }

    private val _recordings = MutableSharedFlow<ByteArray>(
        replay = 0, // הקלטה ישנה לא מעניינת מי שרק עכשיו התחיל להאזין
        extraBufferCapacity = 10, // הכפתור נעול בזמן שהקלטה בעיבוד — בפועל מחכה לכל היותר אחת
        onBufferOverflow = BufferOverflow.DROP_OLDEST, // אם בכל זאת התמלא, הישנה ממילא כבר לא רלוונטית
    )
    override val recordings: SharedFlow<ByteArray> = _recordings.asSharedFlow()

    fun addRecording(wav: ByteArray) {
        _recordings.tryEmit(wav)
    }

    private val _roomRecordings = MutableSharedFlow<ByteArray>(
        replay = 0, // חתיכה ישנה לא מעניינת מי שרק עכשיו התחיל להאזין
        extraBufferCapacity = 5, // חתיכה כל דקה, והתמלול לוקח שניות — בפועל מחכה לכל היותר אחת
        // אם בכל זאת התמלא: מותר לאבד דקה של החדר (בניגוד להקלטה של הכפתור, שמישהו מחכה לתשובה עליה)
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val roomRecordings: SharedFlow<ByteArray> = _roomRecordings.asSharedFlow()

    fun addRoomRecording(wav: ByteArray) {
        _roomRecordings.tryEmit(wav)
    }

    private val _micAudio = MutableSharedFlow<MicAudio>(
        replay = 0, // קטע שעבר לא מעניין מי שרק עכשיו התחיל להאזין — הזיהוי חי בהווה
        extraBufferCapacity = 100, // 20 קטעים בשנייה — כ-5 שניות
        // אם בכל זאת התמלא: מותר לאבד — משמש רק לזיהוי, וההקלטה עצמה נאספת במכשיר ושלמה. במקרה הגרוע
        // פספוס של השם. לחכות (SUSPEND) היה מעכב את התהליכון של המיקרופון — ומאבד קול לכולם.
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val micAudio: SharedFlow<MicAudio> = _micAudio.asSharedFlow()

    fun addMicAudio(audio: MicAudio) {
        _micAudio.tryEmit(audio)
    }

    private val _answerRecordings = MutableSharedFlow<ByteArray>(
        replay = 0, // הקלטה ישנה לא מעניינת מי שרק עכשיו התחיל להאזין
        extraBufferCapacity = 10, // קריאה אחת בכל פעם — בפועל מחכה לכל היותר אחת
        onBufferOverflow = BufferOverflow.DROP_OLDEST, // אם בכל זאת התמלא, הישנה ממילא כבר לא רלוונטית — כמו recordings
    )
    override val answerRecordings: SharedFlow<ByteArray> = _answerRecordings.asSharedFlow()

    fun addAnswerRecording(wav: ByteArray) {
        _answerRecordings.tryEmit(wav)
    }
}

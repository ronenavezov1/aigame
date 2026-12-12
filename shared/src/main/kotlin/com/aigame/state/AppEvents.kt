package com.aigame.state

import com.aigame.objects.HostEvent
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
}

class AppEvents : AppEventFlows {

    private val _hostEvents = MutableSharedFlow<HostEvent>(
        replay = 0, // אירוע שעבר לא מעניין מי שרק עכשיו התחיל להאזין
        extraBufferCapacity = 50, // אורחים מדברים גם כשהמארח עוד עונה — האירועים מחכים בתור
        onBufferOverflow = BufferOverflow.DROP_OLDEST, // אם בכל זאת התמלא, הישן ביותר נזרק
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
}

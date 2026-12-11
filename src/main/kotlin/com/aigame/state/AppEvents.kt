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
//    AppEvents       לכתיבה — addX. רק לרפוזיטורים ולתהליכים.
// ============================================================

interface AppEventFlows {
    /** מה שמעיר את המארח — משפט שנשמע, או התעוררות. כל אירוע הוא תור אחד של הסוכן. */
    val hostEvents: SharedFlow<HostEvent>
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
}

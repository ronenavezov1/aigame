package com.aigame.state

import com.aigame.objects.HeardLine

// ============================================================
//  מה שנשמע בחדר מאז הסבב הקודם של הסוכן המאזין. RAM בלבד — לא נשמר לדיסק:
//  RoomProcess לוקח את זה בכל סבב (takeHeard), ומכבים את ההקשבה — מתרוקן.
// ============================================================

data class RoomState(
    val heard: List<HeardLine> = emptyList(),
)

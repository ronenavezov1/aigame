package com.aigame.objects

// משהו שנשמע בחדר: מתי, ומה (התמלול של חתיכה). חי רק ב-RAM — עד שהסוכן המאזין
// עובר עליו, או שמכבים את ההקשבה. לא נשמר לדיסק.
data class HeardLine(val at: Long, val text: String)

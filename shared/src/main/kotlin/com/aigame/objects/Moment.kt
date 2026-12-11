package com.aigame.objects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// רגע מהערב: מתי, ומה קרה. המארח רואה את הרגעים של הערב ויכול להזכיר אותם
// ("דנה, לפני שעתיים נשבעת שאת כבר לא שותה..."). נשמר ב-moments.json.
@Serializable
data class Moment(
    // מתי — מילישניות מ-1970, כמו ב-party.json. המארח רואה HH:mm.
    @SerialName("שעה") val at: Long,
    // מה קרה, במשפט או שניים.
    @SerialName("מקרה") val what: String,
)

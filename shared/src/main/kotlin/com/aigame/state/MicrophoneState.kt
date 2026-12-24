package com.aigame.state

data class MicrophoneState(
    // מישהו מחזיק את הכפתור עכשיו, והמיקרופון מקליט בשבילו.
    val isListening: Boolean = false,
    // הכפתור שוחרר, וההקלטה הופכת לטקסט ולשם — לפני שהמוח בכלל התחיל.
    val isUnderstanding: Boolean = false,
    // המיקרופון מקליט חתיכה של החדר (RoomProcess). הכפתור גובר עליה.
    val isRecordingRoom: Boolean = false,
    // המיקרופון מקליט את התשובה, אחרי שקראו למארח בשם — בלי כפתור. הכפתור גובר גם עליה.
    val isAnswering: Boolean = false,
    // העוצמה עכשיו, 0..1 — בזמן שהכפתור מקליט, או התשובה: הטבעת סביב הפרצוף והפס באיתחול. לא בזמן החדר.
    val level: Float = 0f,
)

package com.aigame.state

data class MicrophoneState(
    // מישהו מחזיק את הכפתור עכשיו, והמיקרופון מקליט בשבילו.
    val isListening: Boolean = false,
    // הכפתור שוחרר, וההקלטה הופכת לטקסט ולשם — לפני שהמוח בכלל התחיל.
    val isUnderstanding: Boolean = false,
    // המיקרופון מקליט חתיכה של החדר (RoomProcess). הכפתור גובר עליה.
    val isRecordingRoom: Boolean = false,
    // העוצמה עכשיו, 0..1 — רק בזמן שהכפתור מקליט: הטבעת סביב הפרצוף והפס באיתחול.
    val level: Float = 0f,
)

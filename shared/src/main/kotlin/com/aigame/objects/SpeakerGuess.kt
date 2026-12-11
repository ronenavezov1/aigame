package com.aigame.objects

// מה זיהוי הקול חושב: מי מדבר, וכמה הטביעות דומות (0..1).
// maybe — שחקן שהקול שלו קרוב מדי, כך שאולי זה בכלל הוא.
// byVoice — ניחוש בדרך השלילה: הקול לא מוכר, אבל הוא של אישה (או גבר), ורק
// שחקן אחד כזה נמצא פה בלי טביעת קול. score אז לא רלוונטי.
data class SpeakerGuess(
    val name: String,
    val score: Float,
    val maybe: String? = null,
    val byVoice: Address? = null,
)

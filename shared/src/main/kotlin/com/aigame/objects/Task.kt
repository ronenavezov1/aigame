package com.aigame.objects

// משימה שהסוכן נותן — גם קנס. נרשמת אצל כל שחקן שקיבל אותה (players.json),
// ואין רשימת משימות נפרדת. מרגע שנרשמה היא נחשבת בוצעה: לא נדע אם באמת, והיא לא חוב —
// היא זיכרון של הערב, בשביל העקיצות של המארח.
data class Task(
    val players: List<String>,
    val text: String,
)

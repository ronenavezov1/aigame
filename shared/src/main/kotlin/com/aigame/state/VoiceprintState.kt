package com.aigame.state

// מה שקורה עכשיו באיתחול קול. הטביעות עצמן — בתוך השחקנים (Player.voiceprint).
data class VoiceprintState(
    // מי מקריא עכשיו את טקסט האיתחול. null = אף אחד — הקלטות הולכות למארח.
    val enrolling: String? = null,
    // מה השתבש באיתחול האחרון — המסך מציג. null = הכל בסדר.
    val problem: String? = null,
)

package com.aigame.state

import kotlinx.coroutines.flow.StateFlow

// ============================================================
//  הצד לקריאה של מקור האמת — מה שהרפוזיטורי חושף החוצה.
//  מכל state: צילום (.value) או האזנה (collect). מאירועים: האזנה בלבד.
//  את הצד לכתיבה (updateX) רואים רק רפוזיטורים — AppStateManager. תהליכים מקבלים
//  רק את הצד הזה: מאזינים, ומשנים דרך רפוזיטורי.
// ============================================================

interface AppStates {
    val hostMemoryState: StateFlow<HostMemoryState>
    val hostState: StateFlow<HostState>
    val microphoneState: StateFlow<MicrophoneState>
    val voiceprintState: StateFlow<VoiceprintState>
    val roomState: StateFlow<RoomState>
    val environmentState: StateFlow<EnvironmentState>
    val events: AppEventFlows
}

package com.aigame.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// ============================================================
//  מקור האמת היחיד — מופע אחד.
//  הצד לקריאה הוא AppStates; כאן גם הצד לכתיבה: updateX.
// ============================================================

class AppStateManager : AppStates {

    private val _hostMemoryState = MutableStateFlow(HostMemoryState())
    override val hostMemoryState: StateFlow<HostMemoryState> = _hostMemoryState.asStateFlow()

    fun updateHostMemory(updater: (HostMemoryState) -> HostMemoryState) {
        _hostMemoryState.update(updater)
    }

    private val _hostState = MutableStateFlow(HostState())
    override val hostState: StateFlow<HostState> = _hostState.asStateFlow()

    fun updateHost(updater: (HostState) -> HostState) {
        _hostState.update(updater)
    }

    private val _microphoneState = MutableStateFlow(MicrophoneState())
    override val microphoneState: StateFlow<MicrophoneState> = _microphoneState.asStateFlow()

    fun updateMicrophone(updater: (MicrophoneState) -> MicrophoneState) {
        _microphoneState.update(updater)
    }

    private val _voiceprintState = MutableStateFlow(VoiceprintState())
    override val voiceprintState: StateFlow<VoiceprintState> = _voiceprintState.asStateFlow()

    fun updateVoiceprint(updater: (VoiceprintState) -> VoiceprintState) {
        _voiceprintState.update(updater)
    }

    private val _roomState = MutableStateFlow(RoomState())
    override val roomState: StateFlow<RoomState> = _roomState.asStateFlow()

    fun updateRoom(updater: (RoomState) -> RoomState) {
        _roomState.update(updater)
    }

    private val _environmentState = MutableStateFlow(EnvironmentState())
    override val environmentState: StateFlow<EnvironmentState> = _environmentState.asStateFlow()

    fun updateEnvironment(updater: (EnvironmentState) -> EnvironmentState) {
        _environmentState.update(updater)
    }

    // האירועים — במחלקה משלהם. כאן רק הצד לכתיבה שלהם.
    override val events = AppEvents()
}

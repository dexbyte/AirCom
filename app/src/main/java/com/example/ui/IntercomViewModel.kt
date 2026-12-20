package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.model.AudioLevelSnapshot
import com.example.model.AudioRoute
import com.example.model.ChannelRoom
import com.example.model.DiscoveredPeer
import com.example.model.DiscoveryDiagnostics
import com.example.model.IntercomSessionState
import com.example.model.PermissionSummary
import com.example.model.TalkMode
import com.example.model.UserPreferences
import com.example.service.IntercomController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class IntercomViewModel(application: Application) : AndroidViewModel(application) {
  private val controller = IntercomController.getInstance(application)

  val peers: StateFlow<List<DiscoveredPeer>> = controller.discoveredPeers
  val channels: StateFlow<List<ChannelRoom>> = controller.channels
  val sessionState: StateFlow<IntercomSessionState> = controller.sessionState
  val audioLevels: StateFlow<AudioLevelSnapshot> = controller.audioLevels
  val diagnostics: StateFlow<DiscoveryDiagnostics> = controller.diagnostics
  val preferences: StateFlow<UserPreferences> = controller.preferences
  val permissions: StateFlow<PermissionSummary> = controller.permissions

  private val _isSessionDeckExpanded = MutableStateFlow(false)
  val isSessionDeckExpanded: StateFlow<Boolean> = _isSessionDeckExpanded.asStateFlow()

  init {
    controller.refreshPermissionsAndStart()
    viewModelScope.launch {
      sessionState.collect { state ->
        if (state is IntercomSessionState.ActiveDirect ||
            state is IntercomSessionState.ActiveChannel ||
            state is IntercomSessionState.RingingOutgoing ||
            state is IntercomSessionState.LinkingP2p
        ) {
          _isSessionDeckExpanded.value = true
        } else if (state is IntercomSessionState.Idle) {
          _isSessionDeckExpanded.value = false
        }
      }
    }
  }

  fun onPermissionsUpdated() {
    controller.refreshPermissionsAndStart()
  }

  fun refreshDiscovery() {
    controller.refreshDiscovery()
  }

  fun callPeer(peer: DiscoveredPeer) {
    controller.initiateDirectCall(peer)
  }

  fun linkWifiDirectPeer(peer: DiscoveredPeer) {
    controller.linkWifiDirectPeer(peer)
  }

  fun acceptIncomingCall() {
    controller.acceptIncomingCall()
  }

  fun declineIncomingCall() {
    controller.declineIncomingCall()
  }

  fun joinChannel(channelName: String) {
    controller.joinChannel(channelName)
  }

  fun createAndJoinChannel(channelName: String) {
    viewModelScope.launch {
      controller.preferencesRepository.addCustomChannel(channelName)
      controller.joinChannel(channelName)
    }
  }

  fun removeCustomChannel(channelName: String) {
    viewModelScope.launch { controller.preferencesRepository.removeCustomChannel(channelName) }
  }

  fun setSessionDeckExpanded(expanded: Boolean) {
    _isSessionDeckExpanded.value = expanded
  }

  fun setTalkMode(mode: TalkMode) {
    controller.setTalkMode(mode)
  }

  fun setPushToTalkPressed(pressed: Boolean) {
    controller.setPushToTalkPressed(pressed)
  }

  fun toggleMute() {
    controller.toggleMute()
  }

  fun toggleSpeakerphone() {
    controller.toggleSpeakerphone()
  }

  fun selectAudioRoute(route: AudioRoute) {
    controller.selectAudioRoute(route)
  }

  fun endSession() {
    controller.endSession()
  }

  fun updateCallsign(callsign: String) {
    viewModelScope.launch { controller.preferencesRepository.updateCallsign(callsign) }
  }

  fun updateDefaultTalkMode(mode: TalkMode) {
    viewModelScope.launch { controller.preferencesRepository.updateDefaultTalkMode(mode) }
  }

  fun updateSpeakerphoneDefault(enabled: Boolean) {
    viewModelScope.launch { controller.preferencesRepository.updateSpeakerphoneDefault(enabled) }
  }

  fun updateRogerBeepEnabled(enabled: Boolean) {
    viewModelScope.launch { controller.preferencesRepository.updateRogerBeepEnabled(enabled) }
  }

  fun updateAutoAnswerDirect(enabled: Boolean) {
    viewModelScope.launch { controller.preferencesRepository.updateAutoAnswerDirect(enabled) }
  }

  fun updateNoiseCancellationEnabled(enabled: Boolean) {
    viewModelScope.launch {
      controller.preferencesRepository.updateNoiseCancellationEnabled(enabled)
    }
  }

  fun updateWindFilterEnabled(enabled: Boolean) {
    viewModelScope.launch { controller.preferencesRepository.updateWindFilterEnabled(enabled) }
  }

  fun updateVoiceEnhancementEnabled(enabled: Boolean) {
    viewModelScope.launch {
      controller.preferencesRepository.updateVoiceEnhancementEnabled(enabled)
    }
  }

  fun updateMdnsEnabled(enabled: Boolean) {
    viewModelScope.launch { controller.preferencesRepository.updateMdnsEnabled(enabled) }
  }

  fun updateWifiDirectEnabled(enabled: Boolean) {
    viewModelScope.launch { controller.preferencesRepository.updateWifiDirectEnabled(enabled) }
  }
}

package com.example.model

enum class TransportType {
  LAN_MDNS,
  WIFI_DIRECT,
  DUAL,
}

enum class TalkMode {
  PUSH_TO_TALK,
  HANDS_FREE,
}

data class DiscoveredPeer(
  val peerId: String,
  val callsign: String,
  val hostAddress: String? = null,
  val controlPort: Int = DEFAULT_CONTROL_PORT,
  val audioPort: Int = DEFAULT_AUDIO_PORT,
  val p2pDeviceAddress: String? = null,
  val p2pConnected: Boolean = false,
  val transport: TransportType = TransportType.LAN_MDNS,
  val activeChannel: String? = null,
  val lastSeenMs: Long = System.currentTimeMillis(),
  val isSpeaking: Boolean = false,
) {
  val hasIpRoute: Boolean
    get() = !hostAddress.isNullOrBlank()

  companion object {
    const val DEFAULT_CONTROL_PORT = 45678
    const val DEFAULT_AUDIO_PORT = 45679
  }
}

data class ChannelRoom(
  val name: String,
  val isPreset: Boolean = false,
  val activePeers: List<DiscoveredPeer> = emptyList(),
  val isJoined: Boolean = false,
)

enum class AudioRoute {
  BLUETOOTH,
  WIRED_HEADSET,
  EARPIECE,
  SPEAKER,
}

data class AudioRouteState(
  val activeRoute: AudioRoute = AudioRoute.SPEAKER,
  val availableRoutes: List<AudioRoute> = listOf(AudioRoute.SPEAKER, AudioRoute.EARPIECE),
  val bluetoothDeviceName: String? = null,
)

data class AudioLevelSnapshot(
  val localLevel: Float = 0f,
  val remoteLevel: Float = 0f,
  val activeSpeakerCallsigns: List<String> = emptyList(),
)

sealed interface IntercomSessionState {
  data object Idle : IntercomSessionState

  data class LinkingP2p(
    val peer: DiscoveredPeer,
  ) : IntercomSessionState

  data class RingingOutgoing(
    val peer: DiscoveredPeer,
  ) : IntercomSessionState

  data class RingingIncoming(
    val peer: DiscoveredPeer,
  ) : IntercomSessionState

  data class ActiveDirect(
    val peer: DiscoveredPeer,
    val talkMode: TalkMode,
    val isTransmitting: Boolean,
    val isMuted: Boolean,
    val audioRoute: AudioRoute,
    val availableAudioRoutes: List<AudioRoute> = listOf(AudioRoute.SPEAKER, AudioRoute.EARPIECE),
    val bluetoothDeviceName: String? = null,
    val remoteSpeaking: Boolean,
    val startedAtMs: Long,
  ) : IntercomSessionState {
    val speakerOn: Boolean
      get() = audioRoute == AudioRoute.SPEAKER
  }

  data class ActiveChannel(
    val channelName: String,
    val participants: List<DiscoveredPeer>,
    val talkMode: TalkMode,
    val isTransmitting: Boolean,
    val isMuted: Boolean,
    val audioRoute: AudioRoute,
    val availableAudioRoutes: List<AudioRoute> = listOf(AudioRoute.SPEAKER, AudioRoute.EARPIECE),
    val bluetoothDeviceName: String? = null,
    val activeSpeakers: List<String>,
    val startedAtMs: Long,
  ) : IntercomSessionState {
    val speakerOn: Boolean
      get() = audioRoute == AudioRoute.SPEAKER
  }
}

data class DiscoveryDiagnostics(
  val mdnsActive: Boolean = false,
  val mdnsRegistered: Boolean = false,
  val wifiDirectSupported: Boolean = false,
  val wifiDirectEnabled: Boolean = false,
  val wifiDirectDiscovering: Boolean = false,
  val p2pGroupFormed: Boolean = false,
  val isP2pGroupOwner: Boolean = false,
  val p2pGroupOwnerIp: String? = null,
  val localWifiIp: String? = null,
  val statusMessage: String = "Ready",
)

data class UserPreferences(
  val deviceId: String = "",
  val callsign: String = "",
  val defaultTalkMode: TalkMode = TalkMode.PUSH_TO_TALK,
  val speakerphoneDefault: Boolean = true,
  val rogerBeepEnabled: Boolean = true,
  val autoAnswerDirect: Boolean = false,
  val noiseCancellationEnabled: Boolean = true,
  val windFilterEnabled: Boolean = true,
  val voiceEnhancementEnabled: Boolean = true,
  val mdnsEnabled: Boolean = true,
  val wifiDirectEnabled: Boolean = true,
  val customChannels: List<String> = emptyList(),
)

data class PermissionSummary(
  val hasMicrophone: Boolean = false,
  val hasNearbyWifi: Boolean = false,
  val hasNotifications: Boolean = true,
) {
  val allCoreGranted: Boolean
    get() = hasMicrophone && hasNearbyWifi
}

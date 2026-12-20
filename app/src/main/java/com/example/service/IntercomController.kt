package com.example.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.audio.AudioDspConfig
import com.example.audio.RealTimeAudioEngine
import com.example.data.UserPreferencesRepository
import com.example.model.AudioLevelSnapshot
import com.example.model.AudioRoute
import com.example.model.AudioRouteState
import com.example.model.ChannelRoom
import com.example.model.DiscoveredPeer
import com.example.model.DiscoveryDiagnostics
import com.example.model.IntercomSessionState
import com.example.model.PermissionSummary
import com.example.model.TalkMode
import com.example.model.TransportType
import com.example.model.UserPreferences
import com.example.network.ControlProtocol
import com.example.network.PeerDiscoveryCoordinator
import com.example.network.SessionTransportManager
import com.example.network.WifiDirectConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Shared application-scoped intercom engine bridging Compose ViewModel and IntercomForegroundService.
 */
class IntercomController private constructor(private val appContext: Context) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  val preferencesRepository = UserPreferencesRepository(appContext)

  private val _preferences = MutableStateFlow(UserPreferences())
  val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

  private val _permissions = MutableStateFlow(PermissionSummary())
  val permissions: StateFlow<PermissionSummary> = _permissions.asStateFlow()

  private val _sessionState = MutableStateFlow<IntercomSessionState>(IntercomSessionState.Idle)
  val sessionState: StateFlow<IntercomSessionState> = _sessionState.asStateFlow()

  private val audioEngine = RealTimeAudioEngine(appContext, scope)
  val audioLevels: StateFlow<AudioLevelSnapshot> = audioEngine.audioLevels
  val audioRouteState: StateFlow<AudioRouteState> = audioEngine.audioRouteState

  private val discoveryCoordinator: PeerDiscoveryCoordinator =
    PeerDiscoveryCoordinator(appContext, scope) { connState ->
      handleWifiDirectGroupUpdate(connState)
    }

  private val transportManager: SessionTransportManager =
    SessionTransportManager(
      scope = scope,
      onControlMessage = { msg, ip -> handleIncomingControlMessage(msg, ip) },
      onAudioPacket = { packet, ip -> handleIncomingAudioPacket(packet, ip) },
    )

  val discoveredPeers: StateFlow<List<DiscoveredPeer>> = discoveryCoordinator.peers
  val diagnostics: StateFlow<DiscoveryDiagnostics> = discoveryCoordinator.diagnostics

  val channels: StateFlow<List<ChannelRoom>> =
    combine(discoveredPeers, preferences, sessionState) { peers, prefs, session ->
        val allNames =
          (UserPreferencesRepository.PRESET_CHANNELS + prefs.customChannels).distinct()
        val activeChannelName = (session as? IntercomSessionState.ActiveChannel)?.channelName
        allNames.map { name ->
          val members = peers.filter { it.activeChannel.equals(name, ignoreCase = true) }
          ChannelRoom(
            name = name,
            isPreset = name in UserPreferencesRepository.PRESET_CHANNELS,
            activePeers = members,
            isJoined = activeChannelName.equals(name, ignoreCase = true),
          )
        }
      }
      .stateIn(scope, SharingStarted.Eagerly, emptyList())

  private var pendingDirectCallPeerId: String? = null
  private var outgoingRingTimeoutJob: Job? = null
  private var startedDiscovery = false

  init {
    scope.launch {
      val id = preferencesRepository.ensureDeviceId()
      preferencesRepository.preferencesFlow.collect { prefs ->
        val effective = if (prefs.deviceId.isBlank()) prefs.copy(deviceId = id) else prefs
        _preferences.value = effective
        audioEngine.updateDspConfig(
          AudioDspConfig(
            noiseCancellationEnabled = effective.noiseCancellationEnabled,
            windFilterEnabled = effective.windFilterEnabled,
            voiceEnhancementEnabled = effective.voiceEnhancementEnabled,
          )
        )
        if (startedDiscovery) {
          discoveryCoordinator.updateSettings(
            deviceId = effective.deviceId,
            callsign = effective.callsign,
            activeChannel = currentActiveChannelName(),
            enableMdns = effective.mdnsEnabled,
            enableWifiDirect = effective.wifiDirectEnabled,
          )
        }
      }
    }

    // Keep channel participant list fresh in ActiveChannel state
    scope.launch {
      discoveredPeers.collect { peers ->
        val current = _sessionState.value
        if (current is IntercomSessionState.ActiveChannel) {
          val matching =
            peers.filter { it.activeChannel.equals(current.channelName, ignoreCase = true) }
          _sessionState.value =
            current.copy(
              participants = matching,
              activeSpeakers = audioLevels.value.activeSpeakerCallsigns,
            )
        } else if (current is IntercomSessionState.ActiveDirect) {
          val updatedPeer = peers.firstOrNull { it.peerId == current.peer.peerId }
          if (updatedPeer != null && updatedPeer != current.peer) {
            _sessionState.value = current.copy(peer = updatedPeer)
          }
        }
      }
    }

    scope.launch {
      audioLevels.collect { levels ->
        val current = _sessionState.value
        if (current is IntercomSessionState.ActiveDirect) {
          val remoteSpeaking = levels.remoteLevel > 0.04f
          if (current.remoteSpeaking != remoteSpeaking) {
            _sessionState.value = current.copy(remoteSpeaking = remoteSpeaking)
          }
        } else if (current is IntercomSessionState.ActiveChannel) {
          if (current.activeSpeakers != levels.activeSpeakerCallsigns) {
            _sessionState.value = current.copy(activeSpeakers = levels.activeSpeakerCallsigns)
          }
        }
      }
    }

    scope.launch {
      audioRouteState.collect { route ->
        if (syncSessionAudioRoute(route)) {
          updateServiceNotification()
        }
      }
    }
  }

  fun refreshPermissionsAndStart() {
    val mic =
      ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val nearbyWifi =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.NEARBY_WIFI_DEVICES) ==
          PackageManager.PERMISSION_GRANTED
      } else {
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
          PackageManager.PERMISSION_GRANTED
      }
    val notifications =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      } else {
        true
      }

    _permissions.value =
      PermissionSummary(
        hasMicrophone = mic,
        hasNearbyWifi = nearbyWifi,
        hasNotifications = notifications,
      )

    if (nearbyWifi && !startedDiscovery) {
      startRadioInfrastructure()
    }
  }

  fun startRadioInfrastructure() {
    scope.launch {
      val id = preferencesRepository.ensureDeviceId()
      val prefs = _preferences.value.let { if (it.deviceId.isBlank()) it.copy(deviceId = id) else it }
      _preferences.value = prefs
      transportManager.startServers()
      discoveryCoordinator.start(
        deviceId = prefs.deviceId,
        callsign = prefs.callsign,
        activeChannel = currentActiveChannelName(),
        enableMdns = prefs.mdnsEnabled,
        enableWifiDirect = prefs.wifiDirectEnabled,
      )
      startedDiscovery = true
    }
  }

  fun refreshDiscovery() {
    if (!startedDiscovery) {
      refreshPermissionsAndStart()
    } else {
      discoveryCoordinator.refreshAll()
    }
  }

  fun initiateDirectCall(peer: DiscoveredPeer) {
    if (!_permissions.value.hasMicrophone) return
    val targetIp = peer.hostAddress
    if (targetIp.isNullOrBlank()) {
      val p2pMac = peer.p2pDeviceAddress ?: return
      pendingDirectCallPeerId = peer.peerId
      _sessionState.value = IntercomSessionState.LinkingP2p(peer)
      discoveryCoordinator.connectWifiDirect(p2pMac) { initiated ->
        if (!initiated) {
          pendingDirectCallPeerId = null
          _sessionState.value = IntercomSessionState.Idle
        }
      }
      return
    }

    sendCallInvite(peer, targetIp)
  }

  fun linkWifiDirectPeer(peer: DiscoveredPeer) {
    val p2pMac = peer.p2pDeviceAddress ?: return
    _sessionState.value = IntercomSessionState.LinkingP2p(peer)
    discoveryCoordinator.connectWifiDirect(p2pMac) { initiated ->
      if (!initiated && _sessionState.value is IntercomSessionState.LinkingP2p) {
        _sessionState.value = IntercomSessionState.Idle
      }
    }
  }

  fun acceptIncomingCall() {
    val incoming = _sessionState.value as? IntercomSessionState.RingingIncoming ?: return
    val ip = incoming.peer.hostAddress ?: return
    val prefs = _preferences.value
    transportManager.sendControlMessage(
      hostAddress = ip,
      port = incoming.peer.controlPort,
      message =
        ControlProtocol.ControlMessage.CallAccept(
          senderId = prefs.deviceId,
          callsign = prefs.callsign,
          audioPort = ControlProtocol.AUDIO_PORT,
        ),
    )
    startActiveDirectSession(incoming.peer)
  }

  fun declineIncomingCall() {
    val incoming = _sessionState.value as? IntercomSessionState.RingingIncoming ?: return
    incoming.peer.hostAddress?.let { ip ->
      transportManager.sendControlMessage(
        hostAddress = ip,
        port = incoming.peer.controlPort,
        message = ControlProtocol.ControlMessage.CallDecline(_preferences.value.deviceId),
      )
    }
    _sessionState.value = IntercomSessionState.Idle
    stopForegroundService()
  }

  fun joinChannel(channelName: String) {
    if (!_permissions.value.hasMicrophone) return
    val cleaned = channelName.trim()
    if (cleaned.isEmpty()) return

    // If currently in direct call, cleanly notify peer first
    (sessionState.value as? IntercomSessionState.ActiveDirect)?.peer?.hostAddress?.let { ip ->
      transportManager.sendControlMessage(
        hostAddress = ip,
        port = ControlProtocol.CONTROL_PORT,
        message = ControlProtocol.ControlMessage.CallEnd(_preferences.value.deviceId),
      )
    }

    val prefs = _preferences.value
    val talkMode = prefs.defaultTalkMode
    val speakerOn = prefs.speakerphoneDefault
    val members =
      discoveredPeers.value.filter { it.activeChannel.equals(cleaned, ignoreCase = true) }

    startAudioEngineForSession(speakerOn, talkMode)
    val route = audioRouteState.value

    _sessionState.value =
      IntercomSessionState.ActiveChannel(
        channelName = cleaned,
        participants = members,
        talkMode = talkMode,
        isTransmitting = talkMode == TalkMode.HANDS_FREE,
        isMuted = false,
        audioRoute = route.activeRoute,
        availableAudioRoutes = route.availableRoutes,
        bluetoothDeviceName = route.bluetoothDeviceName,
        activeSpeakers = emptyList(),
        startedAtMs = System.currentTimeMillis(),
      )

    discoveryCoordinator.updateSettings(
      deviceId = prefs.deviceId,
      callsign = prefs.callsign,
      activeChannel = cleaned,
      enableMdns = prefs.mdnsEnabled,
      enableWifiDirect = prefs.wifiDirectEnabled,
    )
    transportManager.broadcastControlToPeers(
      discoveredPeers.value,
      ControlProtocol.ControlMessage.ChannelUpdate(
        senderId = prefs.deviceId,
        callsign = prefs.callsign,
        channelName = cleaned,
        audioPort = ControlProtocol.AUDIO_PORT,
      ),
    )

    startOrUpdateForegroundService()
  }

  fun setTalkMode(mode: TalkMode) {
    val current = _sessionState.value
    when (current) {
      is IntercomSessionState.ActiveDirect -> {
        val transmitting = mode == TalkMode.HANDS_FREE && !current.isMuted
        _sessionState.value = current.copy(talkMode = mode, isTransmitting = transmitting)
        audioEngine.setTransmitGate(transmitting)
        updateServiceNotification()
      }
      is IntercomSessionState.ActiveChannel -> {
        val transmitting = mode == TalkMode.HANDS_FREE && !current.isMuted
        _sessionState.value = current.copy(talkMode = mode, isTransmitting = transmitting)
        audioEngine.setTransmitGate(transmitting)
        updateServiceNotification()
      }
      else -> Unit
    }
  }

  fun setPushToTalkPressed(pressed: Boolean) {
    val current = _sessionState.value
    val isPtt =
      when (current) {
        is IntercomSessionState.ActiveDirect -> current.talkMode == TalkMode.PUSH_TO_TALK
        is IntercomSessionState.ActiveChannel -> current.talkMode == TalkMode.PUSH_TO_TALK
        else -> false
      }
    if (!isPtt) return

    val prefs = _preferences.value
    if (pressed) {
      if (prefs.rogerBeepEnabled) audioEngine.playChirpCue(isStart = true)
      audioEngine.setMuted(false)
      audioEngine.setTransmitGate(true)
    } else {
      audioEngine.setTransmitGate(false)
      if (prefs.rogerBeepEnabled) {
        audioEngine.playChirpCue(isStart = false)
        sendRogerBeepPacket()
      }
    }

    _sessionState.value =
      when (current) {
        is IntercomSessionState.ActiveDirect ->
          current.copy(isTransmitting = pressed, isMuted = if (pressed) false else current.isMuted)
        is IntercomSessionState.ActiveChannel ->
          current.copy(isTransmitting = pressed, isMuted = if (pressed) false else current.isMuted)
        else -> current
      }
    updateServiceNotification()
  }

  fun toggleMute() {
    val current = _sessionState.value
    when (current) {
      is IntercomSessionState.ActiveDirect -> {
        val newMuted = !current.isMuted
        val transmitting =
          if (newMuted) false else current.talkMode == TalkMode.HANDS_FREE
        audioEngine.setMuted(newMuted)
        audioEngine.setTransmitGate(transmitting)
        _sessionState.value = current.copy(isMuted = newMuted, isTransmitting = transmitting)
        updateServiceNotification()
      }
      is IntercomSessionState.ActiveChannel -> {
        val newMuted = !current.isMuted
        val transmitting =
          if (newMuted) false else current.talkMode == TalkMode.HANDS_FREE
        audioEngine.setMuted(newMuted)
        audioEngine.setTransmitGate(transmitting)
        _sessionState.value = current.copy(isMuted = newMuted, isTransmitting = transmitting)
        updateServiceNotification()
      }
      else -> Unit
    }
  }

  fun toggleSpeakerphone() {
    val current = _sessionState.value
    if (current !is IntercomSessionState.ActiveDirect &&
        current !is IntercomSessionState.ActiveChannel
    ) {
      return
    }
    audioEngine.toggleSpeakerRoute()
    syncSessionAudioRoute(audioRouteState.value)
    updateServiceNotification()
  }

  fun selectAudioRoute(route: AudioRoute) {
    val current = _sessionState.value
    if (current !is IntercomSessionState.ActiveDirect &&
        current !is IntercomSessionState.ActiveChannel
    ) {
      return
    }
    audioEngine.selectAudioRoute(route)
    syncSessionAudioRoute(audioRouteState.value)
    updateServiceNotification()
  }

  private fun syncSessionAudioRoute(route: AudioRouteState): Boolean {
    val current = _sessionState.value
    val updated =
      when (current) {
        is IntercomSessionState.ActiveDirect ->
          if (current.audioRoute != route.activeRoute ||
              current.availableAudioRoutes != route.availableRoutes ||
              current.bluetoothDeviceName != route.bluetoothDeviceName
          ) {
            current.copy(
              audioRoute = route.activeRoute,
              availableAudioRoutes = route.availableRoutes,
              bluetoothDeviceName = route.bluetoothDeviceName,
            )
          } else {
            null
          }
        is IntercomSessionState.ActiveChannel ->
          if (current.audioRoute != route.activeRoute ||
              current.availableAudioRoutes != route.availableRoutes ||
              current.bluetoothDeviceName != route.bluetoothDeviceName
          ) {
            current.copy(
              audioRoute = route.activeRoute,
              availableAudioRoutes = route.availableRoutes,
              bluetoothDeviceName = route.bluetoothDeviceName,
            )
          } else {
            null
          }
        else -> null
      }
    if (updated != null) {
      _sessionState.value = updated
      return true
    }
    return false
  }

  fun endSession() {
    outgoingRingTimeoutJob?.cancel()
    pendingDirectCallPeerId = null
    val current = _sessionState.value
    val prefs = _preferences.value

    when (current) {
      is IntercomSessionState.RingingOutgoing -> {
        current.peer.hostAddress?.let { ip ->
          transportManager.sendControlMessage(
            ip,
            current.peer.controlPort,
            ControlProtocol.ControlMessage.CallEnd(prefs.deviceId),
          )
        }
      }
      is IntercomSessionState.ActiveDirect -> {
        current.peer.hostAddress?.let { ip ->
          transportManager.sendControlMessage(
            ip,
            current.peer.controlPort,
            ControlProtocol.ControlMessage.CallEnd(prefs.deviceId),
          )
        }
      }
      is IntercomSessionState.ActiveChannel -> {
        transportManager.broadcastControlToPeers(
          discoveredPeers.value,
          ControlProtocol.ControlMessage.ChannelUpdate(
            senderId = prefs.deviceId,
            callsign = prefs.callsign,
            channelName = null,
            audioPort = ControlProtocol.AUDIO_PORT,
          ),
        )
      }
      else -> Unit
    }

    audioEngine.stop()
    _sessionState.value = IntercomSessionState.Idle
    discoveryCoordinator.updateSettings(
      deviceId = prefs.deviceId,
      callsign = prefs.callsign,
      activeChannel = null,
      enableMdns = prefs.mdnsEnabled,
      enableWifiDirect = prefs.wifiDirectEnabled,
    )
    stopForegroundService()
  }

  private fun sendCallInvite(peer: DiscoveredPeer, targetIp: String) {
    val prefs = _preferences.value
    _sessionState.value = IntercomSessionState.RingingOutgoing(peer)
    transportManager.sendControlMessage(
      hostAddress = targetIp,
      port = peer.controlPort,
      message =
        ControlProtocol.ControlMessage.CallInvite(
          senderId = prefs.deviceId,
          callsign = prefs.callsign,
          audioPort = ControlProtocol.AUDIO_PORT,
        ),
    )

    outgoingRingTimeoutJob?.cancel()
    outgoingRingTimeoutJob =
      scope.launch {
        delay(20_000)
        val cur = _sessionState.value
        if (cur is IntercomSessionState.RingingOutgoing && cur.peer.peerId == peer.peerId) {
          _sessionState.value = IntercomSessionState.Idle
        }
      }
  }

  private fun startActiveDirectSession(peer: DiscoveredPeer) {
    outgoingRingTimeoutJob?.cancel()
    val prefs = _preferences.value
    val talkMode = prefs.defaultTalkMode
    val speakerOn = prefs.speakerphoneDefault
    startAudioEngineForSession(speakerOn, talkMode)
    val route = audioRouteState.value
    _sessionState.value =
      IntercomSessionState.ActiveDirect(
        peer = peer,
        talkMode = talkMode,
        isTransmitting = talkMode == TalkMode.HANDS_FREE,
        isMuted = false,
        audioRoute = route.activeRoute,
        availableAudioRoutes = route.availableRoutes,
        bluetoothDeviceName = route.bluetoothDeviceName,
        remoteSpeaking = false,
        startedAtMs = System.currentTimeMillis(),
      )
    startOrUpdateForegroundService()
  }

  private fun startAudioEngineForSession(speakerOn: Boolean, talkMode: TalkMode) {
    val prefs = _preferences.value
    audioEngine.start(speakerphone = speakerOn) { pcmBytes, length ->
      val targets = resolveAudioTargets()
      val activeChannel = currentActiveChannelName()
      transportManager.sendAudioFrame(
        targets = targets,
        senderId = prefs.deviceId,
        channelName = activeChannel,
        pcmBytes = pcmBytes,
        length = length,
      )
    }
    audioEngine.setMuted(false)
    audioEngine.setTransmitGate(talkMode == TalkMode.HANDS_FREE)
  }

  private fun sendRogerBeepPacket() {
    val prefs = _preferences.value
    val targets = resolveAudioTargets()
    if (targets.isEmpty()) return
    transportManager.sendAudioFrame(
      targets = targets,
      senderId = prefs.deviceId,
      channelName = currentActiveChannelName(),
      pcmBytes = ByteArray(0),
      length = 0,
      flag = ControlProtocol.FLAG_ROGER_BEEP,
    )
  }

  private fun resolveAudioTargets(): List<DiscoveredPeer> {
    return when (val current = _sessionState.value) {
      is IntercomSessionState.ActiveDirect -> listOf(current.peer)
      is IntercomSessionState.ActiveChannel ->
        discoveredPeers.value.filter {
          it.hasIpRoute && it.activeChannel.equals(current.channelName, ignoreCase = true)
        }
      else -> emptyList()
    }
  }

  private fun currentActiveChannelName(): String? {
    return (_sessionState.value as? IntercomSessionState.ActiveChannel)?.channelName
  }

  private fun handleWifiDirectGroupUpdate(connState: WifiDirectConnectionState) {
    if (!connState.groupFormed) {
      pendingDirectCallPeerId = null
      if (_sessionState.value is IntercomSessionState.LinkingP2p) {
        _sessionState.value = IntercomSessionState.Idle
      }
      return
    }

    val prefs = _preferences.value
    val goIp = connState.groupOwnerIp
    if (!connState.isGroupOwner && !goIp.isNullOrBlank()) {
      transportManager.sendControlMessage(
        hostAddress = goIp,
        port = ControlProtocol.CONTROL_PORT,
        message =
          ControlProtocol.ControlMessage.Hello(
            senderId = prefs.deviceId,
            callsign = prefs.callsign,
            audioPort = ControlProtocol.AUDIO_PORT,
            activeChannel = currentActiveChannelName(),
            p2pAddress = null,
          ),
      )

      val pendingId = pendingDirectCallPeerId
      if (pendingId != null) {
        pendingDirectCallPeerId = null
        val peer =
          discoveredPeers.value.firstOrNull { it.peerId == pendingId }
            ?: DiscoveredPeer(
              peerId = pendingId,
              callsign = "Wi-Fi Direct Peer",
              hostAddress = goIp,
              p2pConnected = true,
              transport = TransportType.WIFI_DIRECT,
            )
        sendCallInvite(peer.copy(hostAddress = goIp), goIp)
      }
    }
  }

  private fun handleIncomingControlMessage(
    msg: ControlProtocol.ControlMessage,
    remoteIp: String,
  ) {
    val prefs = _preferences.value
    if (msg.senderId == prefs.deviceId) return
    val isP2p = remoteIp.startsWith("192.168.49.")

    when (msg) {
      is ControlProtocol.ControlMessage.Hello -> {
        discoveryCoordinator.upsertRemoteHello(
          peerId = msg.senderId,
          callsign = msg.callsign,
          hostAddress = remoteIp,
          audioPort = msg.audioPort,
          activeChannel = msg.activeChannel,
          isP2p = isP2p,
        )
        // If we had a pending direct call waiting for P2P client IP, initiate invite now
        if (pendingDirectCallPeerId == msg.senderId) {
          pendingDirectCallPeerId = null
          val peer =
            discoveredPeers.value.firstOrNull { it.peerId == msg.senderId }
              ?: DiscoveredPeer(
                peerId = msg.senderId,
                callsign = msg.callsign,
                hostAddress = remoteIp,
                audioPort = msg.audioPort,
                p2pConnected = isP2p,
                transport = if (isP2p) TransportType.WIFI_DIRECT else TransportType.LAN_MDNS,
              )
          sendCallInvite(peer, remoteIp)
        }
      }
      is ControlProtocol.ControlMessage.CallInvite -> {
        discoveryCoordinator.upsertRemoteHello(
          peerId = msg.senderId,
          callsign = msg.callsign,
          hostAddress = remoteIp,
          audioPort = msg.audioPort,
          activeChannel = null,
          isP2p = isP2p,
        )
        val caller =
          DiscoveredPeer(
            peerId = msg.senderId,
            callsign = msg.callsign,
            hostAddress = remoteIp,
            audioPort = msg.audioPort,
            p2pConnected = isP2p,
            transport = if (isP2p) TransportType.WIFI_DIRECT else TransportType.LAN_MDNS,
          )
        if (_sessionState.value is IntercomSessionState.Idle ||
            _sessionState.value is IntercomSessionState.LinkingP2p
        ) {
          if (prefs.autoAnswerDirect && _permissions.value.hasMicrophone) {
            transportManager.sendControlMessage(
              remoteIp,
              caller.controlPort,
              ControlProtocol.ControlMessage.CallAccept(
                senderId = prefs.deviceId,
                callsign = prefs.callsign,
                audioPort = ControlProtocol.AUDIO_PORT,
              ),
            )
            startActiveDirectSession(caller)
          } else {
            _sessionState.value = IntercomSessionState.RingingIncoming(caller)
          }
        }
      }
      is ControlProtocol.ControlMessage.CallAccept -> {
        val outgoing = _sessionState.value as? IntercomSessionState.RingingOutgoing
        if (outgoing != null && outgoing.peer.peerId == msg.senderId) {
          startActiveDirectSession(
            outgoing.peer.copy(
              callsign = msg.callsign,
              hostAddress = remoteIp,
              audioPort = msg.audioPort,
            )
          )
        }
      }
      is ControlProtocol.ControlMessage.CallDecline -> {
        val outgoing = _sessionState.value as? IntercomSessionState.RingingOutgoing
        if (outgoing != null && outgoing.peer.peerId == msg.senderId) {
          outgoingRingTimeoutJob?.cancel()
          _sessionState.value = IntercomSessionState.Idle
        }
      }
      is ControlProtocol.ControlMessage.CallEnd -> {
        val current = _sessionState.value
        val matchesDirect =
          (current is IntercomSessionState.ActiveDirect && current.peer.peerId == msg.senderId) ||
            (current is IntercomSessionState.RingingIncoming &&
              current.peer.peerId == msg.senderId)
        if (matchesDirect) {
          audioEngine.stop()
          _sessionState.value = IntercomSessionState.Idle
          stopForegroundService()
        }
      }
      is ControlProtocol.ControlMessage.ChannelUpdate -> {
        discoveryCoordinator.upsertRemoteHello(
          peerId = msg.senderId,
          callsign = msg.callsign,
          hostAddress = remoteIp,
          audioPort = msg.audioPort,
          activeChannel = msg.channelName,
          isP2p = isP2p,
        )
      }
    }
  }

  private fun handleIncomingAudioPacket(packet: ControlProtocol.AudioPacket, remoteIp: String) {
    val prefs = _preferences.value
    if (packet.senderId == prefs.deviceId) return

    val peer = discoveredPeers.value.firstOrNull { it.peerId == packet.senderId }
    val callsign = peer?.callsign ?: packet.senderId

    if (peer == null) {
      discoveryCoordinator.upsertRemoteHello(
        peerId = packet.senderId,
        callsign = callsign,
        hostAddress = remoteIp,
        audioPort = ControlProtocol.AUDIO_PORT,
        activeChannel = packet.channelName,
        isP2p = remoteIp.startsWith("192.168.49."),
      )
    }

    val current = _sessionState.value
    val acceptPacket =
      when (current) {
        is IntercomSessionState.ActiveDirect ->
          current.peer.peerId == packet.senderId && packet.channelName.isNullOrBlank()
        is IntercomSessionState.ActiveChannel ->
          !packet.channelName.isNullOrBlank() &&
            packet.channelName.equals(current.channelName, ignoreCase = true)
        else -> false
      }

    if (!acceptPacket) return

    if (packet.flag == ControlProtocol.FLAG_ROGER_BEEP) {
      if (prefs.rogerBeepEnabled) {
        audioEngine.playChirpCue(isStart = false)
      }
      return
    }

    if (packet.pcmLength > 0) {
      audioEngine.enqueueRemoteAudio(
        peerId = packet.senderId,
        callsign = callsign,
        pcmBytes = packet.pcmBytes,
        length = packet.pcmLength,
      )
    }
  }

  private fun startOrUpdateForegroundService() {
    val intent =
      Intent(appContext, IntercomForegroundService::class.java).apply {
        action = IntercomForegroundService.ACTION_START_OR_UPDATE
      }
    ContextCompat.startForegroundService(appContext, intent)
  }

  private fun updateServiceNotification() {
    val intent =
      Intent(appContext, IntercomForegroundService::class.java).apply {
        action = IntercomForegroundService.ACTION_START_OR_UPDATE
      }
    try {
      appContext.startService(intent)
    } catch (_: Exception) {}
  }

  private fun stopForegroundService() {
    val intent =
      Intent(appContext, IntercomForegroundService::class.java).apply {
        action = IntercomForegroundService.ACTION_STOP_SERVICE
      }
    try {
      appContext.startService(intent)
    } catch (_: Exception) {}
  }

  companion object {
    @Volatile private var instance: IntercomController? = null

    fun getInstance(context: Context): IntercomController {
      return instance
        ?: synchronized(this) {
          instance ?: IntercomController(context.applicationContext).also { instance = it }
        }
    }
  }
}

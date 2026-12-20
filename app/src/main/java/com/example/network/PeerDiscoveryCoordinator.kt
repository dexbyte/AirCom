package com.example.network

import android.content.Context
import android.util.Log
import com.example.model.DiscoveredPeer
import com.example.model.DiscoveryDiagnostics
import com.example.model.TransportType
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Unifies Local Wi-Fi mDNS (NsdManager), LAN UDP broadcast beacons, and Wi-Fi Direct DNS-SD peers
 * into a single live peer table with automatic deduplication.
 */
class PeerDiscoveryCoordinator(
  private val context: Context,
  private val scope: CoroutineScope,
  private val onP2pGroupReady: (WifiDirectConnectionState) -> Unit,
) {
  private val mdnsManager = MdnsDiscoveryManager(context, scope)
  private val wifiDirectManager =
    WifiDirectDiscoveryManager(context, scope) { connState -> onP2pGroupReady(connState) }

  private val tcpAndBeaconPeers = MutableStateFlow<Map<String, DiscoveredPeer>>(emptyMap())
  private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
  val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

  private val _diagnostics = MutableStateFlow(DiscoveryDiagnostics())
  val diagnostics: StateFlow<DiscoveryDiagnostics> = _diagnostics.asStateFlow()

  private var beaconSocket: DatagramSocket? = null
  private var beaconJobs: List<Job> = emptyList()
  private var mergeJob: Job? = null

  private var deviceId: String = ""
  private var callsign: String = ""
  private var activeChannel: String? = null
  private var mdnsEnabled: Boolean = true
  private var wifiDirectEnabled: Boolean = true

  fun start(
    deviceId: String,
    callsign: String,
    activeChannel: String?,
    enableMdns: Boolean,
    enableWifiDirect: Boolean,
  ) {
    this.deviceId = deviceId
    this.callsign = callsign
    this.activeChannel = activeChannel
    this.mdnsEnabled = enableMdns
    this.wifiDirectEnabled = enableWifiDirect

    if (enableMdns) {
      mdnsManager.start(deviceId, callsign, activeChannel)
      startLanBeacon()
    } else {
      mdnsManager.stop()
      stopLanBeacon()
    }

    if (enableWifiDirect) {
      wifiDirectManager.start(deviceId, callsign, activeChannel)
    } else {
      wifiDirectManager.stop()
    }

    startMergeLoop()
  }

  fun updateSettings(
    deviceId: String,
    callsign: String,
    activeChannel: String?,
    enableMdns: Boolean,
    enableWifiDirect: Boolean,
  ) {
    this.deviceId = deviceId
    this.callsign = callsign
    this.activeChannel = activeChannel

    if (enableMdns != mdnsEnabled) {
      mdnsEnabled = enableMdns
      if (enableMdns) {
        mdnsManager.start(deviceId, callsign, activeChannel)
        startLanBeacon()
      } else {
        mdnsManager.stop()
        stopLanBeacon()
      }
    } else if (enableMdns) {
      mdnsManager.updateMetadata(deviceId, callsign, activeChannel)
    }

    if (enableWifiDirect != wifiDirectEnabled) {
      wifiDirectEnabled = enableWifiDirect
      if (enableWifiDirect) {
        wifiDirectManager.start(deviceId, callsign, activeChannel)
      } else {
        wifiDirectManager.stop()
      }
    } else if (enableWifiDirect) {
      wifiDirectManager.updateMetadata(deviceId, callsign, activeChannel)
    }
  }

  fun refreshAll() {
    if (mdnsEnabled) mdnsManager.restartDiscovery()
    if (wifiDirectEnabled) wifiDirectManager.refreshDiscovery()
    scope.launch(Dispatchers.IO) { sendBeaconOnce() }
  }

  fun connectWifiDirect(deviceAddress: String, onResult: (Boolean) -> Unit) {
    wifiDirectManager.connectToPeer(deviceAddress, onResult)
  }

  fun disconnectWifiDirectGroup() {
    wifiDirectManager.disconnectGroup()
  }

  fun upsertRemoteHello(
    peerId: String,
    callsign: String,
    hostAddress: String,
    audioPort: Int,
    activeChannel: String?,
    isP2p: Boolean,
  ) {
    if (peerId.isBlank() || peerId == deviceId) return
    val peer =
      DiscoveredPeer(
        peerId = peerId,
        callsign = callsign,
        hostAddress = hostAddress,
        controlPort = ControlProtocol.CONTROL_PORT,
        audioPort = audioPort,
        p2pConnected = isP2p,
        transport = if (isP2p) TransportType.WIFI_DIRECT else TransportType.LAN_MDNS,
        activeChannel = activeChannel,
        lastSeenMs = System.currentTimeMillis(),
      )
    tcpAndBeaconPeers.update { it + (peerId to peer) }
  }

  fun updatePeerChannel(peerId: String, callsign: String, channelName: String?) {
    tcpAndBeaconPeers.update { map ->
      val existing = map[peerId]
      if (existing != null) {
        map +
          (peerId to
            existing.copy(
              callsign = callsign,
              activeChannel = channelName,
              lastSeenMs = System.currentTimeMillis(),
            ))
      } else {
        map
      }
    }
  }

  fun markPeerSpeaking(peerId: String, speaking: Boolean) {
    _peers.update { list ->
      list.map { if (it.peerId == peerId) it.copy(isSpeaking = speaking) else it }
    }
  }

  fun stop() {
    mergeJob?.cancel()
    stopLanBeacon()
    mdnsManager.stop()
    wifiDirectManager.stop()
    tcpAndBeaconPeers.value = emptyMap()
    _peers.value = emptyList()
  }

  private fun startMergeLoop() {
    if (mergeJob?.isActive == true) return
    mergeJob =
      scope.launch {
        combine(
            mdnsManager.peers,
            wifiDirectManager.peers,
            tcpAndBeaconPeers,
            mdnsManager.isDiscovering,
            mdnsManager.isRegistered,
            wifiDirectManager.isDiscovering,
            wifiDirectManager.isServiceRegistered,
            wifiDirectManager.isEnabled,
            wifiDirectManager.connectionState,
          ) { values ->
            @Suppress("UNCHECKED_CAST")
            val mdnsMap = values[0] as Map<String, DiscoveredPeer>
            @Suppress("UNCHECKED_CAST")
            val p2pMap = values[1] as Map<String, DiscoveredPeer>
            @Suppress("UNCHECKED_CAST")
            val directMap = values[2] as Map<String, DiscoveredPeer>
            val mdnsDisc = values[3] as Boolean
            val mdnsReg = values[4] as Boolean
            val p2pDisc = values[5] as Boolean
            val p2pReg = values[6] as Boolean
            val p2pEnabled = values[7] as Boolean
            val p2pConn = values[8] as WifiDirectConnectionState

            val merged = mergePeers(mdnsMap, p2pMap, directMap)
            val diag =
              DiscoveryDiagnostics(
                mdnsActive = mdnsDisc,
                mdnsRegistered = mdnsReg,
                wifiDirectSupported = wifiDirectManager.isSupported,
                wifiDirectEnabled = p2pEnabled,
                wifiDirectDiscovering = p2pDisc || p2pReg,
                p2pGroupFormed = p2pConn.groupFormed,
                isP2pGroupOwner = p2pConn.isGroupOwner,
                p2pGroupOwnerIp = p2pConn.groupOwnerIp,
                localWifiIp = findLocalIpAddress(),
                statusMessage =
                  when {
                    mdnsDisc && p2pDisc -> "Scanning Local Wi-Fi & Wi-Fi Direct"
                    mdnsDisc -> "Scanning Local Wi-Fi (mDNS)"
                    p2pDisc -> "Scanning Wi-Fi Direct"
                    else -> "Discovery idle"
                  },
              )
            merged to diag
          }
          .collect { (mergedPeers, diag) ->
            _peers.value = mergedPeers
            _diagnostics.value = diag
          }
      }
  }

  private fun mergePeers(
    mdnsMap: Map<String, DiscoveredPeer>,
    p2pMap: Map<String, DiscoveredPeer>,
    directMap: Map<String, DiscoveredPeer>,
  ): List<DiscoveredPeer> {
    val result = linkedMapOf<String, DiscoveredPeer>()

    for ((id, peer) in mdnsMap) {
      result[id] = peer
    }

    for ((id, p2pPeer) in p2pMap) {
      val existing = result[id]
      result[id] =
        if (existing != null) {
          existing.copy(
            p2pDeviceAddress = p2pPeer.p2pDeviceAddress ?: existing.p2pDeviceAddress,
            p2pConnected = p2pPeer.p2pConnected || existing.p2pConnected,
            hostAddress = existing.hostAddress ?: p2pPeer.hostAddress,
            transport = TransportType.DUAL,
            activeChannel = p2pPeer.activeChannel ?: existing.activeChannel,
            lastSeenMs = maxOf(existing.lastSeenMs, p2pPeer.lastSeenMs),
          )
        } else {
          p2pPeer
        }
    }

    val now = System.currentTimeMillis()
    for ((id, directPeer) in directMap) {
      if (now - directPeer.lastSeenMs > 45_000L && !directPeer.p2pConnected) continue
      val existing = result[id]
      result[id] =
        if (existing != null) {
          existing.copy(
            callsign = directPeer.callsign.ifBlank { existing.callsign },
            hostAddress = directPeer.hostAddress ?: existing.hostAddress,
            p2pConnected = directPeer.p2pConnected || existing.p2pConnected,
            transport =
              if (existing.transport == TransportType.WIFI_DIRECT &&
                  directPeer.transport == TransportType.LAN_MDNS
              ) {
                TransportType.DUAL
              } else {
                existing.transport
              },
            activeChannel = directPeer.activeChannel ?: existing.activeChannel,
            lastSeenMs = maxOf(existing.lastSeenMs, directPeer.lastSeenMs),
          )
        } else {
          directPeer
        }
    }

    return result.values.sortedWith(
      compareByDescending<DiscoveredPeer> { it.hasIpRoute }
        .thenByDescending { it.p2pConnected }
        .thenBy { it.callsign.lowercase() }
    )
  }

  private fun startLanBeacon() {
    if (beaconJobs.any { it.isActive }) return
    val rxJob =
      scope.launch(Dispatchers.IO) {
        try {
          val socket =
            DatagramSocket(ControlProtocol.BEACON_PORT).apply {
              broadcast = true
              reuseAddress = true
            }
          beaconSocket = socket
          val buf = ByteArray(512)
          while (isActive) {
            val packet = DatagramPacket(buf, buf.size)
            socket.receive(packet)
            val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
            val msg = ControlProtocol.decodeMessage(text)
            if (msg is ControlProtocol.ControlMessage.Hello && msg.senderId != deviceId) {
              val senderIp = packet.address?.hostAddress ?: continue
              val isP2pIp = senderIp.startsWith("192.168.49.")
              upsertRemoteHello(
                peerId = msg.senderId,
                callsign = msg.callsign,
                hostAddress = senderIp,
                audioPort = msg.audioPort,
                activeChannel = msg.activeChannel,
                isP2p = isP2pIp,
              )
            }
          }
        } catch (e: Exception) {
          Log.d(TAG, "LAN beacon listener stopped: ${e.message}")
        }
      }

    val txJob =
      scope.launch(Dispatchers.IO) {
        while (isActive) {
          sendBeaconOnce()
          delay(4000)
        }
      }
    beaconJobs = listOf(rxJob, txJob)
  }

  private fun sendBeaconOnce() {
    if (deviceId.isBlank()) return
    try {
      val payload =
        ControlProtocol.encodeMessage(
            ControlProtocol.ControlMessage.Hello(
              senderId = deviceId,
              callsign = callsign,
              audioPort = ControlProtocol.AUDIO_PORT,
              activeChannel = activeChannel,
              p2pAddress = null,
            )
          )
          .toByteArray(Charsets.UTF_8)
      val socket = beaconSocket ?: return
      val targets = collectBroadcastAddresses()
      for (addr in targets) {
        try {
          socket.send(DatagramPacket(payload, payload.size, addr, ControlProtocol.BEACON_PORT))
        } catch (_: Exception) {}
      }
    } catch (_: Exception) {}
  }

  private fun stopLanBeacon() {
    beaconJobs.forEach { it.cancel() }
    beaconJobs = emptyList()
    try {
      beaconSocket?.close()
    } catch (_: Exception) {}
    beaconSocket = null
  }

  private fun collectBroadcastAddresses(): List<InetAddress> {
    val addresses = linkedSetOf<InetAddress>()
    try {
      val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
      while (interfaces.hasMoreElements()) {
        val iface = interfaces.nextElement()
        if (iface.isLoopback || !iface.isUp) continue
        for (ifAddr in iface.interfaceAddresses) {
          ifAddr.broadcast?.let { addresses.add(it) }
        }
      }
    } catch (_: Exception) {}
    return addresses.toList()
  }

  fun findLocalIpAddress(): String? {
    return try {
      val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
      var fallback: String? = null
      while (interfaces.hasMoreElements()) {
        val iface = interfaces.nextElement()
        if (iface.isLoopback || !iface.isUp) continue
        for (addr in iface.inetAddresses) {
          if (addr is Inet4Address && !addr.isLoopbackAddress) {
            val host = addr.hostAddress ?: continue
            if (iface.name.contains("wlan", ignoreCase = true)) return host
            if (fallback == null) fallback = host
          }
        }
      }
      fallback
    } catch (_: Exception) {
      null
    }
  }

  companion object {
    private const val TAG = "PeerDiscoveryCoordinator"
  }
}

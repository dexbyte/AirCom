package com.example.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.NetworkInfo
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.DiscoveredPeer
import com.example.model.TransportType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class WifiDirectConnectionState(
  val groupFormed: Boolean = false,
  val isGroupOwner: Boolean = false,
  val groupOwnerIp: String? = null,
)

class WifiDirectDiscoveryManager(
  private val context: Context,
  private val scope: CoroutineScope,
  private val onGroupConnected: (WifiDirectConnectionState) -> Unit,
) {
  private val manager: WifiP2pManager? =
    context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
  private var channel: WifiP2pManager.Channel? = null
  private var localServiceInfo: WifiP2pDnsSdServiceInfo? = null
  private var serviceRequest: WifiP2pDnsSdServiceRequest? = null
  private var receiverRegistered = false
  private var periodicDiscoveryJob: Job? = null

  private val txtRecordsByMac = mutableMapOf<String, Map<String, String>>()
  private val _peers = MutableStateFlow<Map<String, DiscoveredPeer>>(emptyMap())
  val peers: StateFlow<Map<String, DiscoveredPeer>> = _peers.asStateFlow()

  private val _connectionState = MutableStateFlow(WifiDirectConnectionState())
  val connectionState: StateFlow<WifiDirectConnectionState> = _connectionState.asStateFlow()

  private val _isEnabled = MutableStateFlow(false)
  val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

  private val _isServiceRegistered = MutableStateFlow(false)
  val isServiceRegistered: StateFlow<Boolean> = _isServiceRegistered.asStateFlow()

  private val _isDiscovering = MutableStateFlow(false)
  val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

  val isSupported: Boolean
    get() =
      manager != null &&
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

  private var localDeviceId: String = ""
  private var localCallsign: String = ""
  private var localChannel: String? = null
  private var isStarted = false

  private val p2pReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
          WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
            val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
            _isEnabled.value = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED
            if (_isEnabled.value && isStarted) {
              registerLocalService()
              triggerServiceDiscovery()
            }
          }
          WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
            requestCurrentPeers()
          }
          WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
            @Suppress("DEPRECATION")
            val networkInfo =
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
              } else {
                intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
              }
            if (networkInfo?.isConnected == true) {
              requestConnectionInfo()
            } else {
              _connectionState.value = WifiDirectConnectionState()
              onGroupConnected(_connectionState.value)
            }
          }
          WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> Unit
        }
      }
    }

  fun start(deviceId: String, callsign: String, activeChannel: String?) {
    if (!isSupported || !hasPermission()) return
    localDeviceId = deviceId
    localCallsign = callsign
    localChannel = activeChannel
    isStarted = true

    if (channel == null) {
      channel =
        manager?.initialize(context, Looper.getMainLooper()) {
          _isDiscovering.value = false
          _isServiceRegistered.value = false
        }
    }
    registerReceiverIfNeeded()
    registerLocalService()
    setupDnsSdListeners()
    triggerServiceDiscovery()
    requestConnectionInfo()

    periodicDiscoveryJob?.cancel()
    periodicDiscoveryJob =
      scope.launch(Dispatchers.Main) {
        while (isActive && isStarted) {
          delay(25_000)
          if (hasPermission()) {
            triggerServiceDiscovery()
          }
        }
      }
  }

  fun updateMetadata(deviceId: String, callsign: String, activeChannel: String?) {
    if (localDeviceId == deviceId && localCallsign == callsign && localChannel == activeChannel) {
      return
    }
    localDeviceId = deviceId
    localCallsign = callsign
    localChannel = activeChannel
    if (isStarted && hasPermission()) {
      registerLocalService()
    }
  }

  fun refreshDiscovery() {
    if (isStarted && hasPermission()) {
      triggerServiceDiscovery()
      requestCurrentPeers()
    }
  }

  @SuppressLint("MissingPermission")
  fun connectToPeer(deviceAddress: String, onResult: (Boolean) -> Unit = {}) {
    val mgr = manager ?: return onResult(false)
    val ch = channel ?: return onResult(false)
    if (!hasPermission()) return onResult(false)

    val config =
      WifiP2pConfig().apply {
        this.deviceAddress = deviceAddress
        wps.setup = WpsInfo.PBC
      }
    try {
      mgr.connect(
        ch,
        config,
        object : WifiP2pManager.ActionListener {
          override fun onSuccess() {
            onResult(true)
          }

          override fun onFailure(reason: Int) {
            Log.w(TAG, "Wi-Fi Direct connect failed: $reason")
            onResult(false)
          }
        },
      )
    } catch (e: SecurityException) {
      Log.w(TAG, "SecurityException on connect", e)
      onResult(false)
    }
  }

  fun disconnectGroup() {
    val mgr = manager ?: return
    val ch = channel ?: return
    try {
      mgr.removeGroup(ch, null)
    } catch (_: Exception) {}
  }

  fun stop() {
    isStarted = false
    periodicDiscoveryJob?.cancel()
    unregisterReceiverIfNeeded()
    clearServices()
    _isDiscovering.value = false
    _isServiceRegistered.value = false
    _peers.value = emptyMap()
  }

  private fun registerReceiverIfNeeded() {
    if (receiverRegistered) return
    val filter =
      IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
      }
    ContextCompat.registerReceiver(context, p2pReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
    receiverRegistered = true
  }

  private fun unregisterReceiverIfNeeded() {
    if (!receiverRegistered) return
    try {
      context.unregisterReceiver(p2pReceiver)
    } catch (_: Exception) {}
    receiverRegistered = false
  }

  @SuppressLint("MissingPermission")
  private fun registerLocalService() {
    val mgr = manager ?: return
    val ch = channel ?: return
    if (!hasPermission() || localDeviceId.isBlank()) return

    val record =
      buildMap {
        put("id", localDeviceId)
        put("name", localCallsign.take(24))
        put("aport", ControlProtocol.AUDIO_PORT.toString())
        if (!localChannel.isNullOrBlank()) {
          put("ch", localChannel!!.take(24))
        }
      }

    try {
      localServiceInfo?.let { prev -> mgr.removeLocalService(ch, prev, null) }
      val info =
        WifiP2pDnsSdServiceInfo.newInstance(
          "WaveLink-$localDeviceId",
          ControlProtocol.P2P_SERVICE_TYPE,
          record,
        )
      localServiceInfo = info
      mgr.addLocalService(
        ch,
        info,
        object : WifiP2pManager.ActionListener {
          override fun onSuccess() {
            _isServiceRegistered.value = true
          }

          override fun onFailure(reason: Int) {
            _isServiceRegistered.value = false
            Log.w(TAG, "addLocalService failed: $reason")
          }
        },
      )
    } catch (e: SecurityException) {
      Log.w(TAG, "SecurityException addLocalService", e)
    }
  }

  private fun setupDnsSdListeners() {
    val mgr = manager ?: return
    val ch = channel ?: return

    val txtListener =
      WifiP2pManager.DnsSdTxtRecordListener { _, record, device ->
        val safeMap =
          record.entries.associate { (k, v) -> k.toString() to v.toString() }
        txtRecordsByMac[device.deviceAddress] = safeMap
        upsertP2pDevice(device, safeMap)
      }

    val servListener =
      WifiP2pManager.DnsSdServiceResponseListener { _, registrationType, resourceType ->
        if (registrationType.contains("wavelink")) {
          val record = txtRecordsByMac[resourceType.deviceAddress]
          upsertP2pDevice(resourceType, record)
        }
      }

    mgr.setDnsSdResponseListeners(ch, servListener, txtListener)
  }

  @SuppressLint("MissingPermission")
  private fun triggerServiceDiscovery() {
    val mgr = manager ?: return
    val ch = channel ?: return
    if (!hasPermission()) return

    try {
      serviceRequest?.let { mgr.removeServiceRequest(ch, it, null) }
      val req = WifiP2pDnsSdServiceRequest.newInstance()
      serviceRequest = req
      mgr.addServiceRequest(
        ch,
        req,
        object : WifiP2pManager.ActionListener {
          override fun onSuccess() {
            try {
              mgr.discoverServices(
                ch,
                object : WifiP2pManager.ActionListener {
                  override fun onSuccess() {
                    _isDiscovering.value = true
                  }

                  override fun onFailure(reason: Int) {
                    _isDiscovering.value = false
                    Log.w(TAG, "discoverServices failed: $reason")
                  }
                },
              )
            } catch (_: SecurityException) {}
          }

          override fun onFailure(reason: Int) {
            Log.w(TAG, "addServiceRequest failed: $reason")
          }
        },
      )
      mgr.discoverPeers(ch, null)
    } catch (e: SecurityException) {
      Log.w(TAG, "SecurityException discoverServices", e)
    }
  }

  @SuppressLint("MissingPermission")
  private fun requestCurrentPeers() {
    val mgr = manager ?: return
    val ch = channel ?: return
    if (!hasPermission()) return
    try {
      mgr.requestPeers(ch) { peerList ->
        val now = System.currentTimeMillis()
        val devices = peerList.deviceList
        devices.forEach { device ->
          val txt = txtRecordsByMac[device.deviceAddress]
          // Surface devices advertising WaveLink TXT, or already connected P2P peers
          if (txt != null || device.status == WifiP2pDevice.CONNECTED) {
            upsertP2pDevice(device, txt, now)
          }
        }
      }
    } catch (_: SecurityException) {}
  }

  @SuppressLint("MissingPermission")
  private fun requestConnectionInfo() {
    val mgr = manager ?: return
    val ch = channel ?: return
    if (!hasPermission()) return
    try {
      mgr.requestConnectionInfo(ch) { info: WifiP2pInfo? ->
        if (info == null) return@requestConnectionInfo
        val state =
          WifiDirectConnectionState(
            groupFormed = info.groupFormed,
            isGroupOwner = info.isGroupOwner,
            groupOwnerIp = info.groupOwnerAddress?.hostAddress,
          )
        _connectionState.value = state
        onGroupConnected(state)
        requestCurrentPeers()
      }
    } catch (_: SecurityException) {}
  }

  private fun upsertP2pDevice(
    device: WifiP2pDevice,
    txt: Map<String, String>?,
    timestamp: Long = System.currentTimeMillis(),
  ) {
    val peerId = txt?.get("id")?.takeIf { it.isNotBlank() } ?: "p2p_${device.deviceAddress}"
    if (peerId == localDeviceId) return

    val callsign =
      txt?.get("name")?.takeIf { it.isNotBlank() }
        ?: device.deviceName.takeIf { it.isNotBlank() }
        ?: "Direct Peer"
    val audioPort = txt?.get("aport")?.toIntOrNull() ?: ControlProtocol.AUDIO_PORT
    val activeChannel = txt?.get("ch")?.takeIf { it.isNotBlank() }
    val isConnected = device.status == WifiP2pDevice.CONNECTED
    val connState = _connectionState.value
    val resolvedIp =
      if (isConnected && connState.groupFormed && !connState.isGroupOwner) {
        connState.groupOwnerIp
      } else {
        null
      }

    val peer =
      DiscoveredPeer(
        peerId = peerId,
        callsign = callsign,
        hostAddress = resolvedIp,
        controlPort = ControlProtocol.CONTROL_PORT,
        audioPort = audioPort,
        p2pDeviceAddress = device.deviceAddress,
        p2pConnected = isConnected,
        transport = TransportType.WIFI_DIRECT,
        activeChannel = activeChannel,
        lastSeenMs = timestamp,
      )
    _peers.update { it + (peerId to peer) }
  }

  @SuppressLint("MissingPermission")
  private fun clearServices() {
    val mgr = manager ?: return
    val ch = channel ?: return
    try {
      mgr.clearLocalServices(ch, null)
      mgr.clearServiceRequests(ch, null)
    } catch (_: Exception) {}
  }

  private fun hasPermission(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    }
  }

  companion object {
    private const val TAG = "WifiDirectDiscovery"
  }
}

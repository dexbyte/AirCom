package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.example.model.DiscoveredPeer
import com.example.model.TransportType
import java.net.Inet4Address
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MdnsDiscoveryManager(
  private val context: Context,
  private val scope: CoroutineScope,
) {
  private val nsdManager: NsdManager? =
    context.getSystemService(Context.NSD_SERVICE) as? NsdManager
  private val wifiManager: WifiManager? =
    context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

  private var multicastLock: WifiManager.MulticastLock? = null
  private var registrationListener: NsdManager.RegistrationListener? = null
  private var discoveryListener: NsdManager.DiscoveryListener? = null
  private val resolveExecutor = Executors.newSingleThreadExecutor()
  private val resolveMutex = Mutex()
  private val activeInfoCallbacks = mutableMapOf<String, Any>()

  private val _peers = MutableStateFlow<Map<String, DiscoveredPeer>>(emptyMap())
  val peers: StateFlow<Map<String, DiscoveredPeer>> = _peers.asStateFlow()

  private val _isRegistered = MutableStateFlow(false)
  val isRegistered: StateFlow<Boolean> = _isRegistered.asStateFlow()

  private val _isDiscovering = MutableStateFlow(false)
  val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

  private var localDeviceId: String = ""
  private var localCallsign: String = ""
  private var localChannel: String? = null
  private var restartJob: Job? = null

  fun start(deviceId: String, callsign: String, activeChannel: String?) {
    localDeviceId = deviceId
    localCallsign = callsign
    localChannel = activeChannel
    acquireMulticastLock()
    registerService(deviceId, callsign, activeChannel)
    startDiscovery()
  }

  fun updateMetadata(deviceId: String, callsign: String, activeChannel: String?) {
    if (localDeviceId == deviceId && localCallsign == callsign && localChannel == activeChannel) {
      return
    }
    localDeviceId = deviceId
    localCallsign = callsign
    localChannel = activeChannel
    if (_isDiscovering.value || _isRegistered.value) {
      unregisterService()
      registerService(deviceId, callsign, activeChannel)
    }
  }

  fun restartDiscovery() {
    restartJob?.cancel()
    restartJob =
      scope.launch(Dispatchers.IO) {
        stopDiscovery()
        delay(250)
        startDiscovery()
      }
  }

  fun stop() {
    restartJob?.cancel()
    stopDiscovery()
    unregisterService()
    releaseMulticastLock()
    _peers.value = emptyMap()
  }

  private fun acquireMulticastLock() {
    try {
      if (multicastLock == null) {
        multicastLock =
          wifiManager?.createMulticastLock("WaveLinkMdnsLock")?.apply {
            setReferenceCounted(false)
          }
      }
      if (multicastLock?.isHeld == false) {
        multicastLock?.acquire()
      }
    } catch (e: Exception) {
      Log.w(TAG, "MulticastLock acquire failed", e)
    }
  }

  private fun releaseMulticastLock() {
    try {
      if (multicastLock?.isHeld == true) {
        multicastLock?.release()
      }
    } catch (_: Exception) {}
  }

  private fun registerService(deviceId: String, callsign: String, activeChannel: String?) {
    val manager = nsdManager ?: return
    if (deviceId.isBlank()) return

    val serviceInfo =
      NsdServiceInfo().apply {
        serviceName = "WaveLink-$deviceId"
        serviceType = ControlProtocol.SERVICE_TYPE
        port = ControlProtocol.CONTROL_PORT
        setAttribute("id", deviceId)
        setAttribute("name", callsign.take(24))
        setAttribute("aport", ControlProtocol.AUDIO_PORT.toString())
        if (!activeChannel.isNullOrBlank()) {
          setAttribute("ch", activeChannel.take(24))
        }
      }

    val listener =
      object : NsdManager.RegistrationListener {
        override fun onServiceRegistered(info: NsdServiceInfo) {
          _isRegistered.value = true
        }

        override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
          _isRegistered.value = false
          Log.w(TAG, "NSD registration failed: $errorCode")
        }

        override fun onServiceUnregistered(arg0: NsdServiceInfo) {
          _isRegistered.value = false
        }

        override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
          Log.w(TAG, "NSD unregistration failed: $errorCode")
        }
      }

    registrationListener = listener
    try {
      manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
    } catch (e: Exception) {
      Log.w(TAG, "registerService failed", e)
    }
  }

  private fun unregisterService() {
    val manager = nsdManager ?: return
    val listener = registrationListener ?: return
    registrationListener = null
    _isRegistered.value = false
    try {
      manager.unregisterService(listener)
    } catch (_: Exception) {}
  }

  private fun startDiscovery() {
    val manager = nsdManager ?: return
    if (_isDiscovering.value) return

    val listener =
      object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String) {
          _isDiscovering.value = true
        }

        override fun onServiceFound(service: NsdServiceInfo) {
          if (!service.serviceType.contains("_wavelink")) return
          if (service.serviceName == "WaveLink-$localDeviceId") return
          resolveFoundService(service)
        }

        override fun onServiceLost(service: NsdServiceInfo) {
          val lostName = service.serviceName
          unregisterInfoCallback(lostName)
          _peers.update { current ->
            current.filterValues { peer -> "WaveLink-${peer.peerId}" != lostName }
          }
        }

        override fun onDiscoveryStopped(serviceType: String) {
          _isDiscovering.value = false
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
          _isDiscovering.value = false
          Log.w(TAG, "NSD startDiscovery failed: $errorCode")
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
          _isDiscovering.value = false
        }
      }

    discoveryListener = listener
    try {
      manager.discoverServices(ControlProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    } catch (e: Exception) {
      _isDiscovering.value = false
      Log.w(TAG, "discoverServices failed", e)
    }
  }

  private fun stopDiscovery() {
    val manager = nsdManager ?: return
    clearInfoCallbacks()
    val listener = discoveryListener ?: return
    discoveryListener = null
    _isDiscovering.value = false
    try {
      manager.stopServiceDiscovery(listener)
    } catch (_: Exception) {}
  }

  private fun resolveFoundService(service: NsdServiceInfo) {
    val manager = nsdManager ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val key = service.serviceName
      if (activeInfoCallbacks.containsKey(key)) return
      val callback =
        object : NsdManager.ServiceInfoCallback {
          override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
            activeInfoCallbacks.remove(key)
          }

          override fun onServiceUpdated(info: NsdServiceInfo) {
            val host =
              info.hostAddresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?: info.hostAddresses.firstOrNull { !it.isLoopbackAddress }
            handleResolvedService(info, host?.hostAddress)
          }

          override fun onServiceLost() {
            activeInfoCallbacks.remove(key)
          }

          override fun onServiceInfoCallbackUnregistered() {
            activeInfoCallbacks.remove(key)
          }
        }
      activeInfoCallbacks[key] = callback
      try {
        manager.registerServiceInfoCallback(service, resolveExecutor, callback)
      } catch (e: Exception) {
        activeInfoCallbacks.remove(key)
        Log.w(TAG, "registerServiceInfoCallback failed", e)
      }
    } else {
      scope.launch(Dispatchers.IO) {
        resolveMutex.withLock {
          try {
            @Suppress("DEPRECATION")
            manager.resolveService(
              service,
              object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                  Log.w(TAG, "resolveService failed: $errorCode")
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                  @Suppress("DEPRECATION") val hostAddress = resolved.host?.hostAddress
                  handleResolvedService(resolved, hostAddress)
                }
              },
            )
            delay(150)
          } catch (e: Exception) {
            Log.w(TAG, "resolveService exception", e)
          }
        }
      }
    }
  }

  private fun unregisterInfoCallback(serviceName: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val manager = nsdManager ?: return
      val cb = activeInfoCallbacks.remove(serviceName) as? NsdManager.ServiceInfoCallback
      if (cb != null) {
        try {
          manager.unregisterServiceInfoCallback(cb)
        } catch (_: Exception) {}
      }
    }
  }

  private fun clearInfoCallbacks() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val manager = nsdManager ?: return
      activeInfoCallbacks.values.forEach { cb ->
        (cb as? NsdManager.ServiceInfoCallback)?.let {
          try {
            manager.unregisterServiceInfoCallback(it)
          } catch (_: Exception) {}
        }
      }
      activeInfoCallbacks.clear()
    }
  }

  private fun handleResolvedService(info: NsdServiceInfo, hostAddress: String?) {
    if (hostAddress.isNullOrBlank()) return
    val attrs = info.attributes
    val peerId =
      attrs["id"]?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotBlank() }
        ?: info.serviceName.removePrefix("WaveLink-")
    if (peerId.isBlank() || peerId == localDeviceId) return

    val callsign =
      attrs["name"]?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotBlank() }
        ?: info.serviceName
    val audioPort =
      attrs["aport"]?.let { String(it, Charsets.UTF_8) }?.toIntOrNull()
        ?: ControlProtocol.AUDIO_PORT
    val channel = attrs["ch"]?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotBlank() }

    val peer =
      DiscoveredPeer(
        peerId = peerId,
        callsign = callsign,
        hostAddress = hostAddress,
        controlPort = info.port.takeIf { it > 0 } ?: ControlProtocol.CONTROL_PORT,
        audioPort = audioPort,
        transport = TransportType.LAN_MDNS,
        activeChannel = channel,
        lastSeenMs = System.currentTimeMillis(),
      )
    _peers.update { it + (peerId to peer) }
  }

  companion object {
    private const val TAG = "MdnsDiscoveryManager"
  }
}

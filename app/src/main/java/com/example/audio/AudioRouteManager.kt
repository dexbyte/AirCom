package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.model.AudioRoute
import com.example.model.AudioRouteState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pure routing policy helpers so route priority and hot-plug transitions can be unit-tested on JVM.
 */
object AudioRoutePolicy {

  /**
   * Computes the ordered list of user-selectable routes for the connected device types.
   * Priority order: Bluetooth -> Wired/USB Headset -> Earpiece -> Speaker.
   */
  fun buildAvailableRoutes(
    hasBluetooth: Boolean,
    hasWiredHeadset: Boolean,
    hasEarpiece: Boolean = true,
  ): List<AudioRoute> {
    return buildList {
      if (hasBluetooth) add(AudioRoute.BLUETOOTH)
      if (hasWiredHeadset) add(AudioRoute.WIRED_HEADSET)
      if (hasEarpiece) add(AudioRoute.EARPIECE)
      add(AudioRoute.SPEAKER)
    }
  }

  /**
   * Resolves the initial route when a session starts.
   * Always prefers an active Bluetooth or wired headset over blasting the speakerphone;
   * only falls back to speakerphoneDefault when no headset is connected.
   */
  fun resolveInitialRoute(
    availableRoutes: List<AudioRoute>,
    speakerphoneDefault: Boolean,
  ): AudioRoute {
    return when {
      AudioRoute.BLUETOOTH in availableRoutes -> AudioRoute.BLUETOOTH
      AudioRoute.WIRED_HEADSET in availableRoutes -> AudioRoute.WIRED_HEADSET
      speakerphoneDefault && AudioRoute.SPEAKER in availableRoutes -> AudioRoute.SPEAKER
      AudioRoute.EARPIECE in availableRoutes -> AudioRoute.EARPIECE
      else -> AudioRoute.SPEAKER
    }
  }

  /**
   * Resolves the target route for a simple two-state toggle (e.g. notification button or
   * when only Speaker + one non-speaker output exist).
   * Switching off Speaker NEVER forces the phone earpiece while Bluetooth or a headset is connected.
   */
  fun resolveToggleTarget(
    currentRoute: AudioRoute,
    availableRoutes: List<AudioRoute>,
  ): AudioRoute {
    return if (currentRoute == AudioRoute.SPEAKER) {
      when {
        AudioRoute.BLUETOOTH in availableRoutes -> AudioRoute.BLUETOOTH
        AudioRoute.WIRED_HEADSET in availableRoutes -> AudioRoute.WIRED_HEADSET
        AudioRoute.EARPIECE in availableRoutes -> AudioRoute.EARPIECE
        else -> AudioRoute.SPEAKER
      }
    } else {
      AudioRoute.SPEAKER
    }
  }

  /**
   * Handles audio device plug/unplug events during an active call.
   * Automatically moves audio to newly connected headsets and falls back cleanly on disconnect.
   */
  fun resolveRouteAfterDeviceChange(
    currentRoute: AudioRoute,
    previousAvailable: List<AudioRoute>,
    newAvailable: List<AudioRoute>,
    speakerphoneDefault: Boolean,
  ): AudioRoute {
    val btJustConnected =
      AudioRoute.BLUETOOTH in newAvailable && AudioRoute.BLUETOOTH !in previousAvailable
    val wiredJustConnected =
      AudioRoute.WIRED_HEADSET in newAvailable && AudioRoute.WIRED_HEADSET !in previousAvailable

    return when {
      btJustConnected -> AudioRoute.BLUETOOTH
      wiredJustConnected && currentRoute != AudioRoute.BLUETOOTH -> AudioRoute.WIRED_HEADSET
      currentRoute in newAvailable -> currentRoute
      else -> resolveInitialRoute(newAvailable, speakerphoneDefault)
    }
  }
}

/**
 * Manages VoIP communication audio focus and device routing across Android 7–16+.
 * Uses setCommunicationDevice() on Android 12+ and Bluetooth SCO fallback on Android 11 and below.
 */
class AudioRouteManager(private val context: Context) {

  private val audioManager: AudioManager? =
    context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

  private val mainHandler = Handler(Looper.getMainLooper())
  private val _routeState = MutableStateFlow(AudioRouteState())
  val routeState: StateFlow<AudioRouteState> = _routeState.asStateFlow()

  private var isActive = false
  private var speakerphoneDefault = true
  private var previousAudioMode: Int = AudioManager.MODE_NORMAL
  private var bluetoothScoStarted = false
  private var focusRequest: AudioFocusRequest? = null
  private var communicationDeviceListener: Any? = null

  private val audioDeviceCallback =
    object : AudioDeviceCallback() {
      override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
        if (!isActive) return
        handleDevicesChanged()
      }

      override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
        if (!isActive) return
        handleDevicesChanged()
      }
    }

  fun startSession(preferSpeakerWhenNoHeadset: Boolean) {
    val am = audioManager ?: return
    speakerphoneDefault = preferSpeakerWhenNoHeadset
    isActive = true

    try {
      previousAudioMode = am.mode
      requestCommunicationFocus(am)
      am.mode = AudioManager.MODE_IN_COMMUNICATION
    } catch (e: Exception) {
      Log.w(TAG, "Failed to enter MODE_IN_COMMUNICATION", e)
    }

    registerCallbacks(am)

    val snapshot = inspectDevices(am)
    val initialRoute =
      AudioRoutePolicy.resolveInitialRoute(
        availableRoutes = snapshot.availableRoutes,
        speakerphoneDefault = preferSpeakerWhenNoHeadset,
      )
    applyRouteInternal(am, initialRoute, snapshot)
  }

  fun selectRoute(route: AudioRoute) {
    val am = audioManager ?: return
    if (!isActive) return
    val snapshot = inspectDevices(am)
    val target =
      if (route in snapshot.availableRoutes) route
      else AudioRoutePolicy.resolveInitialRoute(snapshot.availableRoutes, speakerphoneDefault)
    applyRouteInternal(am, target, snapshot)
  }

  fun toggleSpeakerRoute() {
    val am = audioManager ?: return
    if (!isActive) return
    val snapshot = inspectDevices(am)
    val target =
      AudioRoutePolicy.resolveToggleTarget(
        currentRoute = _routeState.value.activeRoute,
        availableRoutes = snapshot.availableRoutes,
      )
    applyRouteInternal(am, target, snapshot)
  }

  fun setSpeakerphoneFallback(enabled: Boolean) {
    if (enabled) {
      selectRoute(AudioRoute.SPEAKER)
    } else {
      val snapshot = audioManager?.let { inspectDevices(it) }
      val target =
        if (snapshot != null) {
          AudioRoutePolicy.resolveToggleTarget(AudioRoute.SPEAKER, snapshot.availableRoutes)
        } else {
          AudioRoute.EARPIECE
        }
      selectRoute(target)
    }
  }

  fun stopSession() {
    if (!isActive) return
    isActive = false
    val am = audioManager ?: return

    unregisterCallbacks(am)
    stopLegacyBluetoothSco(am)
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        am.clearCommunicationDevice()
      } else {
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = false
      }
      am.mode = previousAudioMode
    } catch (e: Exception) {
      Log.w(TAG, "Failed to restore audio mode", e)
    }
    abandonCommunicationFocus(am)
  }

  private fun handleDevicesChanged() {
    val am = audioManager ?: return
    if (!isActive) return
    val prevState = _routeState.value
    val snapshot = inspectDevices(am)
    val resolvedRoute =
      AudioRoutePolicy.resolveRouteAfterDeviceChange(
        currentRoute = prevState.activeRoute,
        previousAvailable = prevState.availableRoutes,
        newAvailable = snapshot.availableRoutes,
        speakerphoneDefault = speakerphoneDefault,
      )
    if (resolvedRoute != prevState.activeRoute ||
        snapshot.availableRoutes != prevState.availableRoutes ||
        snapshot.bluetoothDeviceName != prevState.bluetoothDeviceName
    ) {
      applyRouteInternal(am, resolvedRoute, snapshot)
    }
  }

  private fun applyRouteInternal(
    am: AudioManager,
    target: AudioRoute,
    snapshot: DeviceSnapshot,
  ) {
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val device = findTargetCommunicationDevice(snapshot.commDevices, target)
        if (device != null) {
          val ok = am.setCommunicationDevice(device)
          if (!ok) {
            Log.w(TAG, "setCommunicationDevice returned false for $target; clearing to system default")
            am.clearCommunicationDevice()
          }
        } else {
          // Letting the system decide avoids forcing the physical earpiece over BT headsets.
          am.clearCommunicationDevice()
          if (target == AudioRoute.SPEAKER) {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = true
          }
        }
      } else {
        when (target) {
          AudioRoute.BLUETOOTH -> {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
            startLegacyBluetoothSco(am)
          }
          AudioRoute.SPEAKER -> {
            stopLegacyBluetoothSco(am)
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = true
          }
          AudioRoute.WIRED_HEADSET,
          AudioRoute.EARPIECE -> {
            stopLegacyBluetoothSco(am)
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
          }
        }
      }
    } catch (e: Exception) {
      Log.w(TAG, "Failed applying audio route $target", e)
    }

    _routeState.value =
      AudioRouteState(
        activeRoute = target,
        availableRoutes = snapshot.availableRoutes,
        bluetoothDeviceName = snapshot.bluetoothDeviceName,
      )
  }

  private fun findTargetCommunicationDevice(
    commDevices: List<AudioDeviceInfo>,
    target: AudioRoute,
  ): AudioDeviceInfo? {
    return when (target) {
      AudioRoute.BLUETOOTH ->
        pickFirstByTypePriority(commDevices, BLUETOOTH_TYPE_PRIORITY)
      AudioRoute.WIRED_HEADSET ->
        pickFirstByTypePriority(commDevices, WIRED_TYPE_PRIORITY)
      AudioRoute.EARPIECE ->
        commDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
      AudioRoute.SPEAKER ->
        commDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    }
  }

  private fun inspectDevices(am: AudioManager): DeviceSnapshot {
    val outputDevices =
      try {
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
      } catch (_: Exception) {
        emptyList()
      }

    val commDevices =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        try {
          am.availableCommunicationDevices
        } catch (_: Exception) {
          emptyList()
        }
      } else {
        emptyList()
      }

    val btDevice =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        pickFirstByTypePriority(commDevices, BLUETOOTH_TYPE_PRIORITY)
          ?: pickFirstByTypePriority(outputDevices, LEGACY_BLUETOOTH_OUTPUT_TYPES)
      } else {
        pickFirstByTypePriority(outputDevices, LEGACY_BLUETOOTH_OUTPUT_TYPES)
      }

    val hasWired =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        pickFirstByTypePriority(commDevices, WIRED_TYPE_PRIORITY) != null ||
          pickFirstByTypePriority(outputDevices, WIRED_TYPE_PRIORITY) != null
      } else {
        pickFirstByTypePriority(outputDevices, WIRED_TYPE_PRIORITY) != null
      }

    val hasEarpiece =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && commDevices.isNotEmpty()) {
        commDevices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
      } else {
        outputDevices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE } ||
          context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)
      }

    val btName =
      btDevice?.productName?.toString()?.trim()?.takeIf { name ->
        name.isNotEmpty() && !name.equals(Build.MODEL, ignoreCase = true)
      }

    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = btDevice != null,
        hasWiredHeadset = hasWired,
        hasEarpiece = hasEarpiece,
      )

    return DeviceSnapshot(
      commDevices = commDevices,
      availableRoutes = routes,
      bluetoothDeviceName = btName,
    )
  }

  private fun pickFirstByTypePriority(
    devices: List<AudioDeviceInfo>,
    priorityTypes: IntArray,
  ): AudioDeviceInfo? {
    for (type in priorityTypes) {
      val match = devices.firstOrNull { it.type == type }
      if (match != null) return match
    }
    return null
  }

  private fun startLegacyBluetoothSco(am: AudioManager) {
    try {
      if (!bluetoothScoStarted) {
        @Suppress("DEPRECATION")
        am.startBluetoothSco()
        bluetoothScoStarted = true
      }
      @Suppress("DEPRECATION")
      am.isBluetoothScoOn = true
    } catch (e: Exception) {
      Log.w(TAG, "startBluetoothSco failed", e)
    }
  }

  private fun stopLegacyBluetoothSco(am: AudioManager) {
    try {
      @Suppress("DEPRECATION")
      am.isBluetoothScoOn = false
      if (bluetoothScoStarted) {
        @Suppress("DEPRECATION")
        am.stopBluetoothSco()
        bluetoothScoStarted = false
      }
    } catch (e: Exception) {
      Log.w(TAG, "stopBluetoothSco failed", e)
    }
  }

  private fun requestCommunicationFocus(am: AudioManager) {
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val attrs =
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req =
          AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener({}, mainHandler)
            .build()
        focusRequest = req
        am.requestAudioFocus(req)
      } else {
        @Suppress("DEPRECATION")
        am.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
      }
    } catch (e: Exception) {
      Log.w(TAG, "AudioFocus request failed", e)
    }
  }

  private fun abandonCommunicationFocus(am: AudioManager) {
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        focusRequest?.let { am.abandonAudioFocusRequest(it) }
        focusRequest = null
      } else {
        @Suppress("DEPRECATION")
        am.abandonAudioFocus(null)
      }
    } catch (_: Exception) {}
  }

  private fun registerCallbacks(am: AudioManager) {
    try {
      am.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
    } catch (_: Exception) {}

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && communicationDeviceListener == null) {
      val listener =
        AudioManager.OnCommunicationDeviceChangedListener { device ->
          if (!isActive || device == null) return@OnCommunicationDeviceChangedListener
          val snapshot = inspectDevices(am)
          val reportedRoute = mapDeviceTypeToRoute(device.type)
          if (reportedRoute != null) {
            _routeState.value =
              AudioRouteState(
                activeRoute = reportedRoute,
                availableRoutes = snapshot.availableRoutes,
                bluetoothDeviceName = snapshot.bluetoothDeviceName,
              )
          }
        }
      communicationDeviceListener = listener
      try {
        am.addOnCommunicationDeviceChangedListener({ command -> mainHandler.post(command) }, listener)
      } catch (_: Exception) {}
    }
  }

  private fun unregisterCallbacks(am: AudioManager) {
    try {
      am.unregisterAudioDeviceCallback(audioDeviceCallback)
    } catch (_: Exception) {}

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val listener =
        communicationDeviceListener as? AudioManager.OnCommunicationDeviceChangedListener
      if (listener != null) {
        try {
          am.removeOnCommunicationDeviceChangedListener(listener)
        } catch (_: Exception) {}
      }
      communicationDeviceListener = null
    }
  }

  private fun mapDeviceTypeToRoute(type: Int): AudioRoute? {
    return when {
      type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.SPEAKER
      type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute.EARPIECE
      type in BLUETOOTH_TYPE_PRIORITY || type in LEGACY_BLUETOOTH_OUTPUT_TYPES -> AudioRoute.BLUETOOTH
      type in WIRED_TYPE_PRIORITY -> AudioRoute.WIRED_HEADSET
      else -> null
    }
  }

  private data class DeviceSnapshot(
    val commDevices: List<AudioDeviceInfo>,
    val availableRoutes: List<AudioRoute>,
    val bluetoothDeviceName: String?,
  )

  companion object {
    private const val TAG = "AudioRouteManager"

    private val BLUETOOTH_TYPE_PRIORITY =
      buildList {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(AudioDeviceInfo.TYPE_BLE_HEADSET)
          }
          add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            add(AudioDeviceInfo.TYPE_HEARING_AID)
          }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
          }
        }
        .toIntArray()

    private val LEGACY_BLUETOOTH_OUTPUT_TYPES =
      buildList {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(AudioDeviceInfo.TYPE_BLE_HEADSET)
          }
          add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
          add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            add(AudioDeviceInfo.TYPE_HEARING_AID)
          }
        }
        .toIntArray()

    private val WIRED_TYPE_PRIORITY =
      buildList {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
          }
          add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
          add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        }
        .toIntArray()
  }
}

package com.example

import com.example.audio.AudioRoutePolicy
import com.example.model.AudioRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioRoutePolicyTest {

  @Test
  fun buildAvailableRoutes_ordersByPriority() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = true,
        hasWiredHeadset = true,
        hasEarpiece = true,
      )
    assertEquals(
      listOf(
        AudioRoute.BLUETOOTH,
        AudioRoute.WIRED_HEADSET,
        AudioRoute.EARPIECE,
        AudioRoute.SPEAKER,
      ),
      routes,
    )
  }

  @Test
  fun buildAvailableRoutes_omitsAbsentEarpieceAndHeadsets() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = false,
        hasWiredHeadset = false,
        hasEarpiece = false,
      )
    assertEquals(listOf(AudioRoute.SPEAKER), routes)
  }

  @Test
  fun resolveInitialRoute_prefersBluetoothOverSpeakerDefault() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = true,
        hasWiredHeadset = true,
        hasEarpiece = true,
      )
    assertEquals(
      AudioRoute.BLUETOOTH,
      AudioRoutePolicy.resolveInitialRoute(routes, speakerphoneDefault = true),
    )
    assertEquals(
      AudioRoute.BLUETOOTH,
      AudioRoutePolicy.resolveInitialRoute(routes, speakerphoneDefault = false),
    )
  }

  @Test
  fun resolveInitialRoute_prefersWiredHeadsetWhenNoBluetooth() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = false,
        hasWiredHeadset = true,
        hasEarpiece = true,
      )
    assertEquals(
      AudioRoute.WIRED_HEADSET,
      AudioRoutePolicy.resolveInitialRoute(routes, speakerphoneDefault = true),
    )
  }

  @Test
  fun resolveInitialRoute_usesSpeakerPreferenceWhenNoHeadset() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = false,
        hasWiredHeadset = false,
        hasEarpiece = true,
      )
    assertEquals(
      AudioRoute.SPEAKER,
      AudioRoutePolicy.resolveInitialRoute(routes, speakerphoneDefault = true),
    )
    assertEquals(
      AudioRoute.EARPIECE,
      AudioRoutePolicy.resolveInitialRoute(routes, speakerphoneDefault = false),
    )
  }

  @Test
  fun resolveToggleTarget_fromSpeakerPrefersBluetoothNotEarpiece() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = true,
        hasWiredHeadset = false,
        hasEarpiece = true,
      )
    assertEquals(
      AudioRoute.BLUETOOTH,
      AudioRoutePolicy.resolveToggleTarget(AudioRoute.SPEAKER, routes),
    )
  }

  @Test
  fun resolveToggleTarget_fromSpeakerPrefersWiredHeadsetWhenNoBluetooth() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = false,
        hasWiredHeadset = true,
        hasEarpiece = true,
      )
    assertEquals(
      AudioRoute.WIRED_HEADSET,
      AudioRoutePolicy.resolveToggleTarget(AudioRoute.SPEAKER, routes),
    )
  }

  @Test
  fun resolveToggleTarget_fromSpeakerFallsBackToEarpieceWithoutHeadset() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = false,
        hasWiredHeadset = false,
        hasEarpiece = true,
      )
    assertEquals(
      AudioRoute.EARPIECE,
      AudioRoutePolicy.resolveToggleTarget(AudioRoute.SPEAKER, routes),
    )
  }

  @Test
  fun resolveToggleTarget_fromAnyNonSpeakerSwitchesToSpeaker() {
    val routes =
      AudioRoutePolicy.buildAvailableRoutes(
        hasBluetooth = true,
        hasWiredHeadset = true,
        hasEarpiece = true,
      )
    assertEquals(
      AudioRoute.SPEAKER,
      AudioRoutePolicy.resolveToggleTarget(AudioRoute.BLUETOOTH, routes),
    )
    assertEquals(
      AudioRoute.SPEAKER,
      AudioRoutePolicy.resolveToggleTarget(AudioRoute.WIRED_HEADSET, routes),
    )
    assertEquals(
      AudioRoute.SPEAKER,
      AudioRoutePolicy.resolveToggleTarget(AudioRoute.EARPIECE, routes),
    )
  }

  @Test
  fun resolveRouteAfterDeviceChange_switchesToNewlyConnectedBluetooth() {
    val before = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
    val after = listOf(AudioRoute.BLUETOOTH, AudioRoute.EARPIECE, AudioRoute.SPEAKER)

    assertEquals(
      AudioRoute.BLUETOOTH,
      AudioRoutePolicy.resolveRouteAfterDeviceChange(
        currentRoute = AudioRoute.EARPIECE,
        previousAvailable = before,
        newAvailable = after,
        speakerphoneDefault = true,
      ),
    )
  }

  @Test
  fun resolveRouteAfterDeviceChange_fallsBackCleanlyOnBluetoothDisconnect() {
    val before = listOf(AudioRoute.BLUETOOTH, AudioRoute.EARPIECE, AudioRoute.SPEAKER)
    val after = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)

    assertEquals(
      AudioRoute.EARPIECE,
      AudioRoutePolicy.resolveRouteAfterDeviceChange(
        currentRoute = AudioRoute.BLUETOOTH,
        previousAvailable = before,
        newAvailable = after,
        speakerphoneDefault = false,
      ),
    )
    assertEquals(
      AudioRoute.SPEAKER,
      AudioRoutePolicy.resolveRouteAfterDeviceChange(
        currentRoute = AudioRoute.BLUETOOTH,
        previousAvailable = before,
        newAvailable = after,
        speakerphoneDefault = true,
      ),
    )
  }

  @Test
  fun resolveRouteAfterDeviceChange_keepsUserSelectedRouteWhenStillAvailable() {
    val routes = listOf(AudioRoute.BLUETOOTH, AudioRoute.EARPIECE, AudioRoute.SPEAKER)

    assertEquals(
      AudioRoute.EARPIECE,
      AudioRoutePolicy.resolveRouteAfterDeviceChange(
        currentRoute = AudioRoute.EARPIECE,
        previousAvailable = routes,
        newAvailable = routes,
        speakerphoneDefault = true,
      ),
    )
  }
}

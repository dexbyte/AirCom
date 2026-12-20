package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.IntercomSessionState
import com.example.ui.IntercomViewModel
import com.example.ui.components.ActiveSessionDeck
import com.example.ui.components.ActiveSessionMiniBar
import com.example.ui.components.IncomingCallBanner
import com.example.ui.screens.ChannelsScreen
import com.example.ui.screens.PeersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.WaveLinkTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      WaveLinkTheme {
        WaveLinkApp()
      }
    }
  }
}

private data class TopLevelDestination(
  val route: String,
  val labelRes: Int,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

private val DESTINATIONS =
  listOf(
    TopLevelDestination(
      route = ROUTE_PEERS,
      labelRes = R.string.nav_peers,
      selectedIcon = Icons.Rounded.WifiTethering,
      unselectedIcon = Icons.Outlined.WifiTethering,
      testTag = "nav_peers_tab",
    ),
    TopLevelDestination(
      route = ROUTE_CHANNELS,
      labelRes = R.string.nav_channels,
      selectedIcon = Icons.Rounded.Groups,
      unselectedIcon = Icons.Outlined.Groups,
      testTag = "nav_channels_tab",
    ),
    TopLevelDestination(
      route = ROUTE_SETTINGS,
      labelRes = R.string.nav_settings,
      selectedIcon = Icons.Rounded.Settings,
      unselectedIcon = Icons.Outlined.Settings,
      testTag = "nav_settings_tab",
    ),
  )

const val ROUTE_PEERS = "peers"
const val ROUTE_CHANNELS = "channels"
const val ROUTE_SETTINGS = "settings"

@Composable
fun WaveLinkApp(viewModel: IntercomViewModel = viewModel()) {
  val peers by viewModel.peers.collectAsStateWithLifecycle()
  val channels by viewModel.channels.collectAsStateWithLifecycle()
  val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
  val audioLevels by viewModel.audioLevels.collectAsStateWithLifecycle()
  val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
  val preferences by viewModel.preferences.collectAsStateWithLifecycle()
  val permissions by viewModel.permissions.collectAsStateWithLifecycle()
  val isDeckExpanded by viewModel.isSessionDeckExpanded.collectAsStateWithLifecycle()

  val permissionLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
      viewModel.onPermissionsUpdated()
    }

  val requestRequiredPermissions: () -> Unit = {
    val perms =
      buildList {
          add(Manifest.permission.RECORD_AUDIO)
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.POST_NOTIFICATIONS)
          } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
          }
        }
        .toTypedArray()
    permissionLauncher.launch(perms)
  }

  LaunchedEffect(Unit) {
    viewModel.onPermissionsUpdated()
  }

  val navController = rememberNavController()
  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_PEERS

  val isSessionActiveOrConnecting =
    sessionState is IntercomSessionState.ActiveDirect ||
      sessionState is IntercomSessionState.ActiveChannel ||
      sessionState is IntercomSessionState.RingingOutgoing ||
      sessionState is IntercomSessionState.LinkingP2p

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 600.dp

    Row(modifier = Modifier.fillMaxSize()) {
      if (useNavigationRail) {
        NavigationRail(modifier = Modifier.fillMaxHeight()) {
          DESTINATIONS.forEach { dest ->
            val selected = currentRoute == dest.route
            NavigationRailItem(
              selected = selected,
              onClick = {
                navController.navigate(dest.route) {
                  popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                  launchSingleTop = true
                  restoreState = true
                }
              },
              icon = {
                DestinationIcon(dest, selected, peers.size)
              },
              label = { Text(stringResource(dest.labelRes)) },
              modifier = Modifier.testTag(dest.testTag),
            )
          }
        }
      }

      Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
          Column(modifier = if (useNavigationRail) Modifier.navigationBarsPadding() else Modifier) {
            AnimatedVisibility(
              visible = isSessionActiveOrConnecting && !isDeckExpanded,
            ) {
              ActiveSessionMiniBar(
                sessionState = sessionState,
                onExpand = { viewModel.setSessionDeckExpanded(true) },
                onToggleMute = { viewModel.toggleMute() },
                onEndSession = { viewModel.endSession() },
              )
            }
            if (!useNavigationRail) {
              NavigationBar {
                DESTINATIONS.forEach { dest ->
                  val selected = currentRoute == dest.route
                  NavigationBarItem(
                    selected = selected,
                    onClick = {
                      navController.navigate(dest.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                      }
                    },
                    icon = { DestinationIcon(dest, selected, peers.size) },
                    label = { Text(stringResource(dest.labelRes)) },
                    modifier = Modifier.testTag(dest.testTag),
                  )
                }
              }
            }
          }
        },
      ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
          NavHost(
            navController = navController,
            startDestination = ROUTE_PEERS,
            modifier = Modifier.fillMaxSize(),
          ) {
            composable(ROUTE_PEERS) {
              PeersScreen(
                callsign = preferences.callsign,
                peers = peers,
                diagnostics = diagnostics,
                permissions = permissions,
                audioClarityEnabled =
                  preferences.noiseCancellationEnabled || preferences.windFilterEnabled,
                onRequestPermissions = requestRequiredPermissions,
                onRefresh = { viewModel.refreshDiscovery() },
                onCallPeer = { viewModel.callPeer(it) },
              )
            }
            composable(ROUTE_CHANNELS) {
              ChannelsScreen(
                channels = channels,
                permissions = permissions,
                onJoinChannel = { viewModel.joinChannel(it) },
                onCreateAndJoinChannel = { viewModel.createAndJoinChannel(it) },
                onDeleteCustomChannel = { viewModel.removeCustomChannel(it) },
                onOpenActiveDeck = { viewModel.setSessionDeckExpanded(true) },
                onRequestPermissions = requestRequiredPermissions,
              )
            }
            composable(ROUTE_SETTINGS) {
              SettingsScreen(
                preferences = preferences,
                diagnostics = diagnostics,
                permissions = permissions,
                onSaveCallsign = { viewModel.updateCallsign(it) },
                onDefaultTalkModeChanged = { viewModel.updateDefaultTalkMode(it) },
                onSpeakerphoneDefaultChanged = { viewModel.updateSpeakerphoneDefault(it) },
                onRogerBeepChanged = { viewModel.updateRogerBeepEnabled(it) },
                onAutoAnswerChanged = { viewModel.updateAutoAnswerDirect(it) },
                onNoiseCancellationChanged = { viewModel.updateNoiseCancellationEnabled(it) },
                onWindFilterChanged = { viewModel.updateWindFilterEnabled(it) },
                onVoiceEnhancementChanged = { viewModel.updateVoiceEnhancementEnabled(it) },
              )
            }
          }

          val incoming = sessionState as? IntercomSessionState.RingingIncoming
          if (incoming != null) {
            IncomingCallBanner(
              caller = incoming.peer,
              onAccept = {
                if (permissions.hasMicrophone) viewModel.acceptIncomingCall()
                else requestRequiredPermissions()
              },
              onDecline = { viewModel.declineIncomingCall() },
            )
          }
        }
      }
    }

    AnimatedVisibility(
      visible = isSessionActiveOrConnecting && isDeckExpanded,
      enter = slideInVertically { it } + fadeIn(),
      exit = slideOutVertically { it } + fadeOut(),
    ) {
      BackHandler(enabled = isSessionActiveOrConnecting && isDeckExpanded) {
        viewModel.setSessionDeckExpanded(false)
      }
      ActiveSessionDeck(
        sessionState = sessionState,
        audioLevels = audioLevels,
        noiseFilterActive =
          preferences.noiseCancellationEnabled || preferences.windFilterEnabled,
        onToggleNoiseFilter = {
          val next = !(preferences.noiseCancellationEnabled || preferences.windFilterEnabled)
          viewModel.updateNoiseCancellationEnabled(next)
          viewModel.updateWindFilterEnabled(next)
        },
        onMinimize = { viewModel.setSessionDeckExpanded(false) },
        onSetTalkMode = { viewModel.setTalkMode(it) },
        onPttPressedChanged = { viewModel.setPushToTalkPressed(it) },
        onToggleMute = { viewModel.toggleMute() },
        onToggleSpeaker = { viewModel.toggleSpeakerphone() },
        onSelectAudioRoute = { viewModel.selectAudioRoute(it) },
        onEndSession = { viewModel.endSession() },
      )
    }
  }
}

@Composable
private fun DestinationIcon(
  dest: TopLevelDestination,
  selected: Boolean,
  peerCount: Int,
) {
  if (dest.route == ROUTE_PEERS && peerCount > 0) {
    BadgedBox(
      badge = { Badge { Text(peerCount.toString()) } },
    ) {
      Icon(
        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
        contentDescription = stringResource(dest.labelRes),
      )
    }
  } else {
    Icon(
      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
      contentDescription = stringResource(dest.labelRes),
    )
  }
}

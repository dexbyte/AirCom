package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DiscoveredPeer
import com.example.model.DiscoveryDiagnostics
import com.example.model.PermissionSummary

@Composable
fun PeersScreen(
  callsign: String,
  peers: List<DiscoveredPeer>,
  diagnostics: DiscoveryDiagnostics,
  permissions: PermissionSummary,
  audioClarityEnabled: Boolean,
  onRequestPermissions: () -> Unit,
  onRefresh: () -> Unit,
  onCallPeer: (DiscoveredPeer) -> Unit,
  modifier: Modifier = Modifier,
) {
  var showGuideWhenPopulated by remember { mutableStateOf(false) }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Branded Header
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = stringResource(R.string.peers_header_title),
              style = MaterialTheme.typography.headlineLarge,
            )
            Surface(
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              shape = CircleShape,
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Person,
                  contentDescription = null,
                  modifier = Modifier.size(14.dp),
                  tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = callsign,
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
          FilledTonalButton(
            onClick = onRefresh,
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier.height(48.dp).testTag("refresh_peers_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.peers_rescan))
          }
        }
      }

      if (!permissions.allCoreGranted) {
        item {
          PermissionOnboardingCard(
            permissions = permissions,
            onRequestPermissions = onRequestPermissions,
          )
        }
      }

      // Radar Status Banner
      item {
        FriendlyScanningBanner(
          peerCount = peers.size,
          isScanning = diagnostics.mdnsActive || diagnostics.wifiDirectDiscovering,
          hasPermissions = permissions.hasNearbyWifi,
          audioClarityEnabled = audioClarityEnabled,
        )
      }

      if (peers.isEmpty()) {
        item {
          EmptyPeersGuidanceCard(
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      } else {
        items(peers, key = { it.peerId }) { peer ->
          PeerCard(
            peer = peer,
            micGranted = permissions.hasMicrophone,
            onCall = { onCallPeer(peer) },
            onRequestPermissions = onRequestPermissions,
          )
        }

        item {
          Column(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            TextButton(
              onClick = { showGuideWhenPopulated = !showGuideWhenPopulated },
              modifier = Modifier.testTag("toggle_help_guide"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(stringResource(R.string.peers_how_to_connect))
              Spacer(Modifier.width(4.dp))
              Icon(
                imageVector =
                  if (showGuideWhenPopulated) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            }
            AnimatedVisibility(visible = showGuideWhenPopulated) {
              ConnectionGuideStepsCard(modifier = Modifier.padding(top = 8.dp))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun FriendlyScanningBanner(
  peerCount: Int,
  isScanning: Boolean,
  hasPermissions: Boolean,
  audioClarityEnabled: Boolean,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "scanPulse")
  val pulseScale by
    infiniteTransition.animateFloat(
      initialValue = 0.88f,
      targetValue = 1.24f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 1200),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "pulseScale",
    )

  val gradientBrush =
    Brush.linearGradient(
      colors =
        listOf(
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
          MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
        )
    )

  Card(
    shape = MaterialTheme.shapes.large,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().background(gradientBrush).padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier.size(48.dp),
        ) {
          if (isScanning && hasPermissions) {
            Box(
              modifier =
                Modifier.size(44.dp)
                  .scale(pulseScale)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f)),
            )
          }
          Surface(
            shape = CircleShape,
            color =
              if (hasPermissions) MaterialTheme.colorScheme.secondary
              else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(38.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.Sensors,
                contentDescription = null,
                tint =
                  if (hasPermissions) MaterialTheme.colorScheme.onSecondary
                  else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }

        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Text(
            text =
              when {
                !hasPermissions -> "Permissions needed to scan"
                peerCount > 0 ->
                  if (peerCount == 1) "1 person ready nearby"
                  else "$peerCount people ready nearby"
                else -> stringResource(R.string.peers_scanning_active)
              },
            style = MaterialTheme.typography.titleMedium,
          )
          Text(
            text =
              when {
                !hasPermissions -> "Allow Microphone and Nearby Devices above"
                peerCount > 0 -> stringResource(R.string.peers_found_hint)
                else -> "Automatic offline discovery • No hotspot needed"
              },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (audioClarityEnabled) {
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
          shape = CircleShape,
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Air,
              contentDescription = null,
              modifier = Modifier.size(14.dp),
              tint = MaterialTheme.colorScheme.secondary,
            )
            Text(
              text = "Wind & Noise Isolation Ready",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun EmptyPeersGuidanceCard(
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Card(
      shape = MaterialTheme.shapes.large,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Image(
          painter = painterResource(id = R.drawable.img_radar_scan),
          contentDescription = stringResource(R.string.peers_empty_title),
          contentScale = ContentScale.Crop,
          modifier =
            Modifier.fillMaxWidth()
              .height(172.dp)
              .clip(MaterialTheme.shapes.medium),
        )
        Spacer(Modifier.height(18.dp))
        Text(
          text = stringResource(R.string.peers_empty_title),
          style = MaterialTheme.typography.titleLarge,
          textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
          text = stringResource(R.string.peers_empty_subtitle),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        FilledTonalButton(
          onClick = onRefresh,
          shape = CircleShape,
          modifier = Modifier.height(48.dp).testTag("empty_rescan_button"),
        ) {
          Icon(Icons.Rounded.Refresh, contentDescription = null)
          Spacer(Modifier.width(8.dp))
          Text(stringResource(R.string.peers_rescan))
        }
      }
    }

    ConnectionGuideStepsCard()
  }
}

@Composable
private fun ConnectionGuideStepsCard(modifier: Modifier = Modifier) {
  Card(
    shape = MaterialTheme.shapes.large,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = modifier.fillMaxWidth().testTag("connection_guide_card"),
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(
        text = stringResource(R.string.peers_how_to_connect),
        style = MaterialTheme.typography.titleLarge,
      )
      GuideStepRow(
        stepNumber = "1",
        title = stringResource(R.string.guide_step_1_title),
        description = stringResource(R.string.guide_step_1_desc),
      )
      GuideStepRow(
        stepNumber = "2",
        title = stringResource(R.string.guide_step_2_title),
        description = stringResource(R.string.guide_step_2_desc),
      )
      GuideStepRow(
        stepNumber = "3",
        title = stringResource(R.string.guide_step_3_title),
        description = stringResource(R.string.guide_step_3_desc),
      )
    }
  }
}

@Composable
private fun GuideStepRow(
  stepNumber: String,
  title: String,
  description: String,
) {
  Row(
    verticalAlignment = Alignment.Top,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Surface(
      shape = CircleShape,
      color = MaterialTheme.colorScheme.primaryContainer,
      modifier = Modifier.size(32.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Text(
          text = stepNumber,
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Text(text = title, style = MaterialTheme.typography.titleMedium)
      Text(
        text = description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun PermissionOnboardingCard(
  permissions: PermissionSummary,
  onRequestPermissions: () -> Unit,
) {
  Card(
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    modifier = Modifier.fillMaxWidth().testTag("permission_onboarding_card"),
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Shield,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = stringResource(R.string.permissions_title),
          style = MaterialTheme.typography.titleLarge,
        )
      }
      Text(
        text = stringResource(R.string.permissions_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PermissionStatusRow(
          icon = Icons.Rounded.Mic,
          title = stringResource(R.string.permissions_mic_title),
          granted = permissions.hasMicrophone,
        )
        PermissionStatusRow(
          icon = Icons.Rounded.Wifi,
          title = stringResource(R.string.permissions_wifi_title),
          granted = permissions.hasNearbyWifi,
        )
        PermissionStatusRow(
          icon = Icons.Rounded.NotificationsActive,
          title = stringResource(R.string.permissions_notif_title),
          granted = permissions.hasNotifications,
        )
      }
      Button(
        onClick = onRequestPermissions,
        shape = CircleShape,
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("grant_permissions_button"),
      ) {
        Text(stringResource(R.string.permissions_grant_button))
      }
    }
  }
}

@Composable
private fun PermissionStatusRow(
  icon: ImageVector,
  title: String,
  granted: Boolean,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      modifier = Modifier.size(18.dp),
      tint =
        if (granted) MaterialTheme.colorScheme.secondary
        else MaterialTheme.colorScheme.onPrimaryContainer,
    )
    Text(
      text = title,
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier.weight(1f),
    )
    Text(
      text = if (granted) "Allowed" else "Needed",
      style = MaterialTheme.typography.labelMedium,
      color =
        if (granted) MaterialTheme.colorScheme.secondary
        else MaterialTheme.colorScheme.error,
    )
  }
}

@Composable
private fun PeerCard(
  peer: DiscoveredPeer,
  micGranted: Boolean,
  onCall: () -> Unit,
  onRequestPermissions: () -> Unit,
) {
  val avatarBrush =
    Brush.linearGradient(
      colors =
        listOf(
          MaterialTheme.colorScheme.primary,
          MaterialTheme.colorScheme.tertiary,
        )
    )

  Card(
    shape = MaterialTheme.shapes.large,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = Modifier.fillMaxWidth().testTag("peer_card_${peer.peerId}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Box(modifier = Modifier.size(52.dp)) {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier.size(52.dp).clip(CircleShape).background(avatarBrush),
        ) {
          Text(
            text = peer.callsign.firstOrNull()?.uppercase() ?: "A",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onPrimary,
          )
        }
        Box(
          modifier =
            Modifier.size(14.dp)
              .align(Alignment.BottomEnd)
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.surfaceContainerLow)
              .padding(2.dp)
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.secondary),
        )
      }

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = peer.callsign,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text =
            if (!peer.activeChannel.isNullOrBlank()) {
              "In #${peer.activeChannel}"
            } else {
              stringResource(R.string.peer_status_available)
            },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.secondary,
        )
      }

      if (!micGranted) {
        FilledTonalButton(
          onClick = onRequestPermissions,
          shape = CircleShape,
          modifier = Modifier.height(48.dp),
        ) {
          Text("Enable Mic")
        }
      } else {
        Button(
          onClick = onCall,
          shape = CircleShape,
          contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
          modifier = Modifier.height(48.dp).testTag("call_peer_button_${peer.peerId}"),
        ) {
          Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(stringResource(R.string.peers_call_button))
        }
      }
    }
  }
}

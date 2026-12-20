package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ChannelRoom
import com.example.model.PermissionSummary

@Composable
fun ChannelsScreen(
  channels: List<ChannelRoom>,
  permissions: PermissionSummary,
  onJoinChannel: (String) -> Unit,
  onCreateAndJoinChannel: (String) -> Unit,
  onDeleteCustomChannel: (String) -> Unit,
  onOpenActiveDeck: () -> Unit,
  onRequestPermissions: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var showCreateDialog by remember { mutableStateOf(false) }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = stringResource(R.string.channels_header_title),
              style = MaterialTheme.typography.headlineLarge,
            )
            Text(
              text = stringResource(R.string.channels_subtitle),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(Modifier.width(12.dp))
          FilledTonalButton(
            onClick = { showCreateDialog = true },
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier.height(48.dp).testTag("create_channel_button"),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.channels_create_button))
          }
        }
      }

      items(channels, key = { it.name }) { room ->
        ChannelCard(
          room = room,
          micGranted = permissions.hasMicrophone,
          onJoin = { onJoinChannel(room.name) },
          onOpenDeck = onOpenActiveDeck,
          onDelete = { onDeleteCustomChannel(room.name) },
          onRequestPermissions = onRequestPermissions,
        )
      }
    }
  }

  if (showCreateDialog) {
    CreateChannelDialog(
      onDismiss = { showCreateDialog = false },
      onCreate = { name ->
        showCreateDialog = false
        if (permissions.hasMicrophone) {
          onCreateAndJoinChannel(name)
        } else {
          onRequestPermissions()
        }
      },
    )
  }
}

@Composable
private fun ChannelCard(
  room: ChannelRoom,
  micGranted: Boolean,
  onJoin: () -> Unit,
  onOpenDeck: () -> Unit,
  onDelete: () -> Unit,
  onRequestPermissions: () -> Unit,
) {
  Card(
    shape = MaterialTheme.shapes.large,
    border =
      BorderStroke(
        width = if (room.isJoined) 1.5.dp else 1.dp,
        color =
          if (room.isJoined) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
      ),
    colors =
      CardDefaults.cardColors(
        containerColor =
          if (room.isJoined) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
          else MaterialTheme.colorScheme.surfaceContainerLow,
      ),
    modifier = Modifier.fillMaxWidth().testTag("channel_card_${room.name}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color =
          if (room.isJoined) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.size(48.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = if (room.isJoined) Icons.Rounded.GraphicEq else Icons.Rounded.Tag,
            contentDescription = null,
            tint =
              if (room.isJoined) MaterialTheme.colorScheme.onPrimary
              else MaterialTheme.colorScheme.primary,
          )
        }
      }

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = room.name,
            style = MaterialTheme.typography.titleMedium,
          )
          if (room.isJoined) {
            Surface(
              color = MaterialTheme.colorScheme.secondary,
              shape = CircleShape,
            ) {
              Text(
                text = stringResource(R.string.channels_active_badge),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
              )
            }
          }
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Groups,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          val peerSummary =
            if (room.activePeers.isEmpty()) {
              "Open room • Tap Join to talk"
            } else {
              "${room.activePeers.size} here: ${room.activePeers.joinToString(", ") { it.callsign }}"
            }
          Text(
            text = peerSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (!room.isPreset && !room.isJoined) {
        IconButton(
          onClick = onDelete,
          modifier = Modifier.testTag("delete_channel_${room.name}"),
        ) {
          Icon(
            imageVector = Icons.Rounded.DeleteOutline,
            contentDescription = "Delete custom channel",
          )
        }
      }

      if (room.isJoined) {
        Button(
          onClick = onOpenDeck,
          shape = CircleShape,
          modifier = Modifier.height(48.dp).testTag("open_channel_${room.name}"),
        ) {
          Text("Deck")
        }
      } else {
        FilledTonalButton(
          onClick = if (micGranted) onJoin else onRequestPermissions,
          shape = CircleShape,
          modifier = Modifier.height(48.dp).testTag("join_channel_${room.name}"),
        ) {
          Text(stringResource(R.string.channels_join_button))
        }
      }
    }
  }
}

@Composable
private fun CreateChannelDialog(
  onDismiss: () -> Unit,
  onCreate: (String) -> Unit,
) {
  var name by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.channels_create_dialog_title)) },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { if (it.length <= 24) name = it },
        label = { Text(stringResource(R.string.channels_create_label)) },
        placeholder = { Text(stringResource(R.string.channels_create_placeholder)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("custom_channel_input"),
      )
    },
    confirmButton = {
      Button(
        onClick = { onCreate(name.trim()) },
        enabled = name.trim().isNotEmpty(),
        modifier = Modifier.testTag("confirm_create_channel_button"),
      ) {
        Text(stringResource(R.string.action_create))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(R.string.action_cancel))
      }
    },
  )
}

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DiscoveryDiagnostics
import com.example.model.PermissionSummary
import com.example.model.TalkMode
import com.example.model.UserPreferences

@Composable
fun SettingsScreen(
  preferences: UserPreferences,
  diagnostics: DiscoveryDiagnostics,
  permissions: PermissionSummary,
  onSaveCallsign: (String) -> Unit,
  onDefaultTalkModeChanged: (TalkMode) -> Unit,
  onSpeakerphoneDefaultChanged: (Boolean) -> Unit,
  onRogerBeepChanged: (Boolean) -> Unit,
  onAutoAnswerChanged: (Boolean) -> Unit,
  onNoiseCancellationChanged: (Boolean) -> Unit,
  onWindFilterChanged: (Boolean) -> Unit,
  onVoiceEnhancementChanged: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  var draftCallsign by remember { mutableStateOf(preferences.callsign) }
  LaunchedEffect(preferences.callsign) {
    if (draftCallsign.isBlank() || draftCallsign == preferences.callsign) {
      draftCallsign = preferences.callsign
    }
  }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      item {
        Text(
          text = stringResource(R.string.settings_title),
          style = MaterialTheme.typography.headlineLarge,
        )
      }

      // Profile / Display Name Section
      item {
        SettingsSection(title = "YOUR PROFILE") {
          Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = stringResource(R.string.settings_callsign_label),
              style = MaterialTheme.typography.titleMedium,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedTextField(
                value = draftCallsign,
                onValueChange = { if (it.length <= 24) draftCallsign = it },
                placeholder = { Text(stringResource(R.string.settings_callsign_hint)) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f).testTag("callsign_input"),
              )
              Button(
                onClick = { onSaveCallsign(draftCallsign) },
                enabled =
                  draftCallsign.trim().isNotEmpty() &&
                    draftCallsign.trim() != preferences.callsign,
                shape = CircleShape,
                modifier = Modifier.height(52.dp).testTag("save_callsign_button"),
              ) {
                Text(stringResource(R.string.settings_save))
              }
            }
          }
        }
      }

      // Voice & Wind Clarity DSP Section
      item {
        SettingsSection(title = stringResource(R.string.settings_voice_section).uppercase()) {
          Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
            SettingToggleRow(
              icon = Icons.Rounded.GraphicEq,
              title = stringResource(R.string.settings_noise_cancel),
              subtitle = stringResource(R.string.settings_noise_cancel_desc),
              checked = preferences.noiseCancellationEnabled,
              onCheckedChange = onNoiseCancellationChanged,
              tag = "toggle_noise_cancellation",
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            SettingToggleRow(
              icon = Icons.Rounded.Air,
              title = stringResource(R.string.settings_wind_filter),
              subtitle = stringResource(R.string.settings_wind_filter_desc),
              checked = preferences.windFilterEnabled,
              onCheckedChange = onWindFilterChanged,
              tag = "toggle_wind_filter",
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            SettingToggleRow(
              icon = Icons.Rounded.RecordVoiceOver,
              title = stringResource(R.string.settings_voice_boost),
              subtitle = stringResource(R.string.settings_voice_boost_desc),
              checked = preferences.voiceEnhancementEnabled,
              onCheckedChange = onVoiceEnhancementChanged,
              tag = "toggle_voice_boost",
            )
          }
        }
      }

      // Talk Style & Call Preferences
      item {
        SettingsSection(title = "CALL & AUDIO") {
          Column(modifier = Modifier.padding(18.dp)) {
            Text(
              text = stringResource(R.string.settings_default_mode),
              style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(12.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
              SegmentedButton(
                selected = preferences.defaultTalkMode == TalkMode.PUSH_TO_TALK,
                onClick = { onDefaultTalkModeChanged(TalkMode.PUSH_TO_TALK) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                modifier = Modifier.testTag("default_ptt_button"),
              ) {
                Text(stringResource(R.string.mode_ptt))
              }
              SegmentedButton(
                selected = preferences.defaultTalkMode == TalkMode.HANDS_FREE,
                onClick = { onDefaultTalkModeChanged(TalkMode.HANDS_FREE) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                modifier = Modifier.testTag("default_hands_free_button"),
              ) {
                Text(stringResource(R.string.mode_hands_free))
              }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            SettingToggleRow(
              icon = Icons.AutoMirrored.Rounded.VolumeUp,
              title = stringResource(R.string.settings_speaker_default),
              subtitle = "Play incoming voice through the main speaker",
              checked = preferences.speakerphoneDefault,
              onCheckedChange = onSpeakerphoneDefaultChanged,
              tag = "toggle_speaker_default",
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            SettingToggleRow(
              icon = Icons.Rounded.Notifications,
              title = stringResource(R.string.settings_roger_beep),
              subtitle = "Play a subtle tone when starting or ending Push-to-Talk",
              checked = preferences.rogerBeepEnabled,
              onCheckedChange = onRogerBeepChanged,
              tag = "toggle_roger_beep",
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            SettingToggleRow(
              icon = Icons.Rounded.PhoneInTalk,
              title = stringResource(R.string.settings_auto_answer),
              subtitle = "Connect incoming calls right away without tapping Answer",
              checked = preferences.autoAnswerDirect,
              onCheckedChange = onAutoAnswerChanged,
              tag = "toggle_auto_answer",
            )
          }
        }
      }

      // Friendly Connection Overview
      item {
        SettingsSection(title = "ABOUT AIRCOM") {
          Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = stringResource(R.string.settings_guide_title),
                style = MaterialTheme.typography.titleMedium,
              )
            }
            Text(
              text = stringResource(R.string.settings_guide_body),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            StatusSummaryRow(
              label = "Nearby Discovery",
              value =
                if (diagnostics.mdnsActive || diagnostics.wifiDirectDiscovering) "Active"
                else "Ready",
            )
            StatusSummaryRow(
              label = "Permissions",
              value = if (permissions.allCoreGranted) "All Ready" else "Needs Approval",
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsSection(
  title: String,
  content: @Composable () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.padding(horizontal = 4.dp),
    )
    Card(
      shape = MaterialTheme.shapes.large,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      modifier = Modifier.fillMaxWidth(),
    ) {
      content()
    }
  }
}

@Composable
private fun SettingToggleRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  tag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Surface(
      shape = MaterialTheme.shapes.small,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      modifier = Modifier.size(38.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          modifier = Modifier.size(20.dp),
          tint = MaterialTheme.colorScheme.primary,
        )
      }
    }
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Text(text = title, style = MaterialTheme.typography.bodyLarge)
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(tag),
    )
  }
}

@Composable
private fun StatusSummaryRow(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.secondary,
    )
  }
}

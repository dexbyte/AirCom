package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AudioLevelSnapshot
import com.example.model.AudioRoute
import com.example.model.IntercomSessionState
import com.example.model.TalkMode

@Composable
fun ActiveSessionMiniBar(
  sessionState: IntercomSessionState,
  onExpand: () -> Unit,
  onToggleMute: () -> Unit,
  onEndSession: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val title: String
  val subtitle: String
  val isMuted: Boolean
  val isTransmitting: Boolean

  when (sessionState) {
    is IntercomSessionState.ActiveDirect -> {
      title = sessionState.peer.callsign
      subtitle =
        when {
          sessionState.isTransmitting -> stringResource(R.string.ptt_transmitting)
          sessionState.remoteSpeaking -> "Receiving voice…"
          sessionState.isMuted -> stringResource(R.string.hands_free_muted)
          else ->
            if (sessionState.talkMode == TalkMode.PUSH_TO_TALK) stringResource(R.string.mode_ptt)
            else stringResource(R.string.mode_hands_free)
        }
      isMuted = sessionState.isMuted
      isTransmitting = sessionState.isTransmitting
    }
    is IntercomSessionState.ActiveChannel -> {
      title = "# ${sessionState.channelName}"
      subtitle =
        "${sessionState.participants.size} nearby • " +
          if (sessionState.isTransmitting) stringResource(R.string.ptt_transmitting)
          else if (sessionState.talkMode == TalkMode.PUSH_TO_TALK) stringResource(R.string.mode_ptt)
          else stringResource(R.string.mode_hands_free)
      isMuted = sessionState.isMuted
      isTransmitting = sessionState.isTransmitting
    }
    else -> return
  }

  Surface(
    onClick = onExpand,
    color =
      if (isTransmitting) MaterialTheme.colorScheme.errorContainer
      else MaterialTheme.colorScheme.primaryContainer,
    shape = MaterialTheme.shapes.large,
    tonalElevation = 4.dp,
    modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("session_mini_bar"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = Icons.Rounded.GraphicEq,
        contentDescription = null,
        tint =
          if (isTransmitting) MaterialTheme.colorScheme.error
          else MaterialTheme.colorScheme.primary,
      )
      Spacer(Modifier.width(12.dp))
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      IconButton(
        onClick = onToggleMute,
        modifier = Modifier.testTag("mini_bar_mute_button"),
      ) {
        Icon(
          imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
          contentDescription = stringResource(if (isMuted) R.string.session_unmute else R.string.session_mute),
        )
      }
      IconButton(
        onClick = onExpand,
        modifier = Modifier.testTag("mini_bar_expand_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.ExpandLess,
          contentDescription = "Open intercom deck",
        )
      }
      IconButton(
        onClick = onEndSession,
        modifier = Modifier.testTag("mini_bar_end_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.CallEnd,
          contentDescription = stringResource(R.string.session_end),
          tint = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ActiveSessionDeck(
  sessionState: IntercomSessionState,
  audioLevels: AudioLevelSnapshot,
  noiseFilterActive: Boolean,
  onToggleNoiseFilter: () -> Unit,
  onMinimize: () -> Unit,
  onSetTalkMode: (TalkMode) -> Unit,
  onPttPressedChanged: (Boolean) -> Unit,
  onToggleMute: () -> Unit,
  onToggleSpeaker: () -> Unit,
  onSelectAudioRoute: (AudioRoute) -> Unit,
  onEndSession: () -> Unit,
) {
  var showRoutePicker by remember { mutableStateOf(false) }
  val haptics = LocalHapticFeedback.current
  val backdropBrush =
    Brush.verticalGradient(
      colors =
        listOf(
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
          MaterialTheme.colorScheme.background,
          MaterialTheme.colorScheme.surfaceContainerLow,
        )
    )

  Surface(
    modifier = Modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.background,
  ) {
    Box(
      modifier =
        Modifier.fillMaxSize()
          .background(backdropBrush)
          .statusBarsPadding()
          .navigationBarsPadding(),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier.widthIn(max = 600.dp)
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        // Top Bar
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          IconButton(
            onClick = onMinimize,
            modifier = Modifier.testTag("session_minimize_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.KeyboardArrowDown,
              contentDescription = "Minimize session",
            )
          }
          Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = CircleShape,
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Wifi,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
              )
              Text(
                text =
                  when (sessionState) {
                    is IntercomSessionState.ActiveDirect -> "Private Intercom"
                    is IntercomSessionState.ActiveChannel -> "Group Channel"
                    is IntercomSessionState.LinkingP2p -> "Connecting"
                    is IntercomSessionState.RingingOutgoing -> "Calling"
                    else -> "Intercom"
                  },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
              )
            }
          }
          Spacer(Modifier.size(48.dp))
        }

        Spacer(Modifier.height(16.dp))

        when (sessionState) {
          is IntercomSessionState.LinkingP2p -> {
            Spacer(Modifier.weight(1f))
            Icon(
              imageVector = Icons.Rounded.Wifi,
              contentDescription = null,
              modifier = Modifier.size(64.dp),
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(16.dp))
            Text(
              text = stringResource(R.string.peers_connecting),
              style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
              text = "Setting up nearby connection with ${sessionState.peer.callsign}",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            LinearProgressIndicator(modifier = Modifier.width(200.dp))
            Spacer(Modifier.weight(1f))
            Button(
              onClick = onEndSession,
              shape = CircleShape,
              colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
              modifier = Modifier.height(52.dp).testTag("cancel_linking_button"),
            ) {
              Icon(Icons.Rounded.Close, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text(stringResource(R.string.action_cancel))
            }
            Spacer(Modifier.height(24.dp))
          }

          is IntercomSessionState.RingingOutgoing -> {
            Spacer(Modifier.weight(1f))
            Icon(
              imageVector = Icons.Rounded.PhoneInTalk,
              contentDescription = null,
              modifier = Modifier.size(64.dp),
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(16.dp))
            Text(
              text = sessionState.peer.callsign,
              style = MaterialTheme.typography.headlineLarge,
            )
            Spacer(Modifier.height(8.dp))
            Text(
              text = stringResource(R.string.session_ringing_out),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            LinearProgressIndicator(modifier = Modifier.width(220.dp))
            Spacer(Modifier.weight(1f))
            Button(
              onClick = onEndSession,
              shape = CircleShape,
              colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
              modifier = Modifier.height(52.dp).testTag("cancel_ringing_button"),
            ) {
              Icon(Icons.Rounded.CallEnd, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text(stringResource(R.string.session_cancel_call))
            }
            Spacer(Modifier.height(24.dp))
          }

          is IntercomSessionState.ActiveDirect,
          is IntercomSessionState.ActiveChannel -> {
            val talkMode =
              when (sessionState) {
                is IntercomSessionState.ActiveDirect -> sessionState.talkMode
                is IntercomSessionState.ActiveChannel -> sessionState.talkMode
              }
            val isTransmitting =
              when (sessionState) {
                is IntercomSessionState.ActiveDirect -> sessionState.isTransmitting
                is IntercomSessionState.ActiveChannel -> sessionState.isTransmitting
              }
            val isMuted =
              when (sessionState) {
                is IntercomSessionState.ActiveDirect -> sessionState.isMuted
                is IntercomSessionState.ActiveChannel -> sessionState.isMuted
              }
            val audioRoute =
              when (sessionState) {
                is IntercomSessionState.ActiveDirect -> sessionState.audioRoute
                is IntercomSessionState.ActiveChannel -> sessionState.audioRoute
              }
            val availableRoutes =
              when (sessionState) {
                is IntercomSessionState.ActiveDirect -> sessionState.availableAudioRoutes
                is IntercomSessionState.ActiveChannel -> sessionState.availableAudioRoutes
              }
            val bluetoothName =
              when (sessionState) {
                is IntercomSessionState.ActiveDirect -> sessionState.bluetoothDeviceName
                is IntercomSessionState.ActiveChannel -> sessionState.bluetoothDeviceName
              }

            // Session Header Card
            Card(
              shape = MaterialTheme.shapes.large,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
              colors =
                CardDefaults.cardColors(
                  containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                if (sessionState is IntercomSessionState.ActiveDirect) {
                  Text(
                    text = sessionState.peer.callsign,
                    style = MaterialTheme.typography.headlineMedium,
                  )
                  Text(
                    text =
                      if (sessionState.remoteSpeaking) "Speaking now…"
                      else "Connected nearby",
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                      if (sessionState.remoteSpeaking) MaterialTheme.colorScheme.secondary
                      else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else if (sessionState is IntercomSessionState.ActiveChannel) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Groups,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                      text = sessionState.channelName,
                      style = MaterialTheme.typography.headlineMedium,
                    )
                  }
                  val activeSpeakers = sessionState.activeSpeakers
                  Text(
                    text =
                      if (activeSpeakers.isNotEmpty()) {
                        "Speaking: ${activeSpeakers.joinToString(", ")}"
                      } else if (sessionState.participants.isEmpty()) {
                        "Waiting for others to join this channel"
                      } else {
                        "${sessionState.participants.size} nearby in this channel"
                      },
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                      if (activeSpeakers.isNotEmpty()) MaterialTheme.colorScheme.secondary
                      else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  AnimatedVisibility(visible = sessionState.participants.isNotEmpty()) {
                    FlowRow(
                      modifier = Modifier.padding(top = 4.dp),
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      sessionState.participants.forEach { member ->
                        val speaking = member.callsign in activeSpeakers
                        AssistChip(
                          onClick = {},
                          label = { Text(member.callsign) },
                          leadingIcon = {
                            Icon(
                              imageVector =
                                if (speaking) Icons.Rounded.RecordVoiceOver
                                else Icons.Rounded.RadioButtonChecked,
                              contentDescription = null,
                              modifier = Modifier.size(16.dp),
                              tint =
                                if (speaking) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                          },
                        )
                      }
                    }
                  }
                }

                Spacer(Modifier.height(4.dp))
                AudioWaveformMeter(
                  localLevel = audioLevels.localLevel,
                  remoteLevel = audioLevels.remoteLevel,
                  isTransmitting = isTransmitting,
                )

                FilterChip(
                  selected = noiseFilterActive,
                  onClick = onToggleNoiseFilter,
                  label = {
                    Text(
                      stringResource(
                        if (noiseFilterActive) R.string.session_noise_filter_on
                        else R.string.session_noise_filter_off
                      )
                    )
                  },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Rounded.Air,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                  },
                  modifier = Modifier.testTag("session_noise_filter_chip"),
                )
              }
            }

            Spacer(Modifier.height(18.dp))

            // Mode Switcher: Push-to-Talk vs Hands-Free
            SingleChoiceSegmentedButtonRow(
              modifier = Modifier.fillMaxWidth().testTag("talk_mode_switcher"),
            ) {
              SegmentedButton(
                selected = talkMode == TalkMode.PUSH_TO_TALK,
                onClick = { onSetTalkMode(TalkMode.PUSH_TO_TALK) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                modifier = Modifier.testTag("mode_ptt_button"),
              ) {
                Text(stringResource(R.string.mode_ptt))
              }
              SegmentedButton(
                selected = talkMode == TalkMode.HANDS_FREE,
                onClick = { onSetTalkMode(TalkMode.HANDS_FREE) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                modifier = Modifier.testTag("mode_hands_free_button"),
              ) {
                Text(stringResource(R.string.mode_hands_free))
              }
            }

            Spacer(Modifier.weight(1f))

            // Center Primary Talk / Mute Orb
            val pttScale by
              animateFloatAsState(
                targetValue = if (isTransmitting) 1.08f else 1f,
                animationSpec = spring(stiffness = 380f, dampingRatio = 0.6f),
                label = "pttScale",
              )

            if (talkMode == TalkMode.PUSH_TO_TALK) {
              Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(230.dp),
              ) {
                Box(
                  modifier =
                    Modifier.size(226.dp)
                      .scale(if (isTransmitting) 1.04f + audioLevels.localLevel * 0.14f else 0.96f)
                      .clip(CircleShape)
                      .background(
                        if (isTransmitting) {
                          MaterialTheme.colorScheme.error.copy(alpha = 0.20f)
                        } else {
                          MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                        }
                      ),
                )

                Box(
                  contentAlignment = Alignment.Center,
                  modifier =
                    Modifier.size(182.dp)
                      .scale(pttScale)
                      .clip(CircleShape)
                      .background(
                        if (isTransmitting) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary
                      )
                      .pointerInput(Unit) {
                        detectTapGestures(
                          onPress = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onPttPressedChanged(true)
                            tryAwaitRelease()
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPttPressedChanged(false)
                          }
                        )
                      }
                      .testTag("ptt_hold_button"),
                ) {
                  Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Mic,
                      contentDescription = stringResource(R.string.ptt_hold_to_talk),
                      tint =
                        if (isTransmitting) MaterialTheme.colorScheme.onError
                        else MaterialTheme.colorScheme.onPrimary,
                      modifier = Modifier.size(48.dp),
                    )
                    Text(
                      text =
                        stringResource(
                          if (isTransmitting) R.string.ptt_transmitting
                          else R.string.ptt_hold_to_talk
                        ),
                      style = MaterialTheme.typography.labelLarge,
                      color =
                        if (isTransmitting) MaterialTheme.colorScheme.onError
                        else MaterialTheme.colorScheme.onPrimary,
                    )
                  }
                }
              }
            } else {
              Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(230.dp),
              ) {
                Box(
                  modifier =
                    Modifier.size(226.dp)
                      .scale(if (!isMuted) 1.02f + audioLevels.localLevel * 0.12f else 0.95f)
                      .clip(CircleShape)
                      .background(
                        if (!isMuted) MaterialTheme.colorScheme.secondary.copy(alpha = 0.20f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                      ),
                )
                FilledTonalIconButton(
                  onClick = onToggleMute,
                  colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                      containerColor =
                        if (!isMuted) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                      contentColor =
                        if (!isMuted) MaterialTheme.colorScheme.onSecondary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                  modifier = Modifier.size(180.dp).testTag("hands_free_mic_toggle"),
                ) {
                  Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                      contentDescription =
                        stringResource(
                          if (isMuted) R.string.hands_free_muted else R.string.hands_free_live
                        ),
                      modifier = Modifier.size(48.dp),
                    )
                    Text(
                      text =
                        stringResource(
                          if (isMuted) R.string.hands_free_muted else R.string.hands_free_live
                        ),
                      style = MaterialTheme.typography.labelLarge,
                    )
                  }
                }
              }
            }

            Spacer(Modifier.weight(1f))

            // Bottom Action Row: Mute, Speaker/Earpiece, End Call
            Row(
              modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
              horizontalArrangement = Arrangement.SpaceEvenly,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                FilledTonalIconButton(
                  onClick = onToggleMute,
                  modifier = Modifier.size(56.dp).testTag("session_mute_button"),
                ) {
                  Icon(
                    imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    contentDescription =
                      stringResource(if (isMuted) R.string.session_unmute else R.string.session_mute),
                  )
                }
                Text(
                  text =
                    stringResource(if (isMuted) R.string.session_unmute else R.string.session_mute),
                  style = MaterialTheme.typography.labelSmall,
                )
              }

              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                val routeIcon = audioRouteIcon(audioRoute)
                val routeText =
                  audioRouteShortLabel(
                    route = audioRoute,
                    bluetoothDeviceName = bluetoothName,
                  )
                val buttonColors =
                  when (audioRoute) {
                    AudioRoute.BLUETOOTH,
                    AudioRoute.WIRED_HEADSET ->
                      IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                      )
                    AudioRoute.SPEAKER ->
                      IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                      )
                    AudioRoute.EARPIECE ->
                      IconButtonDefaults.filledTonalIconButtonColors()
                  }
                FilledTonalIconButton(
                  onClick = {
                    if (availableRoutes.size > 2) {
                      showRoutePicker = true
                    } else {
                      onToggleSpeaker()
                    }
                  },
                  colors = buttonColors,
                  modifier = Modifier.size(56.dp).testTag("session_speaker_button"),
                ) {
                  Icon(
                    imageVector = routeIcon,
                    contentDescription = routeText,
                  )
                }
                Text(
                  text = routeText,
                  style = MaterialTheme.typography.labelSmall,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }

              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                FilledTonalIconButton(
                  onClick = onEndSession,
                  colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                      containerColor = MaterialTheme.colorScheme.error,
                      contentColor = MaterialTheme.colorScheme.onError,
                    ),
                  modifier = Modifier.size(56.dp).testTag("session_end_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.CallEnd,
                    contentDescription = stringResource(R.string.session_end),
                  )
                }
                Text(
                  text = stringResource(R.string.session_end),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.error,
                )
              }
            }
            if (showRoutePicker) {
              AudioRoutePickerSheet(
                activeRoute = audioRoute,
                availableRoutes = availableRoutes,
                bluetoothDeviceName = bluetoothName,
                onSelectRoute = { route ->
                  showRoutePicker = false
                  onSelectAudioRoute(route)
                },
                onDismiss = { showRoutePicker = false },
              )
            }
          }

          else -> Unit
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioRoutePickerSheet(
  activeRoute: AudioRoute,
  availableRoutes: List<AudioRoute>,
  bluetoothDeviceName: String?,
  onSelectRoute: (AudioRoute) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 20.dp)
          .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = stringResource(R.string.session_audio_output_title),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(bottom = 4.dp),
      )
      availableRoutes.forEach { route ->
        val selected = route == activeRoute
        val label =
          audioRouteFullLabel(
            route = route,
            bluetoothDeviceName = bluetoothDeviceName,
          )
        Surface(
          onClick = { onSelectRoute(route) },
          shape = MaterialTheme.shapes.large,
          color =
            if (selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow,
          border =
            if (selected) null
            else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
          modifier =
            Modifier.fillMaxWidth()
              .testTag("audio_route_option_${route.name.lowercase()}"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Icon(
              imageVector = audioRouteIcon(route),
              contentDescription = null,
              tint =
                if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = label,
              style = MaterialTheme.typography.titleMedium,
              color =
                if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.weight(1f),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (selected) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }
    }
  }
}

private fun audioRouteIcon(route: AudioRoute): ImageVector {
  return when (route) {
    AudioRoute.BLUETOOTH -> Icons.Rounded.BluetoothAudio
    AudioRoute.WIRED_HEADSET -> Icons.Rounded.HeadsetMic
    AudioRoute.EARPIECE -> Icons.Rounded.Hearing
    AudioRoute.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
  }
}

@Composable
private fun audioRouteShortLabel(
  route: AudioRoute,
  bluetoothDeviceName: String?,
): String {
  return when (route) {
    AudioRoute.BLUETOOTH ->
      bluetoothDeviceName?.takeIf { it.isNotBlank() }?.let {
        if (it.length > 14) it.take(12).trimEnd() + "…" else it
      } ?: stringResource(R.string.session_bluetooth)
    AudioRoute.WIRED_HEADSET -> stringResource(R.string.session_headset)
    AudioRoute.EARPIECE -> stringResource(R.string.session_earpiece)
    AudioRoute.SPEAKER -> stringResource(R.string.session_speaker)
  }
}

@Composable
private fun audioRouteFullLabel(
  route: AudioRoute,
  bluetoothDeviceName: String?,
): String {
  return when (route) {
    AudioRoute.BLUETOOTH ->
      bluetoothDeviceName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.session_bluetooth)
    AudioRoute.WIRED_HEADSET -> stringResource(R.string.session_headset)
    AudioRoute.EARPIECE -> stringResource(R.string.session_earpiece)
    AudioRoute.SPEAKER -> stringResource(R.string.session_speaker)
  }
}

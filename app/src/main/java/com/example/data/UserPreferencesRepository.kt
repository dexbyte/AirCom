package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.TalkMode
import com.example.model.UserPreferences
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "wavelink_prefs")

class UserPreferencesRepository(private val context: Context) {

  private object Keys {
    val DEVICE_ID = stringPreferencesKey("device_id")
    val CALLSIGN = stringPreferencesKey("callsign")
    val DEFAULT_TALK_MODE = stringPreferencesKey("default_talk_mode")
    val SPEAKERPHONE_DEFAULT = booleanPreferencesKey("speakerphone_default")
    val ROGER_BEEP_ENABLED = booleanPreferencesKey("roger_beep_enabled")
    val AUTO_ANSWER_DIRECT = booleanPreferencesKey("auto_answer_direct")
    val NOISE_CANCELLATION = booleanPreferencesKey("noise_cancellation_enabled")
    val WIND_FILTER = booleanPreferencesKey("wind_filter_enabled")
    val VOICE_ENHANCEMENT = booleanPreferencesKey("voice_enhancement_enabled")
    val MDNS_ENABLED = booleanPreferencesKey("mdns_enabled")
    val WIFI_DIRECT_ENABLED = booleanPreferencesKey("wifi_direct_enabled")
    val CUSTOM_CHANNELS = stringSetPreferencesKey("custom_channels")
  }

  val preferencesFlow: Flow<UserPreferences> =
    context.dataStore.data.map { prefs ->
      val deviceId = prefs[Keys.DEVICE_ID] ?: ""
      val defaultModelName =
        Build.MODEL?.trim()?.takeIf { it.isNotEmpty() }?.take(18) ?: "Android Radio"
      val callsign = prefs[Keys.CALLSIGN]?.takeIf { it.isNotBlank() } ?: defaultModelName
      val mode =
        runCatching {
            TalkMode.valueOf(prefs[Keys.DEFAULT_TALK_MODE] ?: TalkMode.PUSH_TO_TALK.name)
          }
          .getOrDefault(TalkMode.PUSH_TO_TALK)

      UserPreferences(
        deviceId = deviceId,
        callsign = callsign,
        defaultTalkMode = mode,
        speakerphoneDefault = prefs[Keys.SPEAKERPHONE_DEFAULT] ?: true,
        rogerBeepEnabled = prefs[Keys.ROGER_BEEP_ENABLED] ?: true,
        autoAnswerDirect = prefs[Keys.AUTO_ANSWER_DIRECT] ?: false,
        noiseCancellationEnabled = prefs[Keys.NOISE_CANCELLATION] ?: true,
        windFilterEnabled = prefs[Keys.WIND_FILTER] ?: true,
        voiceEnhancementEnabled = prefs[Keys.VOICE_ENHANCEMENT] ?: true,
        mdnsEnabled = prefs[Keys.MDNS_ENABLED] ?: true,
        wifiDirectEnabled = prefs[Keys.WIFI_DIRECT_ENABLED] ?: true,
        customChannels = (prefs[Keys.CUSTOM_CHANNELS] ?: emptySet()).sorted(),
      )
    }

  suspend fun ensureDeviceId(): String {
    val existing = context.dataStore.data.first()[Keys.DEVICE_ID]
    if (!existing.isNullOrBlank()) return existing
    val generated = UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
    context.dataStore.edit { it[Keys.DEVICE_ID] = generated }
    return generated
  }

  suspend fun updateCallsign(callsign: String) {
    val cleaned = callsign.trim().take(24)
    if (cleaned.isNotEmpty()) {
      context.dataStore.edit { it[Keys.CALLSIGN] = cleaned }
    }
  }

  suspend fun updateDefaultTalkMode(mode: TalkMode) {
    context.dataStore.edit { it[Keys.DEFAULT_TALK_MODE] = mode.name }
  }

  suspend fun updateSpeakerphoneDefault(enabled: Boolean) {
    context.dataStore.edit { it[Keys.SPEAKERPHONE_DEFAULT] = enabled }
  }

  suspend fun updateRogerBeepEnabled(enabled: Boolean) {
    context.dataStore.edit { it[Keys.ROGER_BEEP_ENABLED] = enabled }
  }

  suspend fun updateAutoAnswerDirect(enabled: Boolean) {
    context.dataStore.edit { it[Keys.AUTO_ANSWER_DIRECT] = enabled }
  }

  suspend fun updateNoiseCancellationEnabled(enabled: Boolean) {
    context.dataStore.edit { it[Keys.NOISE_CANCELLATION] = enabled }
  }

  suspend fun updateWindFilterEnabled(enabled: Boolean) {
    context.dataStore.edit { it[Keys.WIND_FILTER] = enabled }
  }

  suspend fun updateVoiceEnhancementEnabled(enabled: Boolean) {
    context.dataStore.edit { it[Keys.VOICE_ENHANCEMENT] = enabled }
  }

  suspend fun updateMdnsEnabled(enabled: Boolean) {
    context.dataStore.edit { it[Keys.MDNS_ENABLED] = enabled }
  }

  suspend fun updateWifiDirectEnabled(enabled: Boolean) {
    context.dataStore.edit { it[Keys.WIFI_DIRECT_ENABLED] = enabled }
  }

  suspend fun addCustomChannel(channelName: String) {
    val cleaned = channelName.trim().take(28)
    if (cleaned.isEmpty()) return
    context.dataStore.edit { prefs ->
      val current = prefs[Keys.CUSTOM_CHANNELS] ?: emptySet()
      prefs[Keys.CUSTOM_CHANNELS] = current + cleaned
    }
  }

  suspend fun removeCustomChannel(channelName: String) {
    context.dataStore.edit { prefs ->
      val current = prefs[Keys.CUSTOM_CHANNELS] ?: emptySet()
      prefs[Keys.CUSTOM_CHANNELS] = current - channelName
    }
  }

  companion object {
    val PRESET_CHANNELS = listOf("General", "Field Team", "Operations", "Convoy")
  }
}

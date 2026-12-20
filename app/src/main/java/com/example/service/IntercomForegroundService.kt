package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.audio.AudioRoutePolicy
import com.example.model.AudioRoute
import com.example.model.IntercomSessionState
import com.example.model.TalkMode

class IntercomForegroundService : Service() {

  private lateinit var controller: IntercomController

  override fun onCreate() {
    super.onCreate()
    controller = IntercomController.getInstance(applicationContext)
    ensureNotificationChannel()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_TOGGLE_MUTE -> {
        controller.toggleMute()
        refreshForegroundNotification()
      }
      ACTION_TOGGLE_SPEAKER -> {
        controller.toggleSpeakerphone()
        refreshForegroundNotification()
      }
      ACTION_END_SESSION -> {
        controller.endSession()
        stopForegroundCompat()
        stopSelf()
      }
      ACTION_STOP_SERVICE -> {
        stopForegroundCompat()
        stopSelf()
      }
      ACTION_START_OR_UPDATE,
      null -> {
        refreshForegroundNotification()
      }
    }
    return START_NOT_STICKY
  }

  private fun refreshForegroundNotification() {
    val session = controller.sessionState.value
    if (session !is IntercomSessionState.ActiveDirect &&
        session !is IntercomSessionState.ActiveChannel
    ) {
      stopForegroundCompat()
      stopSelf()
      return
    }

    val notification = buildSessionNotification(session)
    val fgsTypes =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
          ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
      } else {
        0
      }

    try {
      ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsTypes)
    } catch (_: SecurityException) {
      controller.endSession()
      stopSelf()
    }
  }

  private fun buildSessionNotification(session: IntercomSessionState): Notification {
    val openAppIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
          this.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val muteIntent =
      PendingIntent.getService(
        this,
        1,
        Intent(this, IntercomForegroundService::class.java).setAction(ACTION_TOGGLE_MUTE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val speakerIntent =
      PendingIntent.getService(
        this,
        2,
        Intent(this, IntercomForegroundService::class.java).setAction(ACTION_TOGGLE_SPEAKER),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val endIntent =
      PendingIntent.getService(
        this,
        3,
        Intent(this, IntercomForegroundService::class.java).setAction(ACTION_END_SESSION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val (title, subtitle, isMuted, nextRouteLabel) =
      when (session) {
        is IntercomSessionState.ActiveDirect -> {
          val modeLabel =
            if (session.talkMode == TalkMode.PUSH_TO_TALK) getString(R.string.mode_ptt)
            else getString(R.string.mode_hands_free)
          val micState =
            when {
              session.isMuted -> getString(R.string.hands_free_muted)
              session.isTransmitting -> getString(R.string.ptt_transmitting)
              else -> modeLabel
            }
          val routeSuffix =
            when (session.audioRoute) {
              AudioRoute.BLUETOOTH -> " • ${session.bluetoothDeviceName ?: getString(R.string.session_bluetooth)}"
              AudioRoute.WIRED_HEADSET -> " • ${getString(R.string.session_headset)}"
              else -> ""
            }
          val toggleTarget =
            AudioRoutePolicy.resolveToggleTarget(session.audioRoute, session.availableAudioRoutes)
          Quad(
            "Intercom: ${session.peer.callsign}",
            "Private intercom • $micState$routeSuffix",
            session.isMuted,
            routeLabel(toggleTarget),
          )
        }
        is IntercomSessionState.ActiveChannel -> {
          val modeLabel =
            if (session.talkMode == TalkMode.PUSH_TO_TALK) getString(R.string.mode_ptt)
            else getString(R.string.mode_hands_free)
          val count = session.participants.size
          val peerText = if (count == 1) "1 person" else "$count people"
          val routeSuffix =
            when (session.audioRoute) {
              AudioRoute.BLUETOOTH -> " • ${session.bluetoothDeviceName ?: getString(R.string.session_bluetooth)}"
              AudioRoute.WIRED_HEADSET -> " • ${getString(R.string.session_headset)}"
              else -> ""
            }
          val toggleTarget =
            AudioRoutePolicy.resolveToggleTarget(session.audioRoute, session.availableAudioRoutes)
          Quad(
            "Channel: ${session.channelName}",
            "$peerText nearby • $modeLabel$routeSuffix",
            session.isMuted,
            routeLabel(toggleTarget),
          )
        }
        else -> Quad(getString(R.string.app_name), "Intercom active", false, getString(R.string.session_earpiece))
      }

    val muteLabel =
      if (isMuted) getString(R.string.notif_action_unmute) else getString(R.string.notif_action_mute)
    val speakerLabel = nextRouteLabel

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.ic_btn_speak_now)
      .setContentTitle(title)
      .setContentText(subtitle)
      .setContentIntent(openAppIntent)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setCategory(NotificationCompat.CATEGORY_CALL)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .addAction(0, muteLabel, muteIntent)
      .addAction(0, speakerLabel, speakerIntent)
      .addAction(0, getString(R.string.notif_action_disconnect), endIntent)
      .build()
  }

  private fun routeLabel(route: AudioRoute): String {
    return when (route) {
      AudioRoute.BLUETOOTH -> getString(R.string.session_bluetooth)
      AudioRoute.WIRED_HEADSET -> getString(R.string.session_headset)
      AudioRoute.EARPIECE -> getString(R.string.session_earpiece)
      AudioRoute.SPEAKER -> getString(R.string.session_speaker)
    }
  }

  private fun stopForegroundCompat() {
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val channel =
        NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
          )
          .apply { description = getString(R.string.notif_channel_desc) }
      manager.createNotificationChannel(channel)
    }
  }

  private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

  companion object {
    const val CHANNEL_ID = "wavelink_intercom_session"
    const val NOTIFICATION_ID = 1001
    const val ACTION_START_OR_UPDATE = "com.example.action.START_OR_UPDATE"
    const val ACTION_TOGGLE_MUTE = "com.example.action.TOGGLE_MUTE"
    const val ACTION_TOGGLE_SPEAKER = "com.example.action.TOGGLE_SPEAKER"
    const val ACTION_END_SESSION = "com.example.action.END_SESSION"
    const val ACTION_STOP_SERVICE = "com.example.action.STOP_SERVICE"
  }
}

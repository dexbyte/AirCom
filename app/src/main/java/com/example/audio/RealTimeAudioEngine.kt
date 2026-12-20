package com.example.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.AudioLevelSnapshot
import com.example.model.AudioRoute
import com.example.model.AudioRouteState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class RealTimeAudioEngine(
  private val context: Context,
  private val scope: CoroutineScope,
) {
  private val routeManager = AudioRouteManager(context)
  val audioRouteState: StateFlow<AudioRouteState> = routeManager.routeState

  private val isRunning = AtomicBoolean(false)
  private val transmitGateOpen = AtomicBoolean(false)
  private val isMuted = AtomicBoolean(false)
  private val dspConfig = AtomicReference(AudioDspConfig())
  private val dspProcessor = VoiceDspProcessor(SAMPLE_RATE)

  private var captureJob: Job? = null
  private var playbackJob: Job? = null
  private var aec: AcousticEchoCanceler? = null
  private var ns: NoiseSuppressor? = null
  private var agc: AutomaticGainControl? = null

  private val peerQueues = ConcurrentHashMap<String, ConcurrentLinkedDeque<ShortArray>>()
  private val peerLastAudioMs = ConcurrentHashMap<String, Long>()
  private val peerCallsigns = ConcurrentHashMap<String, String>()

  private val _audioLevels = MutableStateFlow(AudioLevelSnapshot())
  val audioLevels: StateFlow<AudioLevelSnapshot> = _audioLevels.asStateFlow()

  fun updateDspConfig(config: AudioDspConfig) {
    dspConfig.set(config)
    try {
      ns?.enabled = config.noiseCancellationEnabled
      agc?.enabled = config.voiceEnhancementEnabled
    } catch (_: Exception) {}
  }

  fun start(
    speakerphone: Boolean,
    onEncodedFrame: (pcmBytes: ByteArray, length: Int) -> Unit,
  ) {
    if (isRunning.getAndSet(true)) {
      routeManager.setSpeakerphoneFallback(speakerphone)
      return
    }

    routeManager.startSession(preferSpeakerWhenNoHeadset = speakerphone)
    peerQueues.clear()
    peerLastAudioMs.clear()

    captureJob =
      scope.launch(Dispatchers.IO) {
        runCaptureLoop(onEncodedFrame)
      }

    playbackJob =
      scope.launch(Dispatchers.IO) {
        runPlaybackLoop()
      }
  }

  fun setTransmitGate(open: Boolean) {
    transmitGateOpen.set(open)
    if (!open) {
      _audioLevels.value = _audioLevels.value.copy(localLevel = 0f)
    }
  }

  fun setMuted(muted: Boolean) {
    isMuted.set(muted)
    if (muted) {
      _audioLevels.value = _audioLevels.value.copy(localLevel = 0f)
    }
  }

  fun selectAudioRoute(route: AudioRoute) {
    routeManager.selectRoute(route)
  }

  fun toggleSpeakerRoute() {
    routeManager.toggleSpeakerRoute()
  }

  fun setSpeakerphone(enabled: Boolean) {
    routeManager.setSpeakerphoneFallback(enabled)
  }

  fun enqueueRemoteAudio(
    peerId: String,
    callsign: String,
    pcmBytes: ByteArray,
    length: Int,
  ) {
    if (!isRunning.get() || length < 2) return
    peerCallsigns[peerId] = callsign
    peerLastAudioMs[peerId] = System.currentTimeMillis()

    val sampleCount = length / 2
    val shorts = ShortArray(sampleCount)
    ByteBuffer.wrap(pcmBytes, 0, sampleCount * 2)
      .order(ByteOrder.LITTLE_ENDIAN)
      .asShortBuffer()
      .get(shorts)

    val queue = peerQueues.getOrPut(peerId) { ConcurrentLinkedDeque() }
    while (queue.size >= MAX_JITTER_FRAMES) {
      queue.pollFirst()
    }
    queue.addLast(shorts)
  }

  fun playChirpCue(isStart: Boolean) {
    scope.launch(Dispatchers.IO) {
      try {
        val sampleCount = (SAMPLE_RATE * 0.065).toInt()
        val samples = ShortArray(sampleCount)
        val freq1 = if (isStart) 880.0 else 1046.5
        val freq2 = if (isStart) 1174.6 else 784.0
        val half = sampleCount / 2
        for (i in 0 until sampleCount) {
          val freq = if (i < half) freq1 else freq2
          val env =
            when {
              i < 80 -> i / 80.0
              i > sampleCount - 120 -> (sampleCount - i) / 120.0
              else -> 1.0
            }.coerceIn(0.0, 1.0)
          samples[i] = (sin(2.0 * PI * freq * i / SAMPLE_RATE) * 4800.0 * env).toInt().toShort()
        }

        val track =
          AudioTrack.Builder()
            .setAudioAttributes(
              AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            )
            .setAudioFormat(
              AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            )
            .setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(samples, 0, samples.size)
        track.play()
        delay(95)
        track.stop()
        track.release()
      } catch (_: Exception) {}
    }
  }

  fun stop() {
    if (!isRunning.getAndSet(false)) return
    transmitGateOpen.set(false)
    captureJob?.cancel()
    playbackJob?.cancel()
    captureJob = null
    playbackJob = null
    peerQueues.clear()
    peerLastAudioMs.clear()
    _audioLevels.value = AudioLevelSnapshot()
    routeManager.stopSession()
  }

  @SuppressLint("MissingPermission")
  private suspend fun runCaptureLoop(onEncodedFrame: (ByteArray, Int) -> Unit) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      return
    }

    val minBuf =
      AudioRecord.getMinBufferSize(
        SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      )
    val bufferSize = maxOf(minBuf, FRAME_BYTES * 4)
    var recorder: AudioRecord? = null

    try {
      recorder =
        AudioRecord(
          MediaRecorder.AudioSource.VOICE_COMMUNICATION,
          SAMPLE_RATE,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
          bufferSize,
        )

      if (recorder.state != AudioRecord.STATE_INITIALIZED) {
        Log.w(TAG, "AudioRecord failed to initialize")
        return
      }

      attachAudioEffects(recorder.audioSessionId)
      recorder.startRecording()

      val frameBuffer = ByteArray(FRAME_BYTES)
      while (scope.isActive && isRunning.get()) {
        val bytesRead = recorder.read(frameBuffer, 0, FRAME_BYTES)
        if (bytesRead > 0) {
          val shouldSend = transmitGateOpen.get() && !isMuted.get()
          if (shouldSend) {
            val rms = dspProcessor.processCaptureFrame(frameBuffer, bytesRead, dspConfig.get())
            _audioLevels.value = _audioLevels.value.copy(localLevel = rms)
            onEncodedFrame(frameBuffer, bytesRead)
          } else if (_audioLevels.value.localLevel > 0f) {
            _audioLevels.value = _audioLevels.value.copy(localLevel = 0f)
          }
        } else {
          delay(10)
        }
      }
    } catch (e: Exception) {
      Log.w(TAG, "Capture loop error", e)
    } finally {
      try {
        aec?.release()
        ns?.release()
        agc?.release()
      } catch (_: Exception) {}
      aec = null
      ns = null
      agc = null
      try {
        recorder?.stop()
        recorder?.release()
      } catch (_: Exception) {}
    }
  }

  private suspend fun runPlaybackLoop() {
    val minBuf =
      AudioTrack.getMinBufferSize(
        SAMPLE_RATE,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      )
    val bufferSize = maxOf(minBuf, FRAME_BYTES * 4)
    var track: AudioTrack? = null

    try {
      track =
        AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
              .build()
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setSampleRate(SAMPLE_RATE)
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build()
          )
          .setBufferSizeInBytes(bufferSize)
          .setTransferMode(AudioTrack.MODE_STREAM)
          .build()

      track.play()

      val mixAccumulator = IntArray(FRAME_SAMPLES)
      val outShorts = ShortArray(FRAME_SAMPLES)

      while (scope.isActive && isRunning.get()) {
        mixAccumulator.fill(0)
        var anyAudio = false

        val iterator = peerQueues.entries.iterator()
        while (iterator.hasNext()) {
          val entry = iterator.next()
          val frame = entry.value.pollFirst()
          if (frame != null) {
            anyAudio = true
            val limit = minOf(frame.size, FRAME_SAMPLES)
            for (i in 0 until limit) {
              mixAccumulator[i] += frame[i].toInt()
            }
          }
        }

        val now = System.currentTimeMillis()
        val activeSpeakers =
          peerLastAudioMs.entries
            .filter { now - it.value <= 420L }
            .mapNotNull { peerCallsigns[it.key] }
            .distinct()

        if (anyAudio) {
          for (i in 0 until FRAME_SAMPLES) {
            outShorts[i] =
              mixAccumulator[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
          }
          dspProcessor.processPlaybackFrame(
            samples = outShorts,
            count = FRAME_SAMPLES,
            voiceEnhancementEnabled = dspConfig.get().voiceEnhancementEnabled,
          )
          var sumSq = 0.0
          for (i in 0 until FRAME_SAMPLES) {
            val norm = outShorts[i] / 32768.0
            sumSq += norm * norm
          }
          track.write(outShorts, 0, FRAME_SAMPLES)
          val remoteRms = (sqrt(sumSq / FRAME_SAMPLES) * 3.2).toFloat().coerceIn(0f, 1f)
          _audioLevels.value =
            _audioLevels.value.copy(
              remoteLevel = remoteRms,
              activeSpeakerCallsigns = activeSpeakers,
            )
        } else {
          if (_audioLevels.value.remoteLevel > 0f ||
              _audioLevels.value.activeSpeakerCallsigns != activeSpeakers
          ) {
            _audioLevels.value =
              _audioLevels.value.copy(
                remoteLevel = 0f,
                activeSpeakerCallsigns = activeSpeakers,
              )
          }
          delay(15)
        }
      }
    } catch (e: Exception) {
      Log.w(TAG, "Playback loop error", e)
    } finally {
      try {
        track?.stop()
        track?.release()
      } catch (_: Exception) {}
    }
  }

  private fun attachAudioEffects(sessionId: Int) {
    val cfg = dspConfig.get()
    try {
      if (AcousticEchoCanceler.isAvailable()) {
        aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
      }
      if (NoiseSuppressor.isAvailable()) {
        ns =
          NoiseSuppressor.create(sessionId)?.apply {
            enabled = cfg.noiseCancellationEnabled
          }
      }
      if (AutomaticGainControl.isAvailable()) {
        agc =
          AutomaticGainControl.create(sessionId)?.apply {
            enabled = cfg.voiceEnhancementEnabled
          }
      }
    } catch (_: Exception) {}
  }

  companion object {
    private const val TAG = "RealTimeAudioEngine"
    const val SAMPLE_RATE = 16_000
    const val FRAME_SAMPLES = 320
    const val FRAME_BYTES = FRAME_SAMPLES * 2
    private const val MAX_JITTER_FRAMES = 8
  }
}

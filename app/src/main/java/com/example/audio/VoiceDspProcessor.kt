package com.example.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

data class AudioDspConfig(
  val noiseCancellationEnabled: Boolean = true,
  val windFilterEnabled: Boolean = true,
  val voiceEnhancementEnabled: Boolean = true,
)

/**
 * Low-latency 16 kHz speech DSP pipeline:
 * 1. 180 Hz 2nd-order Butterworth high-pass filter to strip wind buffeting and handling rumble.
 * 2. 2.2 kHz peaking presence EQ + soft-knee AGC limiter for clear speech intelligibility.
 * 3. Adaptive background noise floor estimator + smooth squelch gate to isolate speech.
 */
class VoiceDspProcessor(sampleRate: Int = 16_000) {

  private val hpf = BiquadFilter.highPass(sampleRate = sampleRate, cutoffHz = 180.0, q = 0.7071)
  private val presenceEq =
    BiquadFilter.peakingEq(
      sampleRate = sampleRate,
      centerHz = 2200.0,
      q = 1.0,
      gainDb = 4.5,
    )

  private var noiseFloorRms = 0.012
  private var currentGateGain = 1.0
  private var hangoverFrames = 0

  fun processCaptureFrame(
    pcmBytes: ByteArray,
    length: Int,
    config: AudioDspConfig,
  ): Float {
    val sampleCount = length / 2
    if (sampleCount == 0) return 0f

    var sumSq = 0.0
    for (i in 0 until sampleCount) {
      val byteIdx = i * 2
      val rawSample =
        ((pcmBytes[byteIdx + 1].toInt() shl 8) or (pcmBytes[byteIdx].toInt() and 0xFF)).toShort()
      var s = rawSample / 32768.0

      if (config.windFilterEnabled) {
        s = hpf.process(s)
      }
      if (config.voiceEnhancementEnabled) {
        s = presenceEq.process(s)
      }

      sumSq += s * s
      val clamped = (s * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
      pcmBytes[byteIdx] = (clamped and 0xFF).toByte()
      pcmBytes[byteIdx + 1] = ((clamped shr 8) and 0xFF).toByte()
    }

    val frameRms = sqrt(sumSq / sampleCount)

    // Adaptive noise gate & AGC gain
    val targetGate =
      if (config.noiseCancellationEnabled) {
        // Slowly adapt noise floor downward fast, upward very slowly
        if (frameRms < noiseFloorRms) {
          noiseFloorRms = noiseFloorRms * 0.90 + frameRms * 0.10
        } else if (frameRms < noiseFloorRms * 2.2) {
          noiseFloorRms = noiseFloorRms * 0.992 + frameRms * 0.008
        }
        val speechThreshold = (noiseFloorRms * 2.1).coerceIn(0.012, 0.09)
        if (frameRms >= speechThreshold) {
          hangoverFrames = 8 // ~160ms smooth tail so word endings don't clip
          1.0
        } else if (hangoverFrames > 0) {
          hangoverFrames--
          0.75
        } else {
          0.06 // Deep attenuation during pure wind/background idle
        }
      } else {
        1.0
      }

    // Gentle AGC boost for quiet speech + soft limiter
    val agcBoost =
      if (config.voiceEnhancementEnabled && targetGate > 0.5 && frameRms > 0.008) {
        (0.16 / frameRms).coerceIn(1.0, 2.2)
      } else {
        1.0
      }

    var outputSumSq = 0.0
    val step = (targetGate - currentGateGain) / sampleCount
    var gain = currentGateGain

    for (i in 0 until sampleCount) {
      gain += step
      val byteIdx = i * 2
      val sample =
        ((pcmBytes[byteIdx + 1].toInt() shl 8) or (pcmBytes[byteIdx].toInt() and 0xFF)).toShort()
      var s = (sample / 32768.0) * gain * agcBoost
      if (config.voiceEnhancementEnabled || agcBoost > 1.01) {
        // Soft saturation limiter prevents harsh digital clipping
        if (s > 0.75 || s < -0.75) {
          s = tanh(s * 1.15) * 0.92
        }
      }
      outputSumSq += s * s
      val outShort =
        (s * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
      pcmBytes[byteIdx] = (outShort and 0xFF).toByte()
      pcmBytes[byteIdx + 1] = ((outShort shr 8) and 0xFF).toByte()
    }
    currentGateGain = targetGate

    val outRms = sqrt(outputSumSq / sampleCount)
    return (outRms * 3.4).toFloat().coerceIn(0f, 1f)
  }

  fun processPlaybackFrame(
    samples: ShortArray,
    count: Int,
    voiceEnhancementEnabled: Boolean,
  ) {
    if (!voiceEnhancementEnabled || count <= 0) return
    for (i in 0 until count) {
      var s = samples[i] / 32768.0
      s *= 1.18
      if (s > 0.78 || s < -0.78) {
        s = tanh(s * 1.1) * 0.94
      }
      samples[i] =
        (s * 32767.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
  }

  private class BiquadFilter(
    private val b0: Double,
    private val b1: Double,
    private val b2: Double,
    private val a1: Double,
    private val a2: Double,
  ) {
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun process(x0: Double): Double {
      val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
      x2 = x1
      x1 = x0
      y2 = y1
      y1 = y0
      return y0
    }

    companion object {
      fun highPass(sampleRate: Int, cutoffHz: Double, q: Double): BiquadFilter {
        val w0 = 2.0 * PI * cutoffHz / sampleRate
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha
        return BiquadFilter(
          b0 = ((1.0 + cosW0) / 2.0) / a0,
          b1 = (-(1.0 + cosW0)) / a0,
          b2 = ((1.0 + cosW0) / 2.0) / a0,
          a1 = (-2.0 * cosW0) / a0,
          a2 = (1.0 - alpha) / a0,
        )
      }

      fun peakingEq(
        sampleRate: Int,
        centerHz: Double,
        q: Double,
        gainDb: Double,
      ): BiquadFilter {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * centerHz / sampleRate
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha / a
        return BiquadFilter(
          b0 = (1.0 + alpha * a) / a0,
          b1 = (-2.0 * cosW0) / a0,
          b2 = (1.0 - alpha * a) / a0,
          a1 = (-2.0 * cosW0) / a0,
          a2 = (1.0 - alpha / a) / a0,
        )
      }
    }
  }
}

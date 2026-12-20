package com.example

import com.example.audio.AudioDspConfig
import com.example.audio.VoiceDspProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceDspProcessorTest {

  private fun generateSineFrame(freqHz: Double, amplitude: Double): ByteArray {
    val samples = 320
    val bytes = ByteArray(samples * 2)
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until samples) {
      val s = (sin(2.0 * PI * freqHz * i / 16_000.0) * amplitude * 32767.0).toInt().toShort()
      buf.putShort(s)
    }
    return bytes
  }

  private fun computeRms(bytes: ByteArray): Double {
    val count = bytes.size / 2
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    var sum = 0.0
    for (i in 0 until count) {
      val norm = buf.get(i) / 32768.0
      sum += norm * norm
    }
    return sqrt(sum / count)
  }

  @Test
  fun windFilter_attenuatesLowFrequencyRumbleMoreThanVoice() {
    val windProcessor = VoiceDspProcessor(16_000)
    val voiceProcessor = VoiceDspProcessor(16_000)
    val config =
      AudioDspConfig(
        noiseCancellationEnabled = false,
        windFilterEnabled = true,
        voiceEnhancementEnabled = false,
      )

    var windOutRms = 0.0
    var voiceOutRms = 0.0
    repeat(6) {
      val windFrame = generateSineFrame(freqHz = 60.0, amplitude = 0.4)
      val voiceFrame = generateSineFrame(freqHz = 1000.0, amplitude = 0.4)
      windProcessor.processCaptureFrame(windFrame, windFrame.size, config)
      voiceProcessor.processCaptureFrame(voiceFrame, voiceFrame.size, config)
      windOutRms = computeRms(windFrame)
      voiceOutRms = computeRms(voiceFrame)
    }

    assertTrue(
      "Expected 60Hz wind ($windOutRms) to be strongly attenuated vs 1kHz voice ($voiceOutRms)",
      windOutRms < voiceOutRms * 0.35,
    )
  }

  @Test
  fun noiseGate_suppressesQuietAmbientIdleWhilePassingSpeech() {
    val processor = VoiceDspProcessor(16_000)
    val config =
      AudioDspConfig(
        noiseCancellationEnabled = true,
        windFilterEnabled = true,
        voiceEnhancementEnabled = true,
      )

    var quietLevel = 1f
    repeat(15) {
      val quietFrame = generateSineFrame(freqHz = 400.0, amplitude = 0.005)
      quietLevel = processor.processCaptureFrame(quietFrame, quietFrame.size, config)
    }

    val speechFrame = generateSineFrame(freqHz = 1200.0, amplitude = 0.35)
    val speechLevel = processor.processCaptureFrame(speechFrame, speechFrame.size, config)

    assertTrue(
      "Expected quiet ambient level ($quietLevel) < active speech level ($speechLevel)",
      quietLevel < 0.05f && speechLevel > 0.3f,
    )
  }
}

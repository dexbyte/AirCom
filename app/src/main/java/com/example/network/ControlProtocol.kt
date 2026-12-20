package com.example.network

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * Compact framing for TCP control messages and UDP real-time PCM audio packets.
 */
object ControlProtocol {
  const val SERVICE_TYPE = "_wavelink._tcp."
  const val P2P_SERVICE_TYPE = "_wavelink._tcp"
  const val CONTROL_PORT = 45678
  const val AUDIO_PORT = 45679
  const val BEACON_PORT = 45680

  // Audio Packet Header:
  // [2 bytes magic 'WL'] [1 byte flags: 0=audio, 1=rogerBeep] [8 bytes senderId ASCII]
  // [4 bytes sequence] [2 bytes channelLength] [channelName UTF-8] [PCM16 audio payload]
  private const val MAGIC_0: Byte = 'W'.code.toByte()
  private const val MAGIC_1: Byte = 'L'.code.toByte()
  const val FLAG_AUDIO: Byte = 0
  const val FLAG_ROGER_BEEP: Byte = 1

  sealed interface ControlMessage {
    val senderId: String

    data class Hello(
      override val senderId: String,
      val callsign: String,
      val audioPort: Int,
      val activeChannel: String?,
      val p2pAddress: String?,
    ) : ControlMessage

    data class CallInvite(
      override val senderId: String,
      val callsign: String,
      val audioPort: Int,
    ) : ControlMessage

    data class CallAccept(
      override val senderId: String,
      val callsign: String,
      val audioPort: Int,
    ) : ControlMessage

    data class CallDecline(override val senderId: String) : ControlMessage

    data class CallEnd(override val senderId: String) : ControlMessage

    data class ChannelUpdate(
      override val senderId: String,
      val callsign: String,
      val channelName: String?,
      val audioPort: Int,
    ) : ControlMessage
  }

  fun encodeMessage(msg: ControlMessage): String {
    fun sanitize(input: String?): String =
      (input ?: "").replace("|", " ").replace("\n", " ").replace("\r", " ").trim()

    return when (msg) {
      is ControlMessage.Hello ->
        "HELLO|${sanitize(msg.senderId)}|${sanitize(msg.callsign)}|${msg.audioPort}|${sanitize(msg.activeChannel)}|${sanitize(msg.p2pAddress)}"
      is ControlMessage.CallInvite ->
        "INVITE|${sanitize(msg.senderId)}|${sanitize(msg.callsign)}|${msg.audioPort}"
      is ControlMessage.CallAccept ->
        "ACCEPT|${sanitize(msg.senderId)}|${sanitize(msg.callsign)}|${msg.audioPort}"
      is ControlMessage.CallDecline -> "DECLINE|${sanitize(msg.senderId)}"
      is ControlMessage.CallEnd -> "END|${sanitize(msg.senderId)}"
      is ControlMessage.ChannelUpdate ->
        "CHANNEL|${sanitize(msg.senderId)}|${sanitize(msg.callsign)}|${sanitize(msg.channelName)}|${msg.audioPort}"
    }
  }

  fun decodeMessage(rawLine: String): ControlMessage? {
    val parts = rawLine.trim().split("|")
    if (parts.size < 2) return null
    val senderId = parts[1].trim()
    if (senderId.isEmpty()) return null

    return when (parts[0]) {
      "HELLO" ->
        if (parts.size >= 4) {
          ControlMessage.Hello(
            senderId = senderId,
            callsign = parts[2].ifBlank { senderId },
            audioPort = parts[3].toIntOrNull() ?: AUDIO_PORT,
            activeChannel = parts.getOrNull(4)?.takeIf { it.isNotBlank() },
            p2pAddress = parts.getOrNull(5)?.takeIf { it.isNotBlank() },
          )
        } else null
      "INVITE" ->
        if (parts.size >= 4) {
          ControlMessage.CallInvite(
            senderId = senderId,
            callsign = parts[2].ifBlank { senderId },
            audioPort = parts[3].toIntOrNull() ?: AUDIO_PORT,
          )
        } else null
      "ACCEPT" ->
        if (parts.size >= 4) {
          ControlMessage.CallAccept(
            senderId = senderId,
            callsign = parts[2].ifBlank { senderId },
            audioPort = parts[3].toIntOrNull() ?: AUDIO_PORT,
          )
        } else null
      "DECLINE" -> ControlMessage.CallDecline(senderId)
      "END" -> ControlMessage.CallEnd(senderId)
      "CHANNEL" ->
        if (parts.size >= 5) {
          ControlMessage.ChannelUpdate(
            senderId = senderId,
            callsign = parts[2].ifBlank { senderId },
            channelName = parts[3].takeIf { it.isNotBlank() },
            audioPort = parts[4].toIntOrNull() ?: AUDIO_PORT,
          )
        } else null
      else -> null
    }
  }

  data class AudioPacket(
    val senderId: String,
    val flag: Byte,
    val sequence: Int,
    val channelName: String?,
    val pcmBytes: ByteArray,
    val pcmLength: Int,
  )

  fun encodeAudioPacket(
    senderId: String,
    flag: Byte,
    sequence: Int,
    channelName: String?,
    pcmBytes: ByteArray,
    pcmLength: Int,
  ): ByteArray {
    val senderBytes = senderId.padEnd(8, '_').take(8).toByteArray(StandardCharsets.US_ASCII)
    val channelBytes = (channelName ?: "").toByteArray(StandardCharsets.UTF_8)
    val channelLen = channelBytes.size.coerceAtMost(64)
    val totalLen = 2 + 1 + 8 + 4 + 2 + channelLen + pcmLength
    val buffer = ByteBuffer.allocate(totalLen)
    buffer.put(MAGIC_0)
    buffer.put(MAGIC_1)
    buffer.put(flag)
    buffer.put(senderBytes)
    buffer.putInt(sequence)
    buffer.putShort(channelLen.toShort())
    if (channelLen > 0) {
      buffer.put(channelBytes, 0, channelLen)
    }
    if (pcmLength > 0) {
      buffer.put(pcmBytes, 0, pcmLength)
    }
    return buffer.array()
  }

  fun decodeAudioPacket(data: ByteArray, length: Int): AudioPacket? {
    if (length < 17) return null
    if (data[0] != MAGIC_0 || data[1] != MAGIC_1) return null
    val buffer = ByteBuffer.wrap(data, 0, length)
    buffer.position(2)
    val flag = buffer.get()
    val senderRaw = ByteArray(8)
    buffer.get(senderRaw)
    val senderId = String(senderRaw, StandardCharsets.US_ASCII).trimEnd('_')
    val sequence = buffer.int
    val channelLen = buffer.short.toInt().coerceIn(0, 64)
    if (buffer.remaining() < channelLen) return null
    val channelName =
      if (channelLen > 0) {
        val chBytes = ByteArray(channelLen)
        buffer.get(chBytes)
        String(chBytes, StandardCharsets.UTF_8)
      } else {
        null
      }
    val pcmLen = buffer.remaining()
    val pcmBytes = ByteArray(pcmLen)
    if (pcmLen > 0) {
      buffer.get(pcmBytes, 0, pcmLen)
    }
    return AudioPacket(
      senderId = senderId,
      flag = flag,
      sequence = sequence,
      channelName = channelName,
      pcmBytes = pcmBytes,
      pcmLength = pcmLen,
    )
  }
}

package com.example

import com.example.network.ControlProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ControlProtocolTest {

  @Test
  fun controlMessage_helloRoundTrip_preservesFields() {
    val msg =
      ControlProtocol.ControlMessage.Hello(
        senderId = "AB12CD34",
        callsign = "Pixel 8 Pro",
        audioPort = 45679,
        activeChannel = "Field Team",
        p2pAddress = null,
      )
    val encoded = ControlProtocol.encodeMessage(msg)
    val decoded = ControlProtocol.decodeMessage(encoded) as? ControlProtocol.ControlMessage.Hello

    assertNotNull(decoded)
    assertEquals("AB12CD34", decoded?.senderId)
    assertEquals("Pixel 8 Pro", decoded?.callsign)
    assertEquals(45679, decoded?.audioPort)
    assertEquals("Field Team", decoded?.activeChannel)
  }

  @Test
  fun controlMessage_callInviteAndAcceptRoundTrip() {
    val invite = ControlProtocol.ControlMessage.CallInvite("PEER001", "Scout", 45679)
    val decodedInvite =
      ControlProtocol.decodeMessage(ControlProtocol.encodeMessage(invite))
        as? ControlProtocol.ControlMessage.CallInvite
    assertNotNull(decodedInvite)
    assertEquals("PEER001", decodedInvite?.senderId)
    assertEquals("Scout", decodedInvite?.callsign)

    val accept = ControlProtocol.ControlMessage.CallAccept("PEER002", "Base", 45679)
    val decodedAccept =
      ControlProtocol.decodeMessage(ControlProtocol.encodeMessage(accept))
        as? ControlProtocol.ControlMessage.CallAccept
    assertNotNull(decodedAccept)
    assertEquals("PEER002", decodedAccept?.senderId)
    assertEquals("Base", decodedAccept?.callsign)
  }

  @Test
  fun audioPacket_encodeDecode_preservesHeaderAndPcmPayload() {
    val pcm = ByteArray(640) { (it % 127).toByte() }
    val encoded =
      ControlProtocol.encodeAudioPacket(
        senderId = "WL9988",
        flag = ControlProtocol.FLAG_AUDIO,
        sequence = 42,
        channelName = "Operations",
        pcmBytes = pcm,
        pcmLength = pcm.size,
      )
    val decoded = ControlProtocol.decodeAudioPacket(encoded, encoded.size)

    assertNotNull(decoded)
    assertEquals("WL9988", decoded?.senderId)
    assertEquals(ControlProtocol.FLAG_AUDIO, decoded?.flag)
    assertEquals(42, decoded?.sequence)
    assertEquals("Operations", decoded?.channelName)
    assertEquals(640, decoded?.pcmLength)
    assertArrayEquals(pcm, decoded?.pcmBytes)
  }

  @Test
  fun audioPacket_directCallEmptyChannel_decodesNullChannel() {
    val encoded =
      ControlProtocol.encodeAudioPacket(
        senderId = "NODE1",
        flag = ControlProtocol.FLAG_ROGER_BEEP,
        sequence = 7,
        channelName = null,
        pcmBytes = ByteArray(0),
        pcmLength = 0,
      )
    val decoded = ControlProtocol.decodeAudioPacket(encoded, encoded.size)

    assertNotNull(decoded)
    assertEquals("NODE1", decoded?.senderId)
    assertEquals(ControlProtocol.FLAG_ROGER_BEEP, decoded?.flag)
    assertNull(decoded?.channelName)
    assertEquals(0, decoded?.pcmLength)
  }
}

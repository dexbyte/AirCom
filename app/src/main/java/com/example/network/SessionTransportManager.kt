package com.example.network

import android.util.Log
import com.example.model.DiscoveredPeer
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SessionTransportManager(
  private val scope: CoroutineScope,
  private val onControlMessage: (ControlProtocol.ControlMessage, remoteIp: String) -> Unit,
  private val onAudioPacket: (ControlProtocol.AudioPacket, remoteIp: String) -> Unit,
) {
  private var tcpServer: ServerSocket? = null
  private var udpSocket: DatagramSocket? = null
  private var tcpJob: Job? = null
  private var udpJob: Job? = null
  private val sequenceCounter = AtomicInteger(0)

  fun startServers() {
    startTcpControlServer()
    startUdpAudioServer()
  }

  fun stopServers() {
    tcpJob?.cancel()
    udpJob?.cancel()
    try {
      tcpServer?.close()
    } catch (_: Exception) {}
    try {
      udpSocket?.close()
    } catch (_: Exception) {}
    tcpServer = null
    udpSocket = null
  }

  fun sendControlMessage(hostAddress: String, port: Int, message: ControlProtocol.ControlMessage) {
    scope.launch(Dispatchers.IO) {
      var socket: Socket? = null
      try {
        socket = Socket()
        socket.connect(InetSocketAddress(hostAddress, port), 2500)
        val writer = PrintWriter(socket.getOutputStream(), true)
        writer.println(ControlProtocol.encodeMessage(message))
        writer.flush()
      } catch (e: Exception) {
        Log.d(TAG, "TCP send failed to $hostAddress:$port -> ${e.message}")
      } finally {
        try {
          socket?.close()
        } catch (_: Exception) {}
      }
    }
  }

  fun broadcastControlToPeers(
    peers: List<DiscoveredPeer>,
    message: ControlProtocol.ControlMessage,
  ) {
    peers
      .mapNotNull { it.hostAddress?.let { ip -> ip to it.controlPort } }
      .distinct()
      .forEach { (ip, port) -> sendControlMessage(ip, port, message) }
  }

  fun sendAudioFrame(
    targets: List<DiscoveredPeer>,
    senderId: String,
    channelName: String?,
    pcmBytes: ByteArray,
    length: Int,
    flag: Byte = ControlProtocol.FLAG_AUDIO,
  ) {
    val socket = udpSocket ?: return
    if (targets.isEmpty()) return
    val seq = sequenceCounter.incrementAndGet()
    val packetBytes =
      ControlProtocol.encodeAudioPacket(
        senderId = senderId,
        flag = flag,
        sequence = seq,
        channelName = channelName,
        pcmBytes = pcmBytes,
        pcmLength = length,
      )
    val sentIps = HashSet<String>()
    for (peer in targets) {
      val ip = peer.hostAddress ?: continue
      if (!sentIps.add(ip)) continue
      try {
        val addr = InetAddress.getByName(ip)
        socket.send(DatagramPacket(packetBytes, packetBytes.size, addr, peer.audioPort))
      } catch (_: Exception) {}
    }
  }

  private fun startTcpControlServer() {
    if (tcpJob?.isActive == true) return
    tcpJob =
      scope.launch(Dispatchers.IO) {
        try {
          val server =
            ServerSocket().apply {
              reuseAddress = true
              bind(InetSocketAddress(ControlProtocol.CONTROL_PORT))
            }
          tcpServer = server
          while (isActive) {
            val client = server.accept()
            launch(Dispatchers.IO) {
              try {
                val remoteIp = client.inetAddress?.hostAddress ?: return@launch
                val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                val line = reader.readLine()
                if (!line.isNullOrBlank()) {
                  val msg = ControlProtocol.decodeMessage(line)
                  if (msg != null) {
                    onControlMessage(msg, remoteIp)
                  }
                }
              } catch (_: Exception) {} finally {
                try {
                  client.close()
                } catch (_: Exception) {}
              }
            }
          }
        } catch (e: Exception) {
          Log.d(TAG, "TCP control server stopped: ${e.message}")
        }
      }
  }

  private fun startUdpAudioServer() {
    if (udpJob?.isActive == true) return
    udpJob =
      scope.launch(Dispatchers.IO) {
        try {
          val socket =
            DatagramSocket(null).apply {
              reuseAddress = true
              bind(InetSocketAddress(ControlProtocol.AUDIO_PORT))
            }
          udpSocket = socket
          val buf = ByteArray(2048)
          while (isActive) {
            val packet = DatagramPacket(buf, buf.size)
            socket.receive(packet)
            val remoteIp = packet.address?.hostAddress ?: continue
            val decoded = ControlProtocol.decodeAudioPacket(packet.data, packet.length)
            if (decoded != null) {
              onAudioPacket(decoded, remoteIp)
            }
          }
        } catch (e: Exception) {
          Log.d(TAG, "UDP audio server stopped: ${e.message}")
        }
      }
  }

  companion object {
    private const val TAG = "SessionTransportManager"
  }
}

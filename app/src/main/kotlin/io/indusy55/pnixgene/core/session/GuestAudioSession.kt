package io.indusy55.pnixgene.core.session

import io.indusy55.pnixgene.core.bridge.BridgeProtocol
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * Wraps a Desktop Entry launch with the guest-side [SCRIPT], which owns a private PulseAudio
 * server on a fresh loopback TCP port and bridges its monitor/mic to the host PCM bridge.
 *
 * A distinct port per app launch lets independent single-app sessions and multi-window slots
 * play audio concurrently without sharing a daemon across PRoot tracers.
 */
object GuestAudioSession {
  const val SCRIPT = "/usr/local/bin/pnix-audio-session"
  const val ENV_PULSE_PORT = "PNIX_PULSE_PORT"

  private val reservedPorts =
    setOf(
      BridgeProtocol.CONTROL_PORT,
      BridgeProtocol.AUDIO_PLAY_PORT,
      BridgeProtocol.AUDIO_MIC_PORT,
      47618,
    )

  fun wrap(
    rootfsPath: String,
    argv: List<String>,
    guestEnv: Map<String, String>,
    enabled: Boolean,
  ): Pair<List<String>, Map<String, String>> {
    if (!enabled || argv.isEmpty() || rootfsPath.isBlank()) return argv to guestEnv
    if (argv.first() == SCRIPT) return argv to guestEnv
    if (!File(rootfsPath, SCRIPT.removePrefix("/")).isFile) return argv to guestEnv
    val port = allocateLoopbackPort()
    val wrappedArgv = listOf(SCRIPT) + argv
    val wrappedEnv = guestEnv + (ENV_PULSE_PORT to port.toString())
    return wrappedArgv to wrappedEnv
  }

  fun allocateLoopbackPort(): Int {
    repeat(32) {
      val socket = ServerSocket()
      try {
        socket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
        val port = socket.localPort
        if (port !in reservedPorts) return port
      } finally {
        runCatching { socket.close() }
      }
    }
    error("No free loopback port available for the guest audio bridge")
  }
}
